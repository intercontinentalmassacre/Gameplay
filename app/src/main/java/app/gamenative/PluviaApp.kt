package app.gamenative

import android.app.Application
import android.hardware.display.DisplayManager
import android.os.StrictMode
import android.view.Display
import app.gamenative.display.GamescopeCommandQueue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import app.gamenative.db.dao.AmazonGameDao
import app.gamenative.db.dao.GOGGameDao
import app.gamenative.events.EventDispatcher
import app.gamenative.service.ActiveGameRegistry
import app.gamenative.service.DownloadService
import app.gamenative.service.SteamService
import app.gamenative.sync.FrontendSyncManager
import app.gamenative.ui.screen.xserver.RadialMenuCoordinator
import app.gamenative.utils.ContainerMigrator
import app.gamenative.utils.IntentLaunchManager
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

import com.winlator.container.Container
import com.winlator.inputcontrols.InputControlsManager
import com.winlator.widget.InputControlsView
import com.winlator.widget.TouchpadView
import com.winlator.widget.XServerRendererView
import com.winlator.xenvironment.XEnvironment
import timber.log.Timber
import dagger.hilt.android.HiltAndroidApp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

typealias NavChangedListener = NavController.OnDestinationChangedListener

@HiltAndroidApp
class PluviaApp : Application() {

    @Inject lateinit var gogGameDao: GOGGameDao
    @Inject lateinit var amazonGameDao: AmazonGameDao

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (android.os.Build.VERSION.SDK_INT >= 29 && android.app.Application.getProcessName() == "$packageName:buran_gamescope") return

        // Must be set before any class triggers System.loadLibrary("evshim"):
        // its constructor resolves the gamepad shm dir from EVSHIM_BASE_PATH at
        // load time, and the fallback in evshim.c only knows the stock package
        // id, which is another package's private dir in id-suffixed builds (.dev).
        try {
            android.system.Os.setenv("EVSHIM_BASE_PATH", filesDir.path, true)
        } catch (e: Exception) {
            Timber.e(e, "Failed to set EVSHIM_BASE_PATH")
        }

        preloadSystemLibraries()

        // Allows to find resource streams not closed within GameNative and JavaSteam
        if (BuildConfig.DEBUG) {
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .penaltyLog()
                    .build(),
            )

            Timber.plant(Timber.DebugTree())
        } else {
            Timber.plant(ReleaseTree())
        }

        NetworkMonitor.init(this)
        appScope.launch { app.gamenative.service.SaveUploadJob.schedule(this@PluviaApp) }
        events.on<app.gamenative.events.AndroidEvent.LibraryInstallStatusChanged, Unit> { change ->
            appScope.launch {
                app.gamenative.neuralscale.UpscalerDetection.scan(this@PluviaApp, "${change.source}_${change.appId}")
            }
            Unit
        }

        // Init our custom crash handler.
        CrashHandler.initialize(this)

        // Init our datastore preferences.
        PrefManager.init(this)
        FrontendSyncManager.init(this)

        // Initialize GOGConstants
        app.gamenative.service.gog.GOGConstants.init(this)

        DownloadService.populateDownloadService(this)

        migrateGogAmazonPaths()

        appScope.launch {
            ContainerMigrator.migrateLegacyContainersIfNeeded(
                context = applicationContext,
                onProgressUpdate = null,
                onComplete = null
            )
        }

        // Sweep redist self-extractor leftovers (random hex dirs) from Downloads
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { app.gamenative.utils.DriveDTempCleanup.sweep() }
        }

        // Prune cover cache for any app no longer in the library. Cheap O(n)
        // scan; runs once per app start.
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val ids = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.gamenative.service.SteamService.instance?.appDao
                        ?.getAllOwnedAppsAsList()
                        ?.map { it.id.toString() }
                        ?.toSet()
                } ?: return@runCatching
                app.gamenative.utils.CoverCache.pruneOrphans(ids)
            }
        }

        // Clear any stale temporary config overrides from previous app sessions
        try {
            IntentLaunchManager.clearAllTemporaryOverrides()
            Timber.d("[PluviaApp]: Cleared temporary config overrides from previous session")
        } catch (e: Exception) {
            Timber.e(e, "[PluviaApp]: Failed to clear temporary config overrides")
        }
    }

    /**
     * One-time migration: moves GOG/Amazon game directories from
     * {filesDir}/ to {dataDir}/ to match Steam/Epic, and updates DB paths.
     */
    private fun migrateGogAmazonPaths() {
        if (PrefManager.gogAmazonPathMigrated) return

        val dataDir = dataDir.path
        val filesDir = filesDir.absolutePath
        Timber.i("[Migration] Migrating GOG/Amazon install paths from $filesDir to $dataDir")

        val migrations = listOf(
            File(filesDir, "GOG") to File(dataDir, "GOG"),
            File(filesDir, "Amazon") to File(dataDir, "Amazon"),
        )

        for ((oldDir, newDir) in migrations) {
            if (!oldDir.exists()) continue
            if (newDir.exists()) {
                Timber.w("[Migration] Target already exists, skipping rename: ${newDir.path}")
                continue
            }
            val renamed = oldDir.renameTo(newDir)
            if (renamed) {
                Timber.i("[Migration] Renamed ${oldDir.path} -> ${newDir.path}")
            } else {
                Timber.w("[Migration] Failed to rename ${oldDir.path} -> ${newDir.path}")
            }
        }

        val oldPrefix = "$filesDir/"
        val newPrefix = "$dataDir/"

        runBlocking(Dispatchers.IO) {
            try {
                val gogGames = gogGameDao.getAllAsList()
                for (game in gogGames) {
                    if (game.installPath.isNotEmpty() && game.installPath.contains(oldPrefix)) {
                        val updated = game.copy(installPath = game.installPath.replace(oldPrefix, newPrefix))
                        gogGameDao.update(updated)
                    }
                }
                Timber.i("[Migration] Updated ${gogGames.count { it.installPath.contains(oldPrefix) }} GOG install paths")
            } catch (e: Exception) {
                Timber.e(e, "[Migration] Failed to update GOG DB paths")
            }

            try {
                val amazonGames = amazonGameDao.getAllAsList()
                for (game in amazonGames) {
                    if (game.installPath.isNotEmpty() && game.installPath.contains(oldPrefix)) {
                        val newPath = game.installPath.replace(oldPrefix, newPrefix)
                        amazonGameDao.markAsInstalled(game.productId, newPath, game.installSize, game.versionId)
                    }
                }
                Timber.i("[Migration] Updated ${amazonGames.count { it.installPath.contains(oldPrefix) }} Amazon install paths")
            } catch (e: Exception) {
                Timber.e(e, "[Migration] Failed to update Amazon DB paths")
            }
        }

        PrefManager.gogAmazonPathMigrated = true
        Timber.i("[Migration] GOG/Amazon path migration complete")
    }

    companion object {
        @JvmField
        val events: EventDispatcher = EventDispatcher()
        internal var onDestinationChangedListener: NavChangedListener? = null

        @Volatile
        private var instance: PluviaApp? = null

        fun get(): PluviaApp? = instance

        @Volatile
        private var cachedPhysicalDisplaySize: Pair<Int, Int>? = null

        @Volatile
        private var cachedDefaultScreenSize: String? = null

        // TODO: find a way to make this saveable, this is terrible (leak that memory baby)
        internal var xEnvironment: XEnvironment? = null
        internal var xServerView: XServerRendererView? = null
        var inputControlsView: InputControlsView? = null
        var inputControlsManager: InputControlsManager? = null
        var touchpadView: TouchpadView? = null
        var radialMenuCoordinator: RadialMenuCoordinator? = null
        var achievementWatcher: app.gamenative.service.AchievementWatcher? = null

        var isOverlayPaused by mutableStateOf(false)
        @Volatile
        var isActivityInForeground: Boolean = true

        /** Set by the in-game container settings overlay to relaunch the game after exit. */
        @Volatile
        var pendingRelaunchAppId: String? = null

        // Active runtime suspend policy for the current in-game session.
        var activeSuspendPolicy: String = Container.SUSPEND_POLICY_MANUAL
            private set
        private var hasInitializedSuspendPolicyState: Boolean = false

        fun setActiveSuspendPolicy(policy: String) {
            activeSuspendPolicy = Container.normalizeSuspendPolicy(policy)
            hasInitializedSuspendPolicyState = true
        }

        /**
         * full environment teardown — shared by XServerScreen.exit() and
         * MainActivity.onDestroy fallback so both paths clean up identically
         */
        fun shutdownEnvironment() {
            val env = xEnvironment
            Timber.i("shutdownEnvironment: env=%s", env != null)

            // per-step catch so one failing teardown doesn't prevent the rest from running
            runCatching { achievementWatcher?.stop() }
                .onFailure { Timber.e(it, "shutdownEnvironment: achievementWatcher.stop") }
            runCatching { SteamService.clearCachedAchievements() }
                .onFailure { Timber.e(it, "shutdownEnvironment: clearCachedAchievements") }
            runCatching { touchpadView?.releasePointerCapture() }
                .onFailure { Timber.e(it, "shutdownEnvironment: releasePointerCapture") }
            runCatching { radialMenuCoordinator?.detach() }
                .onFailure { Timber.e(it, "shutdownEnvironment: radialMenuCoordinator.detach") }
            runCatching { (xServerView as? com.winlator.widget.XServerView)?.stopGamescope() }
                .onFailure { Timber.e(it, "shutdownEnvironment: stopGamescope") }
            runCatching { env?.stopEnvironmentComponents() }
                .onFailure { Timber.e(it, "shutdownEnvironment: stopEnvironmentComponents") }
            GamescopeCommandQueue.reset()

            xEnvironment = null
            inputControlsView = null
            inputControlsManager = null
            touchpadView = null
            radialMenuCoordinator = null
            achievementWatcher = null
            ActiveGameRegistry.clear()
            SteamService.keepAlive = false
            SteamService.clearPlayingConflict()
            clearActiveSuspendState()
        }

        fun clearActiveSuspendState() {
            activeSuspendPolicy = Container.SUSPEND_POLICY_MANUAL
            isOverlayPaused = false
            hasInitializedSuspendPolicyState = false
        }

        fun hasValidSuspendPolicyState(): Boolean = hasInitializedSuspendPolicyState

        fun isNeverSuspendMode(): Boolean = activeSuspendPolicy.equals(Container.SUSPEND_POLICY_NEVER, ignoreCase = true)

        fun isManualSuspendMode(): Boolean = activeSuspendPolicy.equals(Container.SUSPEND_POLICY_MANUAL, ignoreCase = true)

        @JvmStatic
        fun getDisplayHdrCapabilities(): Display.HdrCapabilities? =
            runCatching {
                val manager = instance?.getSystemService(DISPLAY_SERVICE) as? DisplayManager
                manager?.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities
                    ?.takeIf { it.supportedHdrTypes.isNotEmpty() }
            }.onFailure { Timber.w(it, "Unable to detect HDR capabilities") }.getOrNull()

        /** The full panel geometry in landscape order for Gamescope's device resolution. */
        @JvmStatic
        fun getNativeDisplaySize(): String? =
            getPhysicalDisplaySize()?.let { (width, height) -> "${width}x$height" }

        /** Returns full physical display dimensions in landscape order, independent of split-screen bounds. */
        @JvmStatic
        fun getPhysicalDisplaySize(): Pair<Int, Int>? {
            cachedPhysicalDisplaySize?.let { return it }
            val app = instance ?: return null
            return runCatching {
                val manager = app.getSystemService(DISPLAY_SERVICE) as? DisplayManager
                val display = manager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
                val mode = display.mode
                maxOf(mode.physicalWidth, mode.physicalHeight) to minOf(mode.physicalWidth, mode.physicalHeight)
            }.onSuccess { cachedPhysicalDisplaySize = it }
                .onFailure { Timber.w(it, "Unable to detect physical display size") }
                .getOrNull()
        }

        /** Chooses a conservative Wine desktop default matching the device's physical aspect ratio. */
        @JvmStatic
        fun getDefaultScreenSize(): String {
            cachedDefaultScreenSize?.let { return it }
            val size = getPhysicalDisplaySize()
            val result = if (size == null || size.second <= 0) {
                Container.DEFAULT_SCREEN_SIZE_16_9
            } else {
                when (size.first.toFloat() / size.second.toFloat()) {
                    in 0f..<1.5f -> Container.DEFAULT_SCREEN_SIZE_4_3
                    in 1.5f..<1.7f -> Container.DEFAULT_SCREEN_SIZE_16_10
                    else -> Container.DEFAULT_SCREEN_SIZE_16_9
                }
            }
            cachedDefaultScreenSize = result
            return result
        }

    }

    /**
     * Some native libraries we dlopen at runtime (libsteamclient.so via SteamBootstrap,
     * the lsfg-vk layer, etc.) depend on `libjpeg.so`, which isn't on every device's
     * dynamic linker search path. Pre-load the system copy here with RTLD_GLOBAL
     * semantics (System.load is global) so all subsequent dlopens find its symbols.
     *
     * Single place for all: runs once in Application.onCreate before any other
     * native lib is loaded by this process. Failures are non-fatal — devices that
     * don't have the file (or have it elsewhere) just fall through.
     */
    private fun preloadSystemLibraries() {
        val is64 = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val candidates = if (is64) {
            listOf("/system/lib64/libjpeg.so", "/system/lib/libjpeg.so")
        } else {
            listOf("/system/lib/libjpeg.so", "/system/lib64/libjpeg.so")
        }
        for (path in candidates) {
            if (!File(path).exists()) continue
            try {
                System.load(path)
                Timber.i("[PluviaApp]: Preloaded $path")
                return
            } catch (e: Throwable) {
                Timber.w(e, "[PluviaApp]: System.load($path) failed")
            }
        }
        Timber.w("[PluviaApp]: Could not preload system libjpeg.so (none of the candidate paths worked)")
    }
}
