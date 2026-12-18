package app.gamenative.localgames

import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.SteamBootstrap
import app.gamenative.service.SteamService
import app.gamenative.utils.launchdependencies.BionicSteamAssetsDependency
import app.gamenative.utils.launchdependencies.LaunchDependencyCallbacks
import com.winlator.container.Container
import com.winlator.core.TarCompressorUtils
import com.winlator.core.WineRegistryEditor
import com.winlator.xenvironment.ImageFs
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.stream.Collectors
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import timber.log.Timber

internal object BuranSteamClientHost {
    const val MASTER = "127.0.0.1:57343"
    const val SERVICE = "127.0.0.1:57344"
    private const val LIBRARIES = "vendor-steam/android"
    private val libraryNames = listOf(
        "libsteamclient.so", "libsteamnetworkingsockets.so", "libtier0_s.so", "libvstdlib_s.so", "steamservice.so",
    )
    private const val PROTON_ID = BuranInstalledProton.STEAM_CLIENT_PROTON
    private val bridges = listOf(
        "aarch64-unix/lsteamclient.so", "aarch64-windows/lsteamclient.dll", "i386-windows/lsteamclient.dll",
    )
    private val activePrefixes = ConcurrentHashMap.newKeySet<String>()

    private class PreparedGuest(val bundle: Bundle, val projectionAlias: Pair<File, File>?)

    private data class SteamProton(val version: String, val wine: File, val helper: File?, val bridgeRoot: File? = null)

    private fun selectProton(context: Context, installed: BuranInstalledProton.Selection): SteamProton {
        val (configured, selectedWine) = installed
        val alternatives = BionicSteamAssetsDependency.compatibleSteamKitVersions(configured)
        for (version in listOf(configured) + alternatives) {
            val wine = if (version == configured) selectedWine else BuranInstalledProton.resolve(context, version) ?: continue
            val library = wine.resolve("lib/wine")
            val helper = library.resolve("i386-windows/steam.exe")
            if (hasInstalledSteamKit(wine, library, helper)) {
                Timber.i("Buran Steam client uses Proton %s with Steam components from %s", configured, version)
                return SteamProton(configured, selectedWine, helper, library.takeIf { wine != selectedWine })
            }
        }
        if (BionicSteamAssetsDependency.exactBridgeArchiveFor(configured) != null) {
            return SteamProton(configured, selectedWine, null)
        }
        error(context.getString(R.string.buran_steam_client_unavailable))
    }

    private fun hasInstalledSteamKit(wine: File, library: File, helper: File): Boolean = runCatching {
        val parts = bridges.map { library.resolve(it) } + helper
        if (!parts.all { it.isFile && it.canRead() && it.canonicalFile.toPath().startsWith(wine.toPath()) }) return false
        val unix = RandomAccessFile(parts[0], "r").use {
            val elf = ByteArray(20).also(it::readFully)
            elf[0] == 0x7f.toByte() && elf[1] == 'E'.code.toByte() && elf[2] == 'L'.code.toByte() &&
                elf[3] == 'F'.code.toByte() && elf[4] == 2.toByte() && elf[5] == 1.toByte() &&
                elf[18] == 183.toByte() && elf[19] == 0.toByte()
        }
        val windows = parts.drop(1).map { it.inputStream().use(WindowsExecutableInspector::inspect).kind }
        unix && windows == listOf(ExecutableKind.WINDOWS_64_PE, ExecutableKind.WINDOWS_32_PE, ExecutableKind.WINDOWS_32_PE)
    }.getOrDefault(false)

    /** Runs on the I/O dispatcher, after the guest bridge and Steam account are ready. */
    suspend fun start(
        context: Context, intent: Intent, container: Container?, callbacks: LaunchDependencyCallbacks,
        installed: BuranInstalledProton.Selection,
    ): Closeable {
        val steamId = SteamService.userSteamId
        val accountId = steamId?.convertToUInt64()
        val accountName = PrefManager.username
        check(SteamService.isConnected && SteamService.isLoggedIn && accountId != null && accountId != 0L) {
            context.getString(R.string.buran_steam_client_connection_timeout)
        }
        requireActiveAccount(context, accountId, accountName)
        val login = BuranSteamAuth.fromGameplay(accountId, PrefManager.refreshToken)
        if (login != null) {
            try {
                return startAuthorized(context, intent, container, callbacks, accountId, accountName, login, installed)
            } catch (error: SteamBootstrap.BuranLoginFailure) {
                if (error.result !in rejectedLoginResults) throw error
            }
        }
        requireActiveAccount(context, accountId, accountName)
        val auth = BuranSteamAuth.authorize(context, accountId, accountName)
        try {
            return startAuthorized(context, intent, container, callbacks, accountId, accountName, auth, installed)
        } catch (error: SteamBootstrap.BuranLoginFailure) {
            if (error.result !in rejectedLoginResults) throw error
            BuranSteamAuth.forgetRejected(context, accountId)
            error(context.getString(R.string.buran_steam_auth_rejected))
        }
    }

    private val rejectedLoginResults = setOf(5, 15, 26)

    // The game host logs on independently. A mobile CM reconnect can temporarily clear its live SteamID.
    internal fun sameAccount(
        expectedId: Long, expectedName: String, savedId: Long, savedName: String,
        liveId: Long?, loggingOut: Boolean,
    ): Boolean = !loggingOut && expectedId != 0L && expectedId == savedId &&
        expectedName.isNotBlank() && expectedName.equals(savedName, ignoreCase = true) &&
        (liveId == null || liveId == expectedId)

    private fun requireActiveAccount(context: Context, accountId: Long, accountName: String) {
        val live = SteamService.userSteamId?.takeIf { it.isValid }?.convertToUInt64()
        check(sameAccount(accountId, accountName, PrefManager.steamUserSteamId64, PrefManager.username,
            live, SteamService.isLoggingOut)
        ) { context.getString(R.string.buran_steam_client_sign_in_required) }
    }

    private suspend fun startAuthorized(
        context: Context,
        intent: Intent,
        container: Container?,
        callbacks: LaunchDependencyCallbacks,
        accountId: Long,
        accountName: String,
        auth: BuranSteamAuth.Authorization,
        installed: BuranInstalledProton.Selection,
    ): Closeable {
        requireActiveAccount(context, accountId, accountName)

        val steamAppId = intent.getIntExtra("steamAppId", 0)
        val account = accountId and 0xffffffffL
        check(account in 1L..0xffffffffL && steamAppId > 0)
        val titleKey = "$account/$steamAppId"
        val proton = selectProton(context, installed)
        BionicSteamAssetsDependency.installAssets(
            context, callbacks,
            steamExeAsset = BionicSteamAssetsDependency.steamExeAssetFor(proton.version).takeIf { proton.helper == null },
            lsteamclientArchive = BionicSteamAssetsDependency.exactBridgeArchiveFor(proton.version)
                .takeIf { proton.helper == null && !hasPackagedBridge(context, proton.version) },
            prepareAndroidClient = !hasPackagedClient(context),
            androidClientPresent = ::hasClientLibraries,
        )
        val prefixKey = "$titleKey/${proton.version}"
        val workspace = Files.createTempDirectory(context.cacheDir.toPath(), "buran-steam-").toFile().canonicalFile
        var host: Closeable? = null
        var prepared: PreparedGuest? = null
        var acquiredPrefix = false
        var handedOff = false
        fun cleanupGuest() {
            try {
                prepared?.projectionAlias?.let { (link, projection) ->
                    BuranPrivatePrefixFiles.removeManagedLink(link, projection)
                }
            } finally {
                try {
                    deleteWorkspace(workspace)
                } finally {
                    if (acquiredPrefix) activePrefixes.remove(titleKey)
                }
            }
        }
        try {
            check(activePrefixes.add(titleKey)) { context.getString(R.string.second_screen_buran_session_active) }
            acquiredPrefix = true
            val imageFs = ImageFs.find(context)
            val libDir = if (hasPackagedClient(context)) {
                val staging = workspace.resolve("android").apply { mkdir() }
                libraryNames.forEach { name ->
                    context.assets.open("$LIBRARIES/$name").use { input ->
                        File(staging, name).outputStream().use { output -> input.copyTo(output) }
                    }
                }
                staging
            } else if (hasClientLibraries(imageFs.libDir)) {
                imageFs.libDir
            } else {
                val staging = workspace.resolve("android").apply { mkdir() }
                val installed = TarCompressorUtils.extractWithoutLinks(TarCompressorUtils.Type.ZSTD,
                    imageFs.filesDir.resolve(BionicSteamAssetsDependency.BIONIC_STEAM_ARCHIVE), staging) { entry, size ->
                    val relative = entry.toPath().normalize()
                    val name = entry.name
                    if (name in libraryNames && relative == staging.resolve("usr/lib/$name").toPath() &&
                        size in 1..128L * 1024 * 1024) staging.resolve(name) else null
                }
                check(installed && hasClientLibraries(staging)) {
                    context.getString(R.string.buran_steam_client_unavailable)
                }
                staging
            }
            check(hasClientLibraries(libDir)) { context.getString(R.string.buran_steam_client_unavailable) }
            val lib = libDir.resolve("libsteamclient.so")
            val sharedRemote = checkNotNull(intent.getStringExtra("steamRemoteDirectory")) {
                context.getString(R.string.buran_steam_save_location_changed)
            }
            val preparedGuest = prepareGuest(context, workspace, intent, container, libDir, account, prefixKey, proton)
            prepared = preparedGuest
            val guest = preparedGuest.bundle
            fun startHost(home: File): Closeable {
                requireActiveAccount(context, accountId, accountName)
                val steamRoot = home.resolve("Steam")
                val breakpad = home.resolve("breakpad")
                check(listOf(steamRoot.resolve("config"), breakpad).all { it.isDirectory || it.mkdirs() }) {
                    context.getString(R.string.buran_steam_client_unavailable)
                }
                BuranPrivatePrefixFiles.linkSteamHostUserdata(steamRoot, account, steamAppId, File(sharedRemote))
                return SteamBootstrap.startBuran(
                    context, steamAppId, lib.path, home.path, MASTER, SERVICE,
                    mapOf(
                        "LD_LIBRARY_PATH" to listOf(libDir, imageFs.libDir).distinct().joinToString(":") { it.path },
                        "_STEAM_SETENV_MANAGER" to "1",
                        "STEAM_BASE_FOLDER" to steamRoot.path,
                        "BREAKPAD_DUMP_LOCATION" to breakpad.path,
                        "ENABLE_VK_LAYER_VALVE_steam_overlay_1" to "0",
                        "STEAMVIDEOTOKEN" to "1",
                        "SteamOS" to "1",
                        "SteamUser" to accountName,
                    ),
                    accountName, auth.refreshToken, accountId,
                ) ?: error(context.getString(R.string.buran_steam_client_unavailable))
            }
            var home = context.filesDir.resolve("buran-steam-host/$accountId/${auth.generation}")
            host = try {
                startHost(home)
            } catch (error: SteamBootstrap.BuranLoginFailure) {
                if (error.result != 0) throw error
                // The native host uses 0 when logon did not produce a usable EResult.
                // A fresh home lets it try the existing token without deleting cached data.
                Timber.i("Retrying game Steam host after logon returned no result")
                delay(1_000)
                home = workspace.resolve("host-retry")
                try {
                    startHost(home)
                } catch (retryError: SteamBootstrap.BuranLoginFailure) {
                    if (retryError.result != 0) throw retryError
                    error(context.getString(R.string.buran_steam_client_connection_timeout))
                }
            }
            requireActiveAccount(context, accountId, accountName)
            guest.putStringArrayList("environment", arrayListOf(
                "Steam3Master=$MASTER", "SteamClientService=$SERVICE", "SteamUser=$accountName",
                "SteamAppUser=$accountName", "STEAMID=$accountId", "SteamOS=1", "STEAMVIDEOTOKEN=1",
                "SteamClientLaunch=1", "SteamEnv=1",
            ))
            guest.putString("steamHostHome", home.path)
            intent.putExtra("steamBionicRuntime", guest)
            val session = checkNotNull(host)
            val closed = AtomicBoolean(false)
            handedOff = true
            return Closeable {
                if (closed.compareAndSet(false, true)) {
                    try {
                        session.close()
                    } finally {
                        cleanupGuest()
                    }
                }
            }
        } finally {
            if (!handedOff) {
                try {
                    host?.close()
                } finally {
                    cleanupGuest()
                }
            }
        }
    }

    private fun hasClientLibraries(directory: File): Boolean = libraryNames.all { name ->
        directory.resolve(name).let { it.isFile && it.canRead() && it.length() > 0 }
    }

    private fun hasPackagedClient(context: Context): Boolean =
        context.assets.list(LIBRARIES).orEmpty().toSet().containsAll(libraryNames)

    private fun hasPackagedBridge(context: Context, version: String): Boolean =
        (version == PROTON_ID || version in BionicSteamAssetsDependency.compatibleSteamKitVersions(PROTON_ID)) &&
            bridges.all { name ->
                name.substringAfterLast('/') in context.assets.list("vendor-steam/proton10/${name.substringBeforeLast('/')}").orEmpty()
            }

    @Synchronized
    private fun prepareGuest(
        context: Context,
        workspace: File,
        intent: Intent,
        container: Container?,
        libDir: File,
        accountId: Long,
        prefixKey: String,
        proton: SteamProton,
    ): PreparedGuest {
        val imageFs = ImageFs.find(context)
        val wine = proton.wine
        val wineRoot = workspace.resolve(proton.version)
        linkWineTree(wine, wineRoot)

        val bridgePrefix = "vendor-steam/proton10"
        val packagedBridge = hasPackagedBridge(context, proton.version)
        val guestLib = wineRoot.resolve("lib/wine")
        check(guestLib.canonicalFile.toPath().startsWith(wineRoot.toPath())) {
            context.getString(R.string.buran_steam_client_unavailable)
        }
        if (proton.bridgeRoot != null) {
            for (name in bridges) {
                val target = guestLib.resolve(name)
                val parent = checkNotNull(target.parentFile)
                check(parent.canonicalFile.toPath().startsWith(wineRoot.toPath()))
                Files.createDirectories(parent.toPath())
                Files.copy(proton.bridgeRoot.resolve(name).toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } else if (proton.helper == null && packagedBridge) {
            for (name in bridges) {
                val target = guestLib.resolve(name)
                check(target.parentFile.canonicalFile.toPath().startsWith(wineRoot.toPath()))
                target.parentFile?.mkdirs()
                Files.deleteIfExists(target.toPath())
                context.assets.open("$bridgePrefix/$name").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        } else if (proton.helper == null) {
            val archiveName = checkNotNull(BionicSteamAssetsDependency.exactBridgeArchiveFor(proton.version))
            val archive = imageFs.filesDir.resolve(archiveName)
            if (archive.isFile) {
                val extracted = workspace.resolve("bridge").apply { mkdir() }
                check(TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, extracted)) {
                    context.getString(R.string.buran_steam_client_unavailable)
                }
                for (name in bridges) {
                    val target = guestLib.resolve(name)
                    check(target.parentFile.canonicalFile.toPath().startsWith(wineRoot.toPath()))
                    target.parentFile?.mkdirs()
                    Files.copy(extracted.resolve(name).toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
        check(bridges.all {
            val bridge = guestLib.resolve(it)
            bridge.canonicalFile.toPath().startsWith(wineRoot.toPath()) && bridge.length() > 0
        }) {
            context.getString(R.string.buran_steam_client_unavailable)
        }
        val unixBridge = guestLib.resolve(bridges.first())
        val detached = Files.createTempFile(unixBridge.parentFile.toPath(), ".buran-lsteamclient-", ".so")
        try {
            Files.copy(unixBridge.toPath(), detached, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            Files.move(detached, unixBridge.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(detached)
        }
        BionicSteamAssetsDependency.relocateSteamClientLookup(unixBridge)

        val appId = intent.getIntExtra("steamAppId", 0)
        check(accountId in 1L..0xffffffffL && appId > 0)
        intent.getStringExtra("steamRemoteDirectory")?.let { path ->
            val remote = File(path).canonicalFile
            check(remote.name == "remote" && remote.parentFile?.name == appId.toString() &&
                remote.parentFile?.parentFile?.name == accountId.toString())
        }
        val owned = context.filesDir.canonicalFile.resolve("buran-steam-prefixes/$prefixKey")
        check(owned == owned.canonicalFile)
        val prefix = owned.resolve(".wine")
        val bundle = BuranInstalledProton.prepareRuntime(
            context, container, intent, BuranInstalledProton.Selection(proton.version, wine), prefix,
        )
        val drive = prefix.resolve("drive_c")
        val windows = drive.resolve("windows")
        fun privateDirectory(dir: File): File {
            check(dir.canonicalFile.toPath().startsWith(prefix.toPath()))
            check(dir.isDirectory || dir.mkdirs())
            return dir
        }
        val system32 = privateDirectory(windows.resolve("system32"))
        val syswow64 = privateDirectory(windows.resolve("syswow64"))
        for ((arch, destination) in listOf("aarch64-windows" to system32, "i386-windows" to syswow64)) {
            replaceRuntimeFile(guestLib.resolve("$arch/lsteamclient.dll"), destination.resolve("lsteamclient.dll"))
        }
        val steam = privateDirectory(drive.resolve("Program Files (x86)/Steam"))
        val helper = proton.helper ?: imageFs.filesDir.resolve(BionicSteamAssetsDependency.steamExeAssetFor(proton.version))
        val dlls = imageFs.filesDir.resolve(BionicSteamAssetsDependency.STEAMCLIENT_DLLS_ARCHIVE)
        check(helper.isFile && dlls.isFile) { context.getString(R.string.buran_steam_client_unavailable) }
        replaceRuntimeFile(helper, steam.resolve("steam.exe"))
        val extracted = workspace.resolve("steam-client").apply { mkdir() }
        check(TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, dlls, extracted)) {
            context.getString(R.string.buran_steam_client_unavailable)
        }
        for (name in listOf("steamclient.dll", "steamclient64.dll")) {
            val dll = extracted.walkTopDown().maxDepth(12).firstOrNull { it.isFile && it.name.equals(name, true) }
                ?: error(context.getString(R.string.buran_steam_client_unavailable))
            replaceRuntimeFile(dll, steam.resolve(name))
        }
        val userRegFile = prefix.resolve("user.reg")
        if (userRegFile.isFile && !Files.isSymbolicLink(userRegFile.toPath())) {
            WineRegistryEditor(userRegFile).use { editor ->
                editor.setCreateKeyIfNotExist(true)
                val key = "Software\\Valve\\Steam\\ActiveProcess"
                val steamPath = "C:\\Program Files (x86)\\Steam"
                editor.setDwordValue(key, "ActiveUser", accountId.toInt())
                editor.setStringValue(key, "SteamClientDll", "$steamPath\\steamclient.dll")
                editor.setStringValue(key, "SteamClientDll64", "$steamPath\\steamclient64.dll")
                editor.setStringValue(key, "Universe", "Public")
            }
        }

        val game = File(checkNotNull(intent.getStringExtra("gameDirectory"))).canonicalFile
        val gameProjection = projectGame(workspace, game)
        val common = privateDirectory(steam.resolve("steamapps/common"))
        app.gamenative.utils.SteamUtils.linkBaseGame(intent.getIntExtra("steamAppId", 0), common)
        val steamGame = common.resolve(game.name)
        bundle.apply {
            putString("wineRoot", wineRoot.path)
            putString("clientLibDirectory", libDir.path)
            putLong("steamAccountId", accountId)
            gameProjection?.let { putString("gameProjection", it.path) }
        }
        BuranPrivatePrefixFiles.replaceManagedLink(steamGame, gameProjection ?: game)
        return PreparedGuest(bundle, gameProjection?.let { steamGame to it })
    }

    private fun replaceRuntimeFile(source: File, destination: File) {
        if (destination.isFile && !Files.isSymbolicLink(destination.toPath()) &&
            org.apache.commons.io.FileUtils.contentEquals(source, destination)
        ) return
        val temporary = Files.createTempFile(destination.parentFile.toPath(), ".buran-steam-", ".tmp")
        try {
            Files.copy(source.toPath(), temporary, StandardCopyOption.REPLACE_EXISTING)
            Files.move(temporary, destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun projectGame(workspace: File, root: File): File? {
        val rootPath = root.canonicalFile.toPath()
        val backups = Files.walk(rootPath).use { paths ->
            paths.filter {
                Files.isRegularFile(it, NOFOLLOW_LINKS) &&
                    it.fileName.toString().lowercase(Locale.ROOT) in setOf("steam_api.dll.orig", "steam_api64.dll.orig")
            }.filter { original ->
                val live = original.resolveSibling(original.fileName.toString().dropLast(".orig".length))
                !org.apache.commons.io.FileUtils.contentEquals(original.toFile(), live.toFile())
            }.collect(Collectors.toList())
        }
        if (backups.isEmpty()) return null
        val output = workspace.resolve("game")
        val replacements = backups.groupBy { it.parent }.mapValues { (_, files) ->
            files.associateBy { it.fileName.toString().dropLast(".orig".length).lowercase(Locale.ROOT) }
        }
        fun mirror(from: File, to: File) {
            check(to.mkdir())
            val siblings = checkNotNull(from.listFiles())
            val overrides = replacements[from.toPath()].orEmpty()
            for (entry in siblings) {
                val target = to.resolve(entry.name).toPath()
                val source = overrides[entry.name.lowercase(Locale.ROOT)] ?: entry.toPath()
                if (source == entry.toPath() && backups.any { it.startsWith(entry.toPath()) && it != entry.toPath() }) {
                    mirror(entry, target.toFile())
                } else {
                    Files.createSymbolicLink(target, source)
                }
            }
            for ((name, backup) in overrides) {
                if (siblings.none { it.name.equals(name, true) }) {
                    Files.createSymbolicLink(to.resolve(name).toPath(), backup)
                }
            }
        }
        mirror(rootPath.toFile(), output)
        return output
    }

    private fun linkWineTree(source: File, destination: File) {
        val sourcePath = source.toPath()
        Files.walk(sourcePath).use { paths ->
            paths.forEach { path ->
                val target = destination.toPath().resolve(sourcePath.relativize(path))
                when {
                    Files.isDirectory(path, NOFOLLOW_LINKS) -> Files.createDirectories(target)
                    Files.isSymbolicLink(path) -> Files.createSymbolicLink(target, Files.readSymbolicLink(path))
                    else -> Files.createLink(target, path)
                }
            }
        }
    }

    private fun deleteWorkspace(file: File) {
        if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) return
        Files.walk(file.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
