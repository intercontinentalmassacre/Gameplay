package app.gamenative.service.rockstar

import android.content.Context
import app.gamenative.NetworkMonitor
import app.gamenative.R
import app.gamenative.data.GameSource
import app.gamenative.service.SteamService
import app.gamenative.service.epic.EpicService
import com.winlator.container.Container
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Installed-file detection and credential handoff. Deployment lives in RockstarHelperDeployment. */
object RockstarLaunchSupport {

    fun isRockstarTitle(gameDir: File) = RockstarHelperArchive.usesRockstar(gameDir)

    /**
     * An Epic copy goes through the stand-in only when its metadata names the title's Epic client
     * and the installed helper can link Epic accounts; otherwise it starts its own executable.
     */
    fun servesEpicCopy(filesDir: File, installDir: File): Boolean =
        isRockstarTitle(installDir) && RockstarHelperArchive.supportsEpicCopies(filesDir) &&
            RockstarTitleMetadata.find(installDir)?.let { RockstarTitleMetadata.parse(it) }?.epic != null

    /** An Epic copy whose metadata names the title's Epic client: the launch that needs the helper downloaded. */
    fun epicCopyNeedsHelper(gameId: Int): Boolean =
        EpicService.getEpicGameOf(gameId)?.installPath?.takeIf { it.isNotEmpty() }?.let(::File)
            ?.let { isRockstarTitle(it) && RockstarTitleMetadata.find(it)?.let { file -> RockstarTitleMetadata.parse(file) }?.epic != null } == true

    fun servedSteamLaunch(container: Container, gameId: Int): Pair<File, RockstarStore>? =
        if (app.gamenative.service.HeadlessSteam.enabled(container) || container.isLaunchBionicSteam) {
            File(SteamService.getAppDirPath(gameId)).takeIf(::isRockstarTitle)?.let { it to RockstarStore.Steam(gameId) }
        } else {
            null
        }

    /** The game directory and store of a launch the stand-in serves, found from the installed files. */
    fun servedLaunch(filesDir: File, container: Container, gameSource: GameSource, gameId: Int): Pair<File, RockstarStore>? = when (gameSource) {
        GameSource.STEAM -> servedSteamLaunch(container, gameId)
        GameSource.EPIC -> EpicService.getEpicGameOf(gameId)?.installPath?.takeIf { it.isNotEmpty() }
            ?.let(::File)?.takeIf { servesEpicCopy(filesDir, it) }?.let { it to RockstarStore.Epic(gameId) }
        else -> null
    }

    /**
     * Everything a launch through the stand-in needs before the game starts: the helper, the
     * Rockstar sign-in (with the store account linked and the title activated when the stub
     * asked for it), the Social Club runtime in the prefix, the token and the staged helper.
     * The stub mints the ROS ticket with CreateTicketScAuthToken2 and exits when the token file
     * is missing, so the account sign-in is required rather than a convenience.
     * Returns the message to show when the launch cannot go ahead.
     */
    suspend fun prepareLaunch(
        context: Context,
        gameDir: File,
        prefixDriveC: File,
        store: RockstarStore,
        setLoadingMessage: (String) -> Unit,
        setLoadingProgress: (Float) -> Unit,
    ): String? {
        setLoadingMessage(context.getString(R.string.rockstar_preparing))
        RockstarHelperArchive.downloadAndExtract(context) { setLoadingProgress(it) }
        val activeTitle = RockstarTitleMetadata.find(gameDir)?.let { RockstarTitleMetadata.parse(it) }?.titleId
            ?.takeIf { it.matches(Regex("[a-z0-9_]{1,127}")) } ?: "launcher"
        val activationMarker = File(
            RockstarHelperArchive.titleDir(gameDir),
            "${RockstarHelperDeployment.DIRECTORY}/${RockstarConstants.ACTIVATION_MARKER}",
        )
        /* The launch flag is also set before the Steam logon finishes; the sign-in page only needs the network. */
        val noInternet = !NetworkMonitor.hasInternet.value
        if (noInternet && (activationMarker.isFile || !(RockstarAuthManager.isLoggedIn(context) || hasUsableToken(gameDir)))) {
            /* The sign-in page cannot load without a connection, so do not open it. */
            return context.getString(R.string.rockstar_offline_sign_in_required)
        }
        val signIn = if (noInternet) {
            Result.success(Unit)
        } else {
            RockstarLoginGate.ensureSignedIn(context, activeTitle, store, activationMarker.isFile)
        }
        if (!noInternet && signIn.isSuccess && RockstarLoginGate.titleValidated) activationMarker.delete()
        if (signIn.isFailure && (RockstarAuthManager.isLoggedIn(context) || hasUsableToken(gameDir))) {
            /*
             * The stub deletes the token file once it has read it, so a stored session counts too:
             * placeToken writes it again below. Carry on rather than block a launch that works.
             */
            Timber.tag("preLaunchApp").w("Rockstar sign-in did not complete; using the stored session or the token already in place")
        } else if (signIn.isFailure) {
            Timber.tag("preLaunchApp").w(signIn.exceptionOrNull(), "Rockstar sign-in did not complete")
            return context.getString(R.string.rockstar_login_failed, signIn.exceptionOrNull()?.message ?: "")
        }
        if (!RockstarRuntime.isInstalled(prefixDriveC)) {
            val installer = RockstarRuntime.installer(gameDir) ?: return context.getString(R.string.rockstar_installer_missing)
            setLoadingMessage(context.getString(R.string.rockstar_runtime_installing))
            withContext(Dispatchers.IO) { RockstarRuntime.install(context, installer, prefixDriveC) { setLoadingProgress(it) } }
        }
        withContext(Dispatchers.IO) { RockstarRuntime.ensureX86(context, RockstarRuntime.installer(gameDir), prefixDriveC) { setLoadingProgress(it) } }
        return try {
            withContext(Dispatchers.IO) {
                check(placeToken(context, gameDir) || hasUsableToken(gameDir)) {
                    "Could not place Rockstar sign-in credentials in the game directory"
                }
                RockstarHelperDeployment.prepare(context.filesDir, gameDir)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "Rockstar launcher setup failed")
            e.message ?: e.toString()
        }
    }

    /**
     * Removes tokens placeToken wrote into the game directories. Signing out has to clear these
     * too: preLaunchApp falls back to a token already in place when a sign-in does not complete,
     * so leaving them behind keeps the previous account working.
     */
    suspend fun clearPlacedTokens(context: Context) = withContext(Dispatchers.IO) {
        val placed = context.getSharedPreferences("rockstar_placed_tokens", Context.MODE_PRIVATE)
        for ((path, digest) in placed.all) {
            val file = File(path)
            if (file.canonicalPath == path && file.isFile && file.length() <= 65536 &&
                app.gamenative.utils.UpdateInstaller.sha256(file) == digest) file.delete()
            placed.edit().remove(path).apply()
        }
    }

    /**
     * Whether the game directory already holds a token the stub can use. A prefix set up by hand
     * has one, and it signs in perfectly well, so a sign-in that does not complete must not stop
     * that launch.
     */
    fun hasUsableToken(gameDir: File): Boolean = runCatching {
        val f = File(RockstarHelperArchive.titleDir(gameDir), RockstarConstants.TOKEN_FILE)
        f.isFile && f.length() <= 65536 && !java.nio.file.Files.isSymbolicLink(f.toPath()) && RockstarConstants.TOKEN_SHAPE.matches(f.readText().trim())
    }.getOrDefault(false)

    /**
     * Writes the stored ScAuthToken where rgscstub.ini's `tokenfile` points.
     *
     * Any existing token is copied aside first. Where the token surfaces in the sign-in flow is
     * not yet confirmed, so a capture that looks right but is not would otherwise overwrite a
     * working token and leave the game unable to sign in with no way back.
     */
    fun placeToken(context: Context, installDir: File): Boolean {
        val creds = RockstarAuthManager.load(context) ?: run {
            Timber.w("Rockstar: no stored session, cannot place the token")
            return false
        }
        val gameDir = RockstarHelperArchive.titleDir(installDir)
        val target = File(gameDir, RockstarConstants.TOKEN_FILE)
        return runCatching {
            if (java.nio.file.Files.isSymbolicLink(target.toPath())) return false
            if (target.exists()) return target.isFile && target.readText().trim() == creds.scAuthToken
            val staged = File.createTempFile(".rgsc", ".tmp", gameDir)
            try {
                staged.writeText(creds.scAuthToken)
                val hash = app.gamenative.utils.UpdateInstaller.sha256(staged)
                java.nio.file.Files.move(staged.toPath(), target.toPath())
                context.getSharedPreferences("rockstar_placed_tokens", Context.MODE_PRIVATE)
                    .edit().putString(target.canonicalPath, hash).apply()
                true
            } finally {
                staged.delete()
            }
        }.onFailure { Timber.e(it, "Rockstar: could not write the token") }.getOrDefault(false)
    }

}
