package app.gamenative.service.ubisoft

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.service.SteamService
import app.gamenative.service.rockstar.RockstarLaunchSupport
import app.gamenative.utils.ContainerUtils
import com.winlator.container.Container
import com.winlator.container.ContainerManager
import com.winlator.core.WineRegistryEditor
import `in`.dragonbra.javasteam.steam.handlers.steamfriends.SteamFriends
import java.io.File
import java.util.Locale
import java.util.Properties
import org.json.JSONObject
import timber.log.Timber

/** How a run of the stub ended, when it is something the app has to act on. */
sealed class UbisoftExitOutcome {
    data object SessionRejected : UbisoftExitOutcome()

    /** The stub found no session or an expired one; a new launch writes a fresh one. */
    data object SessionExpired : UbisoftExitOutcome()

    data class Failed(val exitCode: Int) : UbisoftExitOutcome()
}

/**
 * Prefix setup and session handoff for Steam games the stand-in serves: Ubisoft's runtime files in
 * the launcher folder, the registry keys the loaders read, the stub, and the session file.
 */
object UbisoftLaunchSupport {
    private const val PRODUCTS_FILE = "ubisoft/products.properties"
    private val loaders = setOf(
        "upc_r1_loader.dll", "upc_r1_loader64.dll",
        "uplay_r1_loader.dll", "uplay_r1_loader64.dll",
        "upc_r2_loader.dll", "upc_r2_loader64.dll",
        "ubiorbitapi_r2_loader.dll",
    )
    private val rejectRetried = mutableSetOf<Int>()
    private val detected = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The game ships one of the launcher's loader DLLs in its root or one folder down. Files only, never app ids. */
    fun isUbisoftTitle(installDir: File): Boolean {
        if (installDir.path in detected) return true
        if (!installDir.isDirectory) return false
        return scanForLoader(installDir).also { if (it) detected.add(installDir.path) }
    }

    private fun scanForLoader(installDir: File): Boolean {
        val dirs = listOf(installDir) + installDir.listFiles().orEmpty()
            .filter { it.isDirectory && it.name != UbisoftHelperDeployment.DIRECTORY }
        return dirs.any { dir -> dir.listFiles().orEmpty().any { it.name.lowercase() in loaders && it.isFile } } &&
            !RockstarLaunchSupport.isRockstarTitle(installDir)
    }

    /** For a Steam game: the launch goes through the stand-in. */
    fun servesLaunch(container: Container, installDir: File): Boolean = servesLaunch(container) { installDir }

    /** The launch mode is checked first, so other launches never resolve or read the install folder. */
    inline fun servesLaunch(container: Container, installDir: () -> File): Boolean =
        (app.gamenative.service.HeadlessSteam.enabled(container) || container.isLaunchBionicSteam) && isUbisoftTitle(installDir())

    private fun sessionDir(prefixDriveC: File) = File(prefixDriveC, UbisoftConstants.SESSION_DIR)

    private fun statusFile(prefixDriveC: File) = File(sessionDir(prefixDriveC), UbisoftConstants.STATUS_FILE)

    private fun driveC(container: Container) = File(container.rootDir, ".wine/drive_c")

    /** Ubisoft's runtime files, the stub as upc.exe and its configuration, in the prefix's launcher folder. */
    private suspend fun placeLauncher(context: Context, prefixDriveC: File, onProgress: (Float) -> Unit) {
        val runtime = UbisoftRuntime.ensureCached(context, onProgress)
        val launcherDir = UbisoftRuntime.installInto(runtime, prefixDriveC)
        UbisoftHelperArchive.stub(context.filesDir).copyTo(File(launcherDir, UbisoftConstants.LAUNCHER_EXE), overwrite = true)
        UbisoftHelperArchive.configFile(context.filesDir).copyTo(File(launcherDir, UbisoftHelperArchive.CONFIG), overwrite = true)
    }

    suspend fun prepare(context: Context, container: Container, steamAppId: Int, installDir: File, onProgress: (Float) -> Unit = {}) {
        val prefixDriveC = driveC(container)
        placeLauncher(context, prefixDriveC, onProgress)
        // Under the Steam client the game's own DLLs start the stub as upc.exe; only bionic Steam launches it from the game folder.
        if (container.isLaunchBionicSteam) UbisoftHelperDeployment.prepare(context.filesDir, installDir)
        finish(context, steamAppId)
        writeRegistry(container, installDir, productId(context, steamAppId))
        writeSession(context, prefixDriveC, steamAppId)
        placed(context).edit().putString(steamAppId.toString(), prefixDriveC.canonicalPath).apply()
    }

    private fun placed(context: Context) = context.getSharedPreferences("ubisoft_launch_prefix", Context.MODE_PRIVATE)

    fun finish(context: Context, steamAppId: Int) {
        val key = steamAppId.toString()
        val path = placed(context).getString(key, null) ?: return
        val drive = File(path)
        val session = sessionDir(drive)
        if (session.canonicalFile.toPath().startsWith(drive.toPath())) {
            File(session, UbisoftConstants.SESSION_FILE).delete()
            val status = statusFile(drive)
            if (status.isFile && !java.nio.file.Files.isSymbolicLink(status.toPath()) && status.length() <= 65536) {
                val product = runCatching { JSONObject(status.readText()).optLong("productId") }.getOrNull()
                if (product != null && product > 0) rememberProductId(context, steamAppId, product)
            }
            status.delete()
        }
        placed(context).edit().remove(key).apply()
    }

    /**
     * The launcher folder in both registry views (32-bit games read the Wow6432Node one), and the
     * game's own install entry once a previous run has told us its product id.
     */
    fun writeRegistry(container: Container, installDir: File, productId: Long?) =
        writeRegistry(container, "C:/Program Files (x86)/Steam/steamapps/common/${installDir.name}/", listOfNotNull(productId))

    /**
     * [gameRoot] goes in each product's `Installs` entry with forward slashes and a trailing slash,
     * as the launcher writes it. [values] are a build's own keys: HKLM ones in both registry views.
     */
    fun writeRegistry(
        container: Container,
        gameRoot: String,
        productIds: Collection<Long>,
    ) {
        val root = gameRoot.replace('\\', '/').trimEnd('/') + "/"
        try {
            WineRegistryEditor(File(container.rootDir, ".wine/system.reg")).use { editor ->
                editor.setCreateKeyIfNotExist(true)
                for (base in listOf("Software\\Wow6432Node\\Ubisoft\\Launcher", "Software\\Ubisoft\\Launcher")) {
                    editor.setStringValue(base, "InstallDir", UbisoftConstants.RUNTIME_DIR_WINDOWS)
                    for (id in productIds.distinct()) editor.setStringValue("$base\\Installs\\$id", "InstallDir", root)
                }
            }
        } catch (e: Exception) {
            throw IllegalStateException("Could not register Ubisoft Connect", e)
        }
    }

    private suspend fun writeSession(context: Context, prefixDriveC: File, steamAppId: Int) {
        val creds = UbisoftAuthManager.load(context) ?: error("No Ubisoft session to hand to the launcher")
        val steamId = PrefManager.steamUserSteamId64.toString()
        val appTicket = runCatching { SteamService.instance?.getEncryptedAppTicketBase64(steamAppId) }
            .onFailure { Timber.w(it, "Ubisoft: no encrypted app ticket for %d", steamAppId) }.getOrNull()
        val persona = runCatching {
            SteamService.instance?.steamClient?.getHandler(SteamFriends::class.java)?.getPersonaName()
        }.getOrNull()
        val json = sessionJson(creds, steamId, steamAppId, persona, appTicket, Locale.getDefault().toLanguageTag())
        writePrivate(File(sessionDir(prefixDriveC), UbisoftConstants.SESSION_FILE), json.toString())
        Timber.i("Ubisoft: session file written (%s)", if (appTicket != null) "with app ticket" else "no app ticket")
    }

    /** The remember-me ticket is never included. */
    internal fun sessionJson(
        creds: UbisoftCredentials,
        steamId: String,
        steamAppId: Int,
        persona: String?,
        encryptedAppTicket: String?,
        language: String? = null,
    ): JSONObject {
        val json = JSONObject()
            .put("ticket", creds.ticket)
            .put("sessionId", creds.sessionId)
            .put("expiresAt", creds.expiresAt / 1000)
            .put("userId", creds.userId)
            .put("profileId", creds.profileId)
            .put("nameOnPlatform", creds.nameOnPlatform)
            .put("email", creds.email)
            .put("country", creds.country)
            .put("steamId", steamId)
            .put("steamAppId", steamAppId)
        if (!persona.isNullOrEmpty()) json.put("steamPersona", persona)
        if (!language.isNullOrEmpty()) json.put("language", language)
        if (!encryptedAppTicket.isNullOrEmpty()) json.put("encryptedAppTicket", encryptedAppTicket)
        return json
    }

    /** Reads and removes the stub's status after a run; null when the run needs nothing from the app. */
    fun takeExitOutcome(context: Context, appId: String, steamAppId: Int): UbisoftExitOutcome? {
        val container = ContainerUtils.getContainer(context, appId)
        if (!servesLaunch(container) { File(SteamService.getAppDirPath(steamAppId)) }) return null
        val json = takeStatus(container) ?: return null
        json.optLong("productId").takeIf { it > 0 }?.let { rememberProductId(context, steamAppId, it) }
        val outcome = mapStatus(json)
        Timber.i("Ubisoft: stub finished with %s (%d) -> %s", json.optString("status"), json.optInt("exitCode"), outcome?.javaClass?.simpleName ?: "nothing to do")
        if (outcome == null) synchronized(rejectRetried) { rejectRetried.remove(steamAppId) }
        return outcome
    }

    /** For a store install: how the stub's last run ended, when the app has to act on it. */
    fun takeExitOutcome(container: Container): UbisoftExitOutcome? {
        val json = takeStatus(container) ?: return null
        return mapStatus(json).also {
            Timber.i("Ubisoft: stub finished with %s (%d) -> %s", json.optString("status"), json.optInt("exitCode"), it?.javaClass?.simpleName ?: "nothing to do")
        }
    }

    private fun takeStatus(container: Container): JSONObject? {
        val file = statusFile(driveC(container))
        if (!file.isFile) return null
        val json = runCatching { JSONObject(file.readText()) }.getOrNull()
        file.delete()
        return json
    }

    internal fun mapStatus(json: JSONObject): UbisoftExitOutcome? {
        val status = json.optString("status").lowercase()
        val code = json.optInt("exitCode", 0)
        // "exited" carries the game's own exit code.
        if (status == "exited") return null
        // A refused account is not fixed by signing in again.
        if (status == "banned") return UbisoftExitOutcome.Failed(code)
        if (status == "no_session" || status == "session_expired") return UbisoftExitOutcome.SessionExpired
        return when (code) {
            UbisoftConstants.EXIT_SESSION_REJECTED -> UbisoftExitOutcome.SessionRejected
            in UbisoftConstants.EXIT_SETUP..UbisoftConstants.EXIT_ACTIVATION_REFUSED -> UbisoftExitOutcome.Failed(code)
            else -> null
        }
    }

    /** The first rejection after a run reopens the sign-in; a second in a row is reported. */
    fun shouldRetrySignIn(steamAppId: Int): Boolean = synchronized(rejectRetried) { rejectRetried.add(steamAppId) }

    private fun productsFile(context: Context) = File(context.filesDir, PRODUCTS_FILE)

    fun productId(context: Context, steamAppId: Int): Long? = runCatching {
        val file = productsFile(context)
        if (!file.isFile) return null
        Properties().apply { file.inputStream().use { load(it) } }.getProperty(steamAppId.toString())?.toLongOrNull()
    }.getOrNull()

    internal fun rememberProductId(context: Context, steamAppId: Int, productId: Long) {
        runCatching {
            val file = productsFile(context)
            val props = Properties()
            if (file.isFile) file.inputStream().use { props.load(it) }
            if (props.getProperty(steamAppId.toString()) == productId.toString()) return
            props.setProperty(steamAppId.toString(), productId.toString())
            file.parentFile?.mkdirs()
            file.outputStream().use { props.store(it, null) }
        }.onFailure { Timber.w(it, "Ubisoft: could not record the product id") }
    }

    /** Signing out has to remove every session file placed in a prefix, as the Rockstar tokens are. */
    fun clearPlacedSessions(context: Context) {
        placed(context).all.keys.mapNotNull { it.toIntOrNull() }.forEach { finish(context, it) }
        val containers = runCatching { ContainerManager(context).containers }.getOrNull() ?: return
        for (container in containers) {
            val dir = sessionDir(driveC(container))
            for (name in listOf(UbisoftConstants.SESSION_FILE, UbisoftConstants.STATUS_FILE)) {
                val file = File(dir, name)
                if (file.exists() && file.delete()) Timber.i("Ubisoft: removed %s from a prefix", name)
            }
        }
    }

    private fun writePrivate(file: File, text: String) {
        val dir = file.parentFile!!
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create the Ubisoft session folder" }
        val temp = File.createTempFile(".ubisoft", ".tmp", dir)
        try {
            temp.writeText(text)
            check(temp.renameTo(file)) { "Cannot write the Ubisoft session file" }
        } finally {
            temp.delete()
        }
    }
}
