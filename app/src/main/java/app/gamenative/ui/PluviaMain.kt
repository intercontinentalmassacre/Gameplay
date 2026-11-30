package app.gamenative.ui

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.ResultReceiver
import androidx.core.os.BundleCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import app.gamenative.ui.theme.LocalReduceMotion
import app.gamenative.ui.theme.motionSpec
import app.gamenative.BuildConfig
import app.gamenative.CrashHandler
import app.gamenative.MainActivity
import app.gamenative.NetworkMonitor
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.gamefixes.configureWowForeverDxvk
import app.gamenative.data.GameSource
import app.gamenative.enums.LoginResult
import app.gamenative.enums.PathType
import app.gamenative.enums.SaveLocation
import app.gamenative.enums.SyncResult
import app.gamenative.events.AndroidEvent
import app.gamenative.service.ActiveGameRegistry
import app.gamenative.service.SteamService
import app.gamenative.service.amazon.AmazonService
import app.gamenative.ui.component.AchievementOverlay
import app.gamenative.ui.component.ConnectionStatusBanner
import app.gamenative.ui.component.layers.ProvideLayerController
import app.gamenative.ui.component.layers.rememberLayerController
import app.gamenative.ui.component.GameInviteOverlay
import app.gamenative.service.epic.EpicService
import app.gamenative.service.gog.GOGService
import app.gamenative.ui.component.dialog.ContainerConfigDialog
import app.gamenative.ui.component.dialog.GameFeedbackDialog
import app.gamenative.ui.component.dialog.LoadingDialog
import app.gamenative.ui.component.dialog.MessageDialog
import app.gamenative.ui.gcds.GcdsToast
import app.gamenative.ui.component.dialog.SingleChoiceDialog
import app.gamenative.ui.component.dialog.state.GameFeedbackDialogState
import app.gamenative.ui.component.dialog.state.MessageDialogState
import app.gamenative.ui.components.BootingSplash
import app.gamenative.ui.enums.AppOptionMenuType
import app.gamenative.ui.enums.ConnectionState
import app.gamenative.ui.screen.auth.AmazonOAuthActivity
import app.gamenative.ui.screen.auth.EpicOAuthActivity
import app.gamenative.ui.screen.auth.GOGOAuthActivity
import app.gamenative.ui.screen.library.components.SystemMenu
import app.gamenative.service.amazon.AmazonAuthManager
import app.gamenative.service.epic.EpicAuthManager
import app.gamenative.service.gog.GOGAuthManager
import app.gamenative.launch.LaunchReadiness
import app.gamenative.ui.enums.DialogType
import app.gamenative.ui.enums.Orientation
import app.gamenative.externaldisplay.DsHomePresentationHost
import app.gamenative.ui.model.BuranSteamCloudSession
import app.gamenative.data.PostSyncInfo
import app.gamenative.ui.model.MainViewModel
import app.gamenative.ui.screen.HomeScreen
import app.gamenative.ui.screen.PluviaScreen
import app.gamenative.ui.screen.login.UserLoginScreen
import app.gamenative.ui.screen.settings.SettingsScreen
import app.gamenative.ui.screen.xserver.XServerScreen
import app.gamenative.ui.theme.currentGameplayAppearance
import app.gamenative.ui.util.LocalSnackbarHostController
import app.gamenative.ui.util.PlatformAuthUiHelpers
import app.gamenative.ui.util.PlatformLogoutCallbacks
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerComponentPreparation
import app.gamenative.utils.ContainerUtils
import app.gamenative.localgames.AppImageRuntime
import app.gamenative.localgames.BuranCloudPaths
import app.gamenative.localgames.BuranGameLaunch
import org.buran.runtime.BnlLaunchActivity
import app.gamenative.localgames.BURAN_CONTROLLER_INPUT
import app.gamenative.localgames.BURAN_PHYSICAL_CONTROLLER
import app.gamenative.localgames.buranControllerBindings
import app.gamenative.localgames.buranControllerInput
import app.gamenative.localgames.buranControllerProfile
import app.gamenative.localgames.BuranCpuPackages
import app.gamenative.localgames.BuranGraphicsPackages
import app.gamenative.localgames.BuranInstalledProton
import app.gamenative.localgames.BuranSteamClientHost
import app.gamenative.localgames.BuranSysVShm
import app.gamenative.localgames.BuranPulseAudio
import app.gamenative.localgames.BuranSteamAuth
import app.gamenative.externaldisplay.DsHomeSecondScreen
import app.gamenative.externaldisplay.BuranCompanionControls
import app.gamenative.externaldisplay.BuranQuickMenuSessions
import app.gamenative.localgames.LocalContainerLaunch
import app.gamenative.utils.PlatformAuthUtils
import app.gamenative.utils.PlatformOAuthHandlers
import app.gamenative.utils.rememberHasExternalDisplay
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.CommunityFeedbackLinks
import app.gamenative.utils.IntentLaunchManager
import app.gamenative.utils.SteamUtils
import app.gamenative.utils.UpdateChecker
import app.gamenative.utils.UpdateInfo
import app.gamenative.utils.UpdateInstaller
import app.gamenative.utils.LaunchDependencies
import app.gamenative.utils.launchdependencies.LaunchDependencyCallbacks
import app.gamenative.workshop.WorkshopManager
import app.gamenative.workshop.compatibility.SlayTheSpireModTheSpireCompatibility
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.container.ContainerManager
import com.winlator.core.AppUtils
import com.winlator.core.StringUtils
import com.winlator.core.TarCompressorUtils
import com.winlator.xenvironment.ImageFSLegacyMigrator
import com.winlator.xenvironment.ImageFs
import com.winlator.xenvironment.ImageFsInstaller
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientObjects.ECloudPendingRemoteOperation
import java.io.File
import java.io.Closeable
import java.util.Locale
import java.util.Date
import java.util.EnumSet
import kotlin.reflect.KFunction2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

private const val PENDING_LAUNCH_TIMEOUT_MS = 10_000L
private const val SNACKBAR_SHOW_TIMEOUT_MS = 15_000L
private const val STEAM_APP_INFO_AWAIT_MS = 30_000L
private const val PENDING_AFTER_SIGN_IN = "user is now logged in"

/** gbe_fork release-2026_09_27 experimental steamclient + ColdClientLoader, plus StubDRM64; see SteamUtils.replaceSteamclientDll. */
const val STEAM_EMULATOR_ARCHIVE = "experimental-drm-20261029.tzst"

private data class InstallerExecutableSelection(
    val sessionId: String,
    val title: String,
    val candidates: List<String>,
)

/** Used to suspend preLaunchApp while the user decides on large workshop updates. */
private var workshopUpdateDeferred: CompletableDeferred<Boolean>? = null

private fun NavHostController.navigateFromLoginIfNeeded(
    targetRoute: String,
    logTag: String = "PluviaMain",
) {
    val currentRoute = currentDestination?.route
    if (currentRoute == PluviaScreen.LoginUser.route) {
        Timber.tag(logTag).i("Navigating from LoginUser to $targetRoute")
        navigate(targetRoute) {
            popUpTo(PluviaScreen.LoginUser.route) {
                inclusive = true
            }
        }
    }
}

private sealed class GameResolutionResult {
    data class Success(
        val finalAppId: String,
        val gameId: Int,
        val isSteamInstalled: Boolean,
        val isCustomGame: Boolean,
    ) : GameResolutionResult()
    data class NotFound(
        val gameId: Int,
        val originalAppId: String,
    ) : GameResolutionResult()
}

private fun resolveGameAppId(context: Context, appId: String): GameResolutionResult {
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
    val isInstalled = when (gameSource) {
        GameSource.STEAM -> {
            // isAppInstalled uses getAppInfoOf internally to derive the game dir name.
            // if the service hasn't started yet (instance==null), getAppInfoOf returns
            // null → empty dir name → marker check fails → false negative.
            // skip the redundant DB query and fall back to container existence.
            if (SteamService.getAppInfoOf(gameId) != null) {
                SteamService.isAppInstalled(gameId)
            } else {
                ContainerUtils.hasContainer(context, appId)
            }
        }

        GameSource.GOG -> {
            GOGService.isGameInstalled(gameId.toString())
        }

        GameSource.EPIC -> {
            EpicService.isGameInstalled(context, gameId)
        }

        GameSource.AMAZON -> {
            AmazonService.isGameInstalledByAppId(context, gameId)
        }

        GameSource.CUSTOM_GAME -> {
            CustomGameScanner.isGameInstalled(gameId)
        }

        GameSource.ITCH -> {
            val container = runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
            if (container == null) {
                false
            } else if (
                container.getExtra(LocalContainerLaunch.EXTRA_MODE) ==
                LocalContainerLaunch.MODE_INSTALLED_EXE_C
            ) {
                val target = container.getExtra(LocalContainerLaunch.EXTRA_TARGET).trimStart('\\', '/')
                target.isNotBlank() &&
                    java.io.File(container.rootDir, ".wine/drive_c/$target").isFile
            } else {
                // A prepared installer session is launchable even before the game is installed.
                container.getExtra(LocalContainerLaunch.EXTRA_MODE) ==
                    LocalContainerLaunch.MODE_INSTALLER_EXE_A ||
                    container.getExtra(LocalContainerLaunch.EXTRA_MODE) ==
                    LocalContainerLaunch.MODE_INSTALLER_MSI_A
            }
        }

        else -> ContainerUtils.hasContainer(context, appId)
    }

    if (!isInstalled) {
        return GameResolutionResult.NotFound(
            gameId = gameId,
            originalAppId = appId,
        )
    }

    val isSteamInstalled = gameSource == GameSource.STEAM && isInstalled
    val isCustomGame = gameSource == GameSource.CUSTOM_GAME || gameSource == GameSource.ITCH

    return GameResolutionResult.Success(
        finalAppId = appId,
        gameId = gameId,
        isSteamInstalled = isSteamInstalled,
        isCustomGame = isCustomGame,
    )
}


/** Check if launch should be deferred — Steam needs login, GOG/Epic/Amazon need service startup */
private fun needsDeferLaunch(context: Context, appId: String): Boolean {
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    return when (gameSource) {
        GameSource.STEAM -> {
            if (SteamService.isLoggedIn) return false
            // With saved credentials the launch path waits for the login itself (see
            // awaitSteamForLaunch); only a launch that has nothing to sign in with is deferred.
            !SteamUtils.hasStoredCredentials()
        }
        GameSource.GOG -> !GOGService.isRunning
        GameSource.EPIC -> !EpicService.isRunning
        GameSource.AMAZON -> !AmazonService.isRunning
        else -> false
    }
}

/** True when a pending Steam launch waits for the sign-in itself, so it must not time out. */
private fun waitsForSteamSignIn(appId: String): Boolean =
    ContainerUtils.extractGameSourceFromContainerId(appId) == GameSource.STEAM &&
        !SteamService.isLoggedIn

/**
 * Waits for Steam before the installed check, so a cold or queued intent launch is not judged
 * "not installed" while the service is still signing in. Returns after the wait at the latest.
 */
private suspend fun awaitSteamForLaunch(
    appId: String,
    waitForAppInfo: Boolean,
    setLoading: (Boolean) -> Unit,
) {
    if (ContainerUtils.extractGameSourceFromContainerId(appId) != GameSource.STEAM) return
    // offline: resolve against what is on disk instead of waiting for a login that cannot happen
    val waitForLogin = !SteamService.isLoggedIn && NetworkMonitor.hasInternet.value
    if (!waitForLogin && !waitForAppInfo) return
    setLoading(true)
    try {
        if (waitForLogin) SteamUtils.awaitSteamLogin()
        if (waitForAppInfo) {
            val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
            withTimeoutOrNull(STEAM_APP_INFO_AWAIT_MS) {
                while (SteamService.getAppInfoOf(gameId)?.receivedPICS != true) {
                    delay(500)
                }
            }
        }
    } finally {
        setLoading(false)
    }
}

/** Show snackbar for a deferred launch based on the game's source. Returns true if shown. */
private fun showDeferredLaunchSnackbar(context: Context, appId: String): Boolean {
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    return when {
        gameSource == GameSource.STEAM && SteamService.isConnected -> {
            SnackbarManager.show(context.getString(R.string.intent_launch_steam_pending))
            true
        }
        gameSource != GameSource.STEAM -> {
            SnackbarManager.show(context.getString(R.string.intent_launch_service_pending))
            true
        }
        else -> false
    }
}

/** Consume pending launch request only if it's a Steam login failure, and show failure snackbar. */
private fun consumePendingSteamLoginError(context: Context) {
    val request = MainActivity.peekPendingLaunchRequest() ?: return
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(request.appId)
    if (gameSource != GameSource.STEAM || SteamService.isLoggedIn) return
    MainActivity.consumePendingLaunchRequest()
    SnackbarManager.show(context.getString(R.string.intent_launch_steam_login_failed))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluviaMain(
    viewModel: MainViewModel = hiltViewModel(),
    navController: NavHostController = rememberNavController(),
    lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var buranSessionAppId by rememberSaveable { mutableStateOf<String?>(null) }
    var buranSessionTitle by rememberSaveable { mutableStateOf("") }
    var explicitSteamOffline by rememberSaveable { mutableStateOf(false) }
    var buranDashboard by remember { mutableStateOf<DsHomeSecondScreen.Model?>(null) }
    val buranLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val appId = buranSessionAppId
        viewModel.finishBuranLaunch(context)
        buranSessionAppId = null
        buranSessionTitle = ""
        buranDashboard?.let(DsHomeSecondScreen::clearIfCurrent)
        buranDashboard = null
        when (result.data?.getStringExtra("outcome")) {
            "exited", "stopped" -> appId?.let { PluviaApp.events.emit(AndroidEvent.BuranSessionFinished(it)) }
            "failed" -> result.data?.getStringExtra("message")?.takeIf { it.isNotBlank() }?.let { SnackbarManager.show(it) }
        }
    }

    val hasExternalDisplay = rememberHasExternalDisplay()
    val buranHudOnLowerScreen = hasExternalDisplay && DsHomeSecondScreen.presentationActive
    LaunchedEffect(buranHudOnLowerScreen) {
        viewModel.setBuranHudDestination(buranHudOnLowerScreen)
    }
    fun publishBuranDashboard(): DsHomeSecondScreen.Model? {
        if (!hasExternalDisplay || buranSessionAppId == null) return null
        return buranDashboard ?: DsHomeSecondScreen.Model(
            owner = DsHomeSecondScreen.Owner.GAME,
            mode = DsHomeSecondScreen.Mode.GAME_DASHBOARD,
            dashboardTitle = buranSessionTitle,
            buranControls = viewModel.buranCompanionControls,
            dashboardStatus = {
                val guestReady by viewModel.buranGuestReady.collectAsState()
                stringResource(
                    if (guestReady) R.string.second_screen_game_running else R.string.second_screen_buran_session_active,
                )
            },
        ).also { dashboard ->
            buranDashboard = dashboard
            DsHomeSecondScreen.publish(dashboard)
        }
    }
    DisposableEffect(hasExternalDisplay, buranSessionAppId, buranSessionTitle) {
        val dashboard = publishBuranDashboard()
        onDispose {
            dashboard?.let(DsHomeSecondScreen::clearIfCurrent)
            if (buranDashboard === dashboard) buranDashboard = null
        }
    }
    fun launchBuranGame(intent: Intent, cloudSession: BuranSteamCloudSession?, steamOnline: Boolean, steamHost: Closeable?) {
        check(buranSessionAppId == null) { context.getString(R.string.second_screen_buran_session_active) }
        val appId = checkNotNull(intent.getStringExtra("installKey"))
        buranSessionAppId = appId
        buranSessionTitle = intent.getStringExtra("title").orEmpty()
        val launchId = java.util.UUID.randomUUID().toString()
        val nativeSteamClient = intent.getBundleExtra("steamBionicRuntime")?.getBoolean("steamClient", true) == true
        viewModel.setBuranLaunch(launchId, buranHudOnLowerScreen, appId, cloudSession, steamOnline, steamHost, nativeSteamClient)
        try {
            intent.putExtra("dualScreen", buranHudOnLowerScreen)
            intent.putExtra(
                BuranQuickMenuSessions.EXTRA_MENU,
                BuranQuickMenuSessions.openToken(context, launchId, viewModel.buranCompanionControls),
            )
            intent.putExtra(
                BuranQuickMenuSessions.EXTRA_MENU_BUTTON,
                PrefManager.gamepadQuickMenuButton,
            )
            intent.putExtra("sessionStatus", buranStatusReceiver(
                appId = appId,
                gameName = buranSessionTitle,
                onReady = { controls -> viewModel.onBuranGuestReady(launchId, controls) },
                onMangoHudStatus = { sessionId, available, enabled ->
                    viewModel.onBuranMangoHudStatus(launchId, sessionId, available, enabled)
                },
                onHudTelemetry = { sessionId, fps, generatedFps ->
                    viewModel.onBuranHudTelemetry(launchId, sessionId, fps, generatedFps)
                },
                onHudVisibility = { sessionId, enabled ->
                    viewModel.onBuranHudVisibility(launchId, sessionId, enabled)
                },
                onFramegenStatus = { sessionId, requested, active, failed ->
                    viewModel.onBuranFramegenStatus(context, launchId, sessionId, requested, active, failed)
                },
                onKeyboardRequested = { sessionId ->
                    viewModel.buranCompanionControls.value?.takeIf { it.sessionId == sessionId }?.keyboardOpen = true
                },
            ))
            publishBuranDashboard()
            buranLauncher.launch(intent)
        } catch (error: Exception) {
            buranSessionAppId = null
            buranSessionTitle = ""
            viewModel.finishBuranLaunch(context)
            buranDashboard?.let(DsHomeSecondScreen::clearIfCurrent)
            buranDashboard = null
            throw error
        }
    }

    // Global two-axis layer model (L0 game / L1 shell / L2 quick / L3 system / L4 dialog).
    // Owned here so the system menu can overlay any screen incl. in-game.
    val layerController = rememberLayerController()
    val lifecycleScope = lifecycleOwner.lifecycleScope

    val state by viewModel.state.collectAsStateWithLifecycle()

    var requestDownloads by remember { mutableStateOf(false) }
    var notificationPermissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        notificationPermissionGranted = isGranted
    }

    var msgDialogState by rememberSaveable(stateSaver = MessageDialogState.Saver) {
        mutableStateOf(MessageDialogState(false))
    }
    val setMessageDialogState: (MessageDialogState) -> Unit = { msgDialogState = it }

    var gameFeedbackState by rememberSaveable(stateSaver = GameFeedbackDialogState.Saver) {
        mutableStateOf(GameFeedbackDialogState(false))
    }
    var installerExecutableSelection by remember {
        mutableStateOf<InstallerExecutableSelection?>(null)
    }
    var installerFailureSessionId by remember {
        mutableStateOf<String?>(null)
    }

    var hasBack by rememberSaveable { mutableStateOf(navController.previousBackStackEntry?.destination?.route != null) }

    var isConnecting by rememberSaveable { mutableStateOf(false) }
    var shownPendingLaunchSnackbar by rememberSaveable { mutableStateOf(false) }
    // incremented each time a launch is deferred, so the timeout restarts per request
    var pendingLaunchGeneration by rememberSaveable { mutableIntStateOf(0) }

    var gameBackAction by remember { mutableStateOf<() -> Unit?>({}) }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }

    var openContainerConfigForAppId by rememberSaveable { mutableStateOf<String?>(null) }

    // Track if connection banner was dismissed by user
    var connectionBannerDismissed by rememberSaveable { mutableStateOf(false) }

    // suppress CONNECTING banner during first attempt; DISCONNECTED always shows
    var initialConnectDone by rememberSaveable { mutableStateOf(SteamService.isConnected) }

    // Track previous connection state to detect actual changes (not just recomposition)
    val previousConnectionState = remember { mutableStateOf(state.connectionState) }

    // Reset dismissed state only when connection state actually changes
    LaunchedEffect(state.connectionState) {
        if (previousConnectionState.value != state.connectionState) {
            connectionBannerDismissed = false
            previousConnectionState.value = state.connectionState
        }
        // first attempt resolved (connected or failed)
        if (state.connectionState != ConnectionState.CONNECTING) {
            initialConnectDone = true
        }
    }

    // Check for updates on app start
    LaunchedEffect(Unit) {
        if (BuildConfig.MODERN_ANDROID) return@LaunchedEffect
        val checkedUpdateInfo = UpdateChecker.checkForUpdate(context)
        if (checkedUpdateInfo != null) {
            val appVersionCode = BuildConfig.VERSION_CODE
            val serverVersionCode = checkedUpdateInfo.versionCode
            Timber.i("Update check: app versionCode=$appVersionCode, server versionCode=$serverVersionCode")
            if (appVersionCode < serverVersionCode) {
                updateInfo = checkedUpdateInfo
                viewModel.setUpdateInfo(checkedUpdateInfo)
            }
        }
    }

    // shown while an intent launch waits for Steam to sign in before the installed check
    val showSteamWaitDialog: (Boolean) -> Unit = { visible ->
        viewModel.setLoadingDialogVisible(visible)
        if (visible) {
            viewModel.setLoadingDialogMessage(context.getString(R.string.connecting_to_steam))
            viewModel.setLoadingDialogProgress(-1f)
        }
    }

    // shared intent-launch path. resolves isOffline at the call site because intent launches can
    // arrive pre-login (cold-boot via stored creds) and downstream cloud-sync needs a settled answer.
    val launchIntentApp: (resolvedAppId: String, hasTemporaryOverride: Boolean) -> Unit = launchIntent@{ resolvedAppId, hasTemporaryOverride ->
        if (buranSessionAppId != null) return@launchIntent
        if (PrefManager.shortcutOpensGamePage) {
            // Pinned launcher shortcut in "open game page" mode: land on the
            // library with this game selected instead of booting the container.
            viewModel.setRequestedLibraryAppId(resolvedAppId)
            if (navController.currentDestination?.route?.startsWith(PluviaScreen.Home.route) != true) {
                navController.navigate(PluviaScreen.Home.route + "?offline=false")
            }
        } else if (navController.currentDestination?.route != PluviaScreen.XServer.route ||
            viewModel.state.value.launchedAppId != resolvedAppId
        ) {
        val requestedGameId = runCatching { ContainerUtils.extractGameIdFromContainerId(resolvedAppId) }.getOrNull()
        if (SteamService.keepAlive && requestedGameId != null && ActiveGameRegistry.get()?.appId == requestedGameId) {
            Timber.i("[PluviaMain]: Game $resolvedAppId already running; bringing XServer screen forward")
            viewModel.setLaunchedAppId(resolvedAppId)
            if (navController.currentDestination?.route != PluviaScreen.XServer.route) {
                navController.navigate(PluviaScreen.XServer.route)
            }
        } else {
            MainActivity.wasLaunchedViaExternalIntent = true
            viewModel.setLaunchedAppId(resolvedAppId)
            viewModel.setBootToContainer(false)
            scope.launch(Dispatchers.IO) {
                val gameSource = ContainerUtils.extractGameSourceFromContainerId(resolvedAppId)
                val isOffline = when {
                    gameSource != GameSource.STEAM -> false
                    SteamService.isLoggedIn -> false
                    !NetworkMonitor.hasInternet.value -> true
                    else -> {
                        viewModel.setLoadingDialogVisible(true)
                        viewModel.setLoadingDialogMessage(context.getString(R.string.connecting_to_steam))
                        viewModel.setLoadingDialogProgress(-1f)
                        !SteamUtils.awaitSteamLogin()
                    }
                }
                // sync viewModel — dialog retries + replaceSteamApi read isOffline.value
                viewModel.setOffline(isOffline)
                preLaunchApp(
                    context = context,
                    appId = resolvedAppId,
                    useTemporaryOverride = hasTemporaryOverride,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = isOffline,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = ::launchBuranGame,
                )
            }
        }
        }
    }

    // process pending launch request from cold start (event bus has no replay)
    LaunchedEffect(Unit) {
        MainActivity.consumePendingLaunchRequest()?.let { launchRequest ->
            Timber.i("[PluviaMain]: Processing pending launch request for app ${launchRequest.appId}")
            // defer if service isn't ready yet — will be processed on ServiceReady/OnLogonEnded
            // consume+requeue is safe: both calls are non-suspending, so no other coroutine
            // can interleave between them on the main dispatcher (cooperative scheduling).
            if (needsDeferLaunch(context, launchRequest.appId)) {
                MainActivity.setPendingLaunchRequest(launchRequest)
                pendingLaunchGeneration++
                shownPendingLaunchSnackbar = showDeferredLaunchSnackbar(context, launchRequest.appId)
                return@let
            }
            awaitSteamForLaunch(
                launchRequest.appId,
                waitForAppInfo = false,
                setLoading = showSteamWaitDialog,
            )
            when (val resolution = resolveGameAppId(context, launchRequest.appId)) {
                is GameResolutionResult.Success -> {
                    if (launchRequest.containerConfig != null) {
                        IntentLaunchManager.applyTemporaryConfigOverride(
                            context, launchRequest.appId, launchRequest.containerConfig,
                        )
                    }
                    launchIntentApp(resolution.finalAppId, launchRequest.containerConfig != null)
                }

                is GameResolutionResult.NotFound -> {
                    val appName = ContainerUtils.resolveGameName(resolution.originalAppId)
                    Timber.w("[PluviaMain]: Game not installed: $appName (${launchRequest.appId})")
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_FAIL,
                        title = context.getString(R.string.game_not_installed_title),
                        message = context.getString(R.string.game_not_installed_message, appName),
                        dismissBtnText = context.getString(R.string.ok),
                    )
                }
            }
        }
    }

    // timeout stale pending requests — if service never starts, don't hang indefinitely
    // keyed on generation so timeout restarts each time a new request is deferred
    LaunchedEffect(pendingLaunchGeneration) {
        if (pendingLaunchGeneration == 0) return@LaunchedEffect
        delay(PENDING_LAUNCH_TIMEOUT_MS)
        MainActivity.peekPendingLaunchRequest()?.let { request ->
            if (waitsForSteamSignIn(request.appId)) {
                // a Steam launch waits for the sign-in itself: keep the request instead of dropping it
                Timber.tag("IntentLaunch").i("Pending launch still waiting for Steam sign-in: ${request.appId}")
                if (!shownPendingLaunchSnackbar) {
                    shownPendingLaunchSnackbar = true
                    SnackbarManager.show(context.getString(R.string.intent_launch_sign_in_required))
                }
                return@let
            }
            if (needsDeferLaunch(context, request.appId)) {
                Timber.tag("IntentLaunch").w("Pending launch timed out for ${request.appId}")
                MainActivity.consumePendingLaunchRequest()
                SnackbarManager.show(context.getString(R.string.intent_launch_service_timeout))
            }
        }
    }

    // shared handler for deferred intent launches (Steam login, GOG/Epic/Amazon service startup)
    val processPendingLaunch: suspend (String) -> Unit = { reason ->
        MainActivity.consumePendingLaunchRequest()?.let { launchRequest ->
            Timber.tag("IntentLaunch")
                .i("Processing pending launch for ${launchRequest.appId} ($reason)")
            awaitSteamForLaunch(
                launchRequest.appId,
                waitForAppInfo = reason == PENDING_AFTER_SIGN_IN,
                setLoading = showSteamWaitDialog,
            )
            when (val resolution = resolveGameAppId(context, launchRequest.appId)) {
                is GameResolutionResult.NotFound -> {
                    val appName = ContainerUtils.resolveGameName(resolution.originalAppId)
                    Timber.tag("IntentLaunch").w("Game not installed: $appName (${launchRequest.appId})")
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_FAIL,
                        title = context.getString(R.string.game_not_installed_title),
                        message = context.getString(R.string.game_not_installed_message, appName),
                        dismissBtnText = context.getString(R.string.ok),
                    )
                }

                is GameResolutionResult.Success -> {
                    if (launchRequest.containerConfig != null) {
                        IntentLaunchManager.applyTemporaryConfigOverride(
                            context, launchRequest.appId, launchRequest.containerConfig,
                        )
                    }
                    val homeRoute = PluviaScreen.Home.route + "?offline={offline}"
                    if (navController.currentDestination?.route != homeRoute) {
                        navController.navigate(PluviaScreen.Home.route + "?offline=false") {
                            popUpTo(navController.graph.startDestinationId) { saveState = false }
                        }
                    }
                    // finalAppId — track what actually launched (may differ from launchRequest.appId after resolution)
                    launchIntentApp(resolution.finalAppId, launchRequest.containerConfig != null)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                MainViewModel.MainUiEvent.LaunchApp -> {
                    navController.navigate(PluviaScreen.XServer.route)
                }

                is MainViewModel.MainUiEvent.ExternalGameLaunch -> {
                    Timber.i("[PluviaMain]: Received ExternalGameLaunch UI event for app ${event.appId}")

                    // defer if service isn't ready yet
                    if (needsDeferLaunch(context, event.appId)) {
                        // preserve any container config override already applied by handleLaunchIntent
                        MainActivity.setPendingLaunchRequest(
                            IntentLaunchManager.LaunchRequest(
                                appId = event.appId,
                                containerConfig = IntentLaunchManager.getTemporaryOverride(event.appId),
                            )
                        )
                        pendingLaunchGeneration++
                        shownPendingLaunchSnackbar = showDeferredLaunchSnackbar(context, event.appId)
                        return@collect
                    }

                    awaitSteamForLaunch(
                        event.appId,
                        waitForAppInfo = false,
                        setLoading = showSteamWaitDialog,
                    )
                    when (val resolution = resolveGameAppId(context, event.appId)) {
                        is GameResolutionResult.Success -> {
                            Timber.i("[PluviaMain]: Using appId: ${resolution.finalAppId} (original: ${event.appId}, isSteamInstalled: ${resolution.isSteamInstalled}, isCustomGame: ${resolution.isCustomGame})")
                            launchIntentApp(
                                resolution.finalAppId,
                                IntentLaunchManager.hasTemporaryOverride(resolution.finalAppId),
                            )
                        }

                        is GameResolutionResult.NotFound -> {
                            val appName = ContainerUtils.resolveGameName(resolution.originalAppId)
                            Timber.w("[PluviaMain]: Game not installed: $appName (${event.appId})")
                            msgDialogState = MessageDialogState(
                                visible = true,
                                type = DialogType.SYNC_FAIL,
                                title = context.getString(R.string.game_not_installed_title),
                                message = context.getString(R.string.game_not_installed_message, appName),
                                dismissBtnText = context.getString(R.string.ok),
                            )
                        }
                    }
                }

                MainViewModel.MainUiEvent.OnBackPressed -> {
                    if (SteamService.keepAlive){
                        gameBackAction?.invoke() ?: run { navController.popBackStack() }
                    } else if (hasBack) {
                        // TODO: check if back leads to log out and present confidence modal
                        navController.popBackStack()
                    } else {
                        // TODO: quit app?
                    }
                }

                MainViewModel.MainUiEvent.OnLoggedOut -> {
                    // Clear persisted route so next login starts fresh from Home
                    viewModel.clearPersistedRoute()
                    // Pop stack and go back to login
                    navController.popBackStack(
                        route = PluviaScreen.LoginUser.route,
                        inclusive = false,
                        saveState = false,
                    )
                }

                is MainViewModel.MainUiEvent.OnLogonEnded -> {
                    when (event.result) {
                        LoginResult.Success -> {
                            val pending = MainActivity.peekPendingLaunchRequest()
                            if (pending != null && !needsDeferLaunch(context, pending.appId)) {
                                processPendingLaunch(PENDING_AFTER_SIGN_IN)
                            } else if (pending == null && PluviaApp.xEnvironment == null) {
                                val currentRoute = navController.currentDestination?.route
                                val targetRoute = viewModel.getPersistedRoute() ?: PluviaScreen.Home.route
                                if (currentRoute == PluviaScreen.LoginUser.route) {
                                    navController.navigateFromLoginIfNeeded(targetRoute, "LogonEnded")
                                } else if (currentRoute == PluviaScreen.Home.route + "?offline={offline}") {
                                    val isCurrentlyOffline = navController.currentBackStackEntry
                                        ?.arguments?.getBoolean("offline") ?: false
                                    if (isCurrentlyOffline && !explicitSteamOffline) {
                                        // Do not replace the Home back-stack entry just because Steam
                                        // connected after an offline start. Replacing it destroys the
                                        // LibraryViewModel and produces a visible black flash while the
                                        // whole library is created again.
                                        viewModel.setOffline(false)
                                    }
                                }
                            }
                        }

                        LoginResult.Failed -> {
                            Timber.i("Login failed: ${event.result}")
                            consumePendingSteamLoginError(context)
                        }

                        else -> {
                            Timber.i("Received non-result: ${event.result}")
                        }
                    }
                }

                is MainViewModel.MainUiEvent.SteamDisconnected -> {
                    if (event.isTerminal) {
                        shownPendingLaunchSnackbar = false
                        consumePendingSteamLoginError(context)
                    } else if (!shownPendingLaunchSnackbar) {
                        val appId = MainActivity.peekPendingLaunchRequest()?.appId
                        if (appId != null && needsDeferLaunch(context, appId)) {
                            shownPendingLaunchSnackbar = true
                            SnackbarManager.show(context.getString(R.string.intent_launch_steam_pending))
                        }
                    }
                }

                MainViewModel.MainUiEvent.ServiceReady -> {
                    val pending = MainActivity.peekPendingLaunchRequest()
                    // a Steam request waits for the login, not for the service: releasing it here
                    // would run the installed check before the library arrived
                    if (pending != null &&
                        ContainerUtils.extractGameSourceFromContainerId(pending.appId) != GameSource.STEAM &&
                        !needsDeferLaunch(context, pending.appId)
                    ) {
                        processPendingLaunch("service now ready")
                    }
                }

                is MainViewModel.MainUiEvent.ShowGameFeedbackDialog -> {
                    gameFeedbackState = GameFeedbackDialogState(
                        visible = true,
                        appId = event.appId,
                    )
                }

                is MainViewModel.MainUiEvent.SelectInstallerExecutable -> {
                    installerExecutableSelection = InstallerExecutableSelection(
                        sessionId = event.sessionId,
                        title = event.title,
                        candidates = event.candidates,
                    )
                }

                is MainViewModel.MainUiEvent.InstallerCompletionFailed -> {
                    installerFailureSessionId = event.sessionId
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_FAIL,
                        title = context.getString(R.string.installer_completion_failed_title, event.title),
                        message = event.reason,
                        confirmBtnText = if (event.sessionId != null) {
                            context.getString(R.string.installer_browse_all_executables)
                        } else {
                            "Confirm"
                        },
                        actionBtnText = if (event.sessionId != null) {
                            context.getString(R.string.installer_run_again)
                        } else {
                            null
                        },
                        dismissBtnText = context.getString(R.string.ok),
                    )
                }

                is MainViewModel.MainUiEvent.InstallerCompleted -> {
                    SnackbarManager.show(context.getString(R.string.installer_completed_message, event.title))
                }

                is MainViewModel.MainUiEvent.RetryInstallerLaunch -> {
                    preLaunchApp(
                        context = context,
                        appId = event.appId,
                        skipCloudSync = true,
                        setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                        setLoadingProgress = viewModel::setLoadingDialogProgress,
                        setLoadingMessage = viewModel::setLoadingDialogMessage,
                        setMessageDialogState = setMessageDialogState,
                        onSuccess = viewModel::launchApp,
                        isOffline = viewModel.isOffline.value,
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.recoverInstallerSessions(context)
    }

    LaunchedEffect(navController) {
        Timber.i("navController changed")

        if (!state.hasLaunched) {
            viewModel.setHasLaunched(true)

            Timber.i("Creating on destination changed listener")

            PluviaApp.onDestinationChangedListener = NavController.OnDestinationChangedListener { _, destination, _ ->
                Timber.i("onDestinationChanged to ${destination.route}")
                // in order not to trigger the screen changed launch effect
                viewModel.setCurrentScreen(destination.route)
            }
            PluviaApp.events.emit(AndroidEvent.StartOrientator)
        } else {
            PluviaApp.onDestinationChangedListener?.let {
                navController.removeOnDestinationChangedListener(it)
            }
        }

        PluviaApp.onDestinationChangedListener?.let {
            navController.addOnDestinationChangedListener(it)
        }
    }

    // TODO merge to VM?
    LaunchedEffect(state.currentScreen) {
        // do the following each time we navigate to a new screen
        if (state.resettedScreen != state.currentScreen) {
            viewModel.setScreen()
            // Log.d("PluviaMain", "Screen changed to $currentScreen, resetting some values")
            // TODO: remove this if statement once XServerScreen orientation change bug is fixed
            if (state.currentScreen != PluviaScreen.XServer) {
                // Hide or show status bar based on if in game or not
                val shouldShowStatusBar = !PrefManager.hideStatusBarWhenNotInGame
                PluviaApp.events.emit(AndroidEvent.SetSystemUIVisibility(shouldShowStatusBar))

                // reset system ui visibility based on user preference
                // TODO: add option for user to set
                // reset available orientations
                PluviaApp.events.emit(AndroidEvent.SetAllowedOrientation(EnumSet.of(Orientation.UNSPECIFIED)))
            }
            // find out if back is available
            hasBack = navController.previousBackStackEntry?.destination?.route != null
        }
    }

    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Only attempt reconnection if not already connected/connecting and not in offline mode
            val shouldAttemptReconnect = !state.isSteamConnected &&
                !isConnecting &&
                !SteamService.keepAlive

            if (shouldAttemptReconnect) {
                Timber.d("[PluviaMain]: Steam not connected - attempting reconnection")
                isConnecting = true
                viewModel.startConnecting()
                context.startForegroundService(Intent(context, SteamService::class.java))
            }

            // Start GOGService if user has GOG
            if (app.gamenative.service.gog.GOGService.hasStoredCredentials(context) &&
                !app.gamenative.service.gog.GOGService.isRunning
            ) {
                Timber.tag("GOG").d("[PluviaMain]: Starting GOGService for logged-in user")
                app.gamenative.service.gog.GOGService.start(context)
            } else {
                Timber.tag("GOG").d("GOG SERVICE Not going to start: ${app.gamenative.service.gog.GOGService.isRunning}")
            }

            // Start EpicService if user has Epic credentials
            if (app.gamenative.service.epic.EpicService.hasStoredCredentials(context) &&
                !app.gamenative.service.epic.EpicService.isRunning
            ) {
                Timber.d("[PluviaMain]: Starting EpicService for logged-in user")
                app.gamenative.service.epic.EpicService.start(context)
            }

            // Start AmazonService if user has Amazon credentials
            if (AmazonService.hasStoredCredentials(context) &&
                !AmazonService.isRunning
            ) {
                Timber.d("[PluviaMain]: Starting AmazonService for logged-in user")
                AmazonService.start(context)
            }

            // Handle navigation when already logged in (e.g., app resumed with active session)
            // Only navigate if currently on LoginUser screen to avoid disrupting user's current view
            if (PlatformAuthUtils.isSignedInToAnyPlatform(context) && !SteamService.keepAlive) {
                val baseRoute = viewModel.getPersistedRoute() ?: PluviaScreen.Home.route
                val targetRoute = if (SteamService.isLoggedIn) {
                    baseRoute
                } else {
                    // Non-Steam platforms: ensure offline param for Home
                    if (baseRoute.startsWith(PluviaScreen.Home.route)) {
                        PluviaScreen.Home.route + "?offline=true"
                    } else {
                        baseRoute
                    }
                }
                navController.navigateFromLoginIfNeeded(targetRoute, "ResumeSession")
            }
        }
    }

    // Listen for connection state changes - reset local isConnecting flag
    LaunchedEffect(state.isSteamConnected) {
        if (state.isSteamConnected) {
            isConnecting = false
        }
    }

    // Listen for save container config prompt
    var pendingSaveAppId by rememberSaveable { mutableStateOf<String?>(null) }
    val onPromptSaveConfig: (AndroidEvent.PromptSaveContainerConfig) -> Unit = { event ->
        pendingSaveAppId = event.appId
        msgDialogState = MessageDialogState(
            visible = true,
            type = DialogType.SAVE_CONTAINER_CONFIG,
            title = context.getString(R.string.save_container_settings_title),
            message = context.getString(R.string.save_container_settings_message),
            confirmBtnText = context.getString(R.string.save),
            dismissBtnText = context.getString(R.string.discard),
        )
    }

    // Listen for game feedback request
    val onShowGameFeedback: (AndroidEvent.ShowGameFeedback) -> Unit = { event ->
        gameFeedbackState = GameFeedbackDialogState(
            visible = true,
            appId = event.appId,
        )
    }

    LaunchedEffect(Unit) {
        PluviaApp.events.on<AndroidEvent.PromptSaveContainerConfig, Unit>(onPromptSaveConfig)
        PluviaApp.events.on<AndroidEvent.ShowGameFeedback, Unit>(onShowGameFeedback)
    }

    DisposableEffect(Unit) {
        onDispose {
            PluviaApp.events.off<AndroidEvent.PromptSaveContainerConfig, Unit>(onPromptSaveConfig)
            PluviaApp.events.off<AndroidEvent.ShowGameFeedback, Unit>(onShowGameFeedback)
        }
    }

    val onDismissRequest: (() -> Unit)?
    val onDismissClick: (() -> Unit)?
    val onConfirmClick: (() -> Unit)?
    var onActionClick: (() -> Unit)? = null
    val retryBuran: ((Intent, BuranSteamCloudSession?, Boolean, Closeable?) -> Unit)? =
        if (msgDialogState.retryWithBuran) ::launchBuranGame else null
    when (msgDialogState.type) {
        DialogType.BURAN_STEAM_CLIENT_UNAVAILABLE -> {
            onConfirmClick = null
            onDismissClick = { setMessageDialogState(MessageDialogState(false)) }
            onDismissRequest = onDismissClick
        }

        DialogType.BURAN_STEAM_LOGIN_UNAVAILABLE -> {
            fun resumeLaunch(skipCloud: Boolean) {
                setMessageDialogState(MessageDialogState(false))
                if (!skipCloud) viewModel.retryConnection()
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    skipCloudSync = skipCloud,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = ::launchBuranGame,
                    retrySteamLogin = !skipCloud,
                )
            }
            onConfirmClick = { resumeLaunch(skipCloud = false) }
            onActionClick = { resumeLaunch(skipCloud = true) }
            onDismissClick = { setMessageDialogState(MessageDialogState(false)) }
            onDismissRequest = onDismissClick
        }

        DialogType.SYNC_CONFLICT -> {
            onConfirmClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    preferredSave = SaveLocation.Remote,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    preferredSave = SaveLocation.Local,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(false)
            }
        }

        DialogType.SYNC_FAIL -> {
            val failedSessionId = installerFailureSessionId
            onConfirmClick = if (failedSessionId != null) {
                {
                    setMessageDialogState(MessageDialogState(false))
                    installerFailureSessionId = null
                    viewModel.browseAllInstallerExecutables(context, failedSessionId)
                }
            } else {
                {
                    setMessageDialogState(MessageDialogState(false))
                    preLaunchApp(
                        context = context,
                        appId = state.launchedAppId,
                        skipCloudSync = true,
                        setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                        setLoadingProgress = viewModel::setLoadingDialogProgress,
                        setLoadingMessage = viewModel::setLoadingDialogMessage,
                        setMessageDialogState = setMessageDialogState,
                        onSuccess = viewModel::launchApp,
                        isOffline = viewModel.isOffline.value,
                        explicitSteamOffline = explicitSteamOffline,
                        launchWithBuran = retryBuran,
                    )
                }
            }
            if (failedSessionId != null) {
                onActionClick = {
                    setMessageDialogState(MessageDialogState(false))
                    installerFailureSessionId = null
                    viewModel.retryInstallerSession(context, failedSessionId)
                }
            }
            onDismissClick = {
                installerFailureSessionId = null
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                installerFailureSessionId = null
                setMessageDialogState(MessageDialogState(false))
            }
        }


        DialogType.EXECUTABLE_NOT_FOUND -> {
            onConfirmClick = null
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onActionClick = {
                setMessageDialogState(MessageDialogState(false))
                openContainerConfigForAppId = state.launchedAppId
            }
        }

        DialogType.SYNC_IN_PROGRESS -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    skipCloudSync = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.PENDING_UPLOAD_IN_PROGRESS -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.PENDING_UPLOAD -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_SESSION_ACTIVE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.ACCOUNT_SESSION_ACTIVE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                viewModel.viewModelScope.launch {
                    // Kick only the game on the other device and wait briefly for confirmation
                    SteamService.kickPlayingSession(onlyGame = true)
                    preLaunchApp(
                        context = context,
                        appId = state.launchedAppId,
                        useTemporaryOverride = IntentLaunchManager.hasTemporaryOverride(state.launchedAppId),
                        setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                        setLoadingProgress = viewModel::setLoadingDialogProgress,
                        setLoadingMessage = viewModel::setLoadingDialogMessage,
                        setMessageDialogState = setMessageDialogState,
                        onSuccess = viewModel::launchApp,
                        isOffline = viewModel.isOffline.value,
                        bootToContainer = state.bootToContainer,
                        explicitSteamOffline = explicitSteamOffline,
                        launchWithBuran = retryBuran,
                    )
                }
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_SESSION_SUSPENDED -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.PENDING_OPERATION_NONE -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.MULTIPLE_PENDING_OPERATIONS -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                    explicitSteamOffline = explicitSteamOffline,
                    launchWithBuran = retryBuran,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.CRASH -> {
            onDismissClick = null
            onDismissRequest = {
                viewModel.setHasCrashedLastStart(false)
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = {
                viewModel.setHasCrashedLastStart(false)
                setMessageDialogState(MessageDialogState(false))
            }
            onActionClick = {
                CrashHandler.buildCrashEmailIntent(context)?.let { intent ->
                    context.startActivity(
                        Intent.createChooser(intent, context.getString(R.string.crash_report_send_title)),
                    )
                }
                viewModel.setHasCrashedLastStart(false)
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.SAVE_CONTAINER_CONFIG -> {
            onConfirmClick = {
                // Save the container config permanently
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.getEffectiveContainerConfig(context, appId)?.let { config ->
                        ContainerUtils.applyToContainer(context, appId, config)
                        Timber.i("[PluviaMain]: Saved container configuration for app $appId")
                    }
                    // Clear the temporary override after saving
                    IntentLaunchManager.clearTemporaryOverride(appId)
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissClick = {
                // Discard the temporary config and restore original
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.restoreOriginalConfiguration(context, appId)
                    IntentLaunchManager.clearTemporaryOverride(appId)
                    Timber.i("[PluviaMain]: Discarded temporary config and restored original for app $appId")
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                // Treat closing dialog as discard
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.restoreOriginalConfiguration(context, appId)
                    IntentLaunchManager.clearTemporaryOverride(appId)
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_UPDATE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                val updateInfo = viewModel.updateInfo.value
                if (updateInfo != null) {
                    scope.launch {
                        viewModel.setLoadingDialogVisible(true)
                        viewModel.setLoadingDialogMessage("Downloading update...")
                        viewModel.setLoadingDialogProgress(0f)

                        val success = UpdateInstaller.downloadAndInstall(
                            context = context,
                            downloadUrl = updateInfo.downloadUrl,
                            versionName = updateInfo.versionName,
                            onProgress = { progress ->
                                viewModel.setLoadingDialogProgress(progress)
                            },
                            expectedSha256 = updateInfo.sha256,
                            expectedSizeBytes = updateInfo.sizeBytes,
                            expectedPackageName = updateInfo.packageName,
                        )

                        viewModel.setLoadingDialogVisible(false)
                        if (!success) {
                            msgDialogState = MessageDialogState(
                                visible = true,
                                type = DialogType.SYNC_FAIL,
                                title = context.getString(R.string.main_update_failed_title),
                                message = context.getString(R.string.main_update_failed_message),
                                dismissBtnText = context.getString(R.string.ok),
                            )
                        }
                    }
                }
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.WORKSHOP_UPDATE_PROMPT -> {
            onConfirmClick = {
                workshopUpdateDeferred?.complete(true)
            }
            onDismissClick = {
                workshopUpdateDeferred?.complete(false)
            }
            onDismissRequest = {
                workshopUpdateDeferred?.complete(false)
            }
        }

        else -> {
            onDismissRequest = null
            onDismissClick = null
            onConfirmClick = null
        }
    }

    val snackbarController = LocalSnackbarHostController.current
    var exitSnackbarVisible by remember { mutableStateOf(false) }

    LaunchedEffect(snackbarController) {
        SnackbarManager.messages.collect { message ->
            if (
                withTimeoutOrNull(SNACKBAR_SHOW_TIMEOUT_MS) {
                    snackbarController.hostState.showSnackbar(message)
                } == null
            ) {
                Timber.w("[Snackbar]: Display timed out before dismissal")
            }
            // snackbar dismissed (timeout or new message) — reset exit flag
            exitSnackbarVisible = false
        }
    }

    BackHandler(enabled = state.loadingDialogVisible && !SteamService.keepAlive) {
        // TODO: Make prelaunch/loading operations cancellable so Back can exit safely.
    }

    // Platform OAuth launchers used by the global system menu (store account rows).
    val gogOAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            val message = result.data?.getStringExtra(GOGOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.gog_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        val code = result.data?.getStringExtra(GOGOAuthActivity.EXTRA_AUTH_CODE)
        if (code == null) {
            val message = result.data?.getStringExtra(GOGOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.gog_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        lifecycleScope.launch {
            PlatformOAuthHandlers.handleGogAuthentication(
                context = context,
                authCode = code,
                coroutineScope = lifecycleScope,
                onLoadingChange = { },
                onError = { msg -> if (msg != null) SnackbarManager.show(msg) },
                onSuccess = { SnackbarManager.show(context.getString(R.string.gog_login_success_title)) },
                onDialogClose = { },
            )
        }
    }

    val epicOAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            val message = result.data?.getStringExtra(EpicOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.epic_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        val code = result.data?.getStringExtra(EpicOAuthActivity.EXTRA_AUTH_CODE)
        if (code == null) {
            val message = result.data?.getStringExtra(EpicOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.epic_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        lifecycleScope.launch {
            PlatformOAuthHandlers.handleEpicAuthentication(
                context = context,
                authCode = code,
                coroutineScope = lifecycleScope,
                onLoadingChange = { },
                onError = { msg -> if (msg != null) SnackbarManager.show(msg) },
                onSuccess = { SnackbarManager.show(context.getString(R.string.epic_login_success_title)) },
                onDialogClose = { },
            )
        }
    }

    val amazonOAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            val message = result.data?.getStringExtra(AmazonOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.amazon_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        val code = result.data?.getStringExtra(AmazonOAuthActivity.EXTRA_AUTH_CODE)
        if (code == null) {
            val message = result.data?.getStringExtra(AmazonOAuthActivity.EXTRA_ERROR)
                ?: context.getString(R.string.amazon_login_cancel)
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        lifecycleScope.launch {
            PlatformOAuthHandlers.handleAmazonAuthentication(
                context = context,
                authCode = code,
                coroutineScope = lifecycleScope,
                onLoadingChange = { },
                onError = { msg -> if (msg != null) SnackbarManager.show(msg) },
                onSuccess = { SnackbarManager.show(context.getString(R.string.amazon_login_success_title)) },
                onDialogClose = { },
            )
        }
    }

    val systemIsOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val gogLoggedIn = GOGAuthManager.hasStoredCredentials(context)
    val epicLoggedIn = EpicAuthManager.hasStoredCredentials(context)
    val amazonLoggedIn = AmazonAuthManager.hasStoredCredentials(context)

    val appearance = currentGameplayAppearance(
        appTheme = state.appTheme,
        paletteStyle = state.paletteStyle,
        customThemeJson = state.customThemeJson.takeIf { state.customThemeEnabled },
    )
    appearance.Provide {
        ProvideLayerController(layerController) {
        Box(modifier = Modifier.fillMaxSize()) {
            LoadingDialog(
                visible = state.loadingDialogVisible,
                progress = state.loadingDialogProgress,
                message = state.loadingDialogMessage,
            )

            MessageDialog(
                visible = msgDialogState.visible,
                onDismissRequest = onDismissRequest,
                onConfirmClick = onConfirmClick,
                confirmBtnText = msgDialogState.confirmBtnText,
                onDismissClick = onDismissClick,
                dismissBtnText = msgDialogState.dismissBtnText,
                onActionClick = onActionClick,
                actionBtnText = msgDialogState.actionBtnText,
                icon = msgDialogState.type.icon,
                title = msgDialogState.title,
                message = msgDialogState.message,
            )

            val scope = rememberCoroutineScope()
            var containerConfigForDialog by remember(openContainerConfigForAppId) { mutableStateOf<ContainerData?>(null) }
            LaunchedEffect(openContainerConfigForAppId) {
                val appId = openContainerConfigForAppId
                if (appId == null) {
                    containerConfigForDialog = null
                    return@LaunchedEffect
                }
                containerConfigForDialog = withContext(Dispatchers.IO) {
                    val container = ContainerUtils.getOrCreateContainer(context, appId)
                    ContainerUtils.toContainerData(container)
                }
            }
            openContainerConfigForAppId?.let { appId ->
                containerConfigForDialog?.let { config ->
                    ContainerConfigDialog(
                        visible = true,
                        title = context.getString(R.string.container_config_title),
                        initialConfig = config,
                        onDismissRequest = { openContainerConfigForAppId = null },
                        onSave = { newConfig ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    ContainerUtils.applyToContainer(context, appId, newConfig)
                                }
                                openContainerConfigForAppId = null
                            }
                        },
                    )
                }
            }

            GameFeedbackDialog(
                state = gameFeedbackState,
                onStateChange = { gameFeedbackState = it },
                onDismiss = {
                    gameFeedbackState = GameFeedbackDialogState(visible = false)
                },
                onOpenGithubIssue = { feedbackState ->
                    CommunityFeedbackLinks.open(context, CommunityFeedbackLinks.githubIssueUrl(feedbackState))
                },
            )

            installerExecutableSelection?.let { selection ->
                SingleChoiceDialog(
                    openDialog = true,
                    title = context.getString(R.string.installer_select_executable_title, selection.title),
                    items = selection.candidates,
                    currentItem = -1,
                    onSelected = { index ->
                        val candidate = selection.candidates.getOrNull(index) ?: return@SingleChoiceDialog
                        installerExecutableSelection = null
                        viewModel.selectInstalledExecutable(context, selection.sessionId, candidate)
                    },
                    // A container cannot safely leave installer mode until its launch target is known.
                    onDismiss = { },
                )
            }

            Box(modifier = Modifier.zIndex(10f)) {
                BootingSplash(
                    state = state,
                    onShowGameScreen = viewModel::showGameScreenDuringStartup,
                )
            }

            // Connection status banner (overlay) - dismissible so users can access navigation
            if (state.currentScreen != PluviaScreen.LoginUser && !connectionBannerDismissed && initialConnectDone && !state.isSteamConnected &&
                SteamUtils.hasStoredCredentials()) {
                Box(modifier = Modifier.zIndex(5f)) {
                    ConnectionStatusBanner(
                        connectionState = state.connectionState,
                        connectionMessage = state.connectionMessage,
                        timeoutSeconds = state.connectionTimeoutSeconds,
                        onContinueOffline = {
                            viewModel.continueOffline()
                        },
                        onRetry = {
                            viewModel.retryConnection()
                            context.startForegroundService(Intent(context, SteamService::class.java))
                        },
                        onDismiss = {
                            connectionBannerDismissed = true
                        },
                    )
                }
            }

            val startDestination = rememberSaveable {
                when {
                    SteamService.isLoggedIn -> PluviaScreen.Home.route + "?offline=false"
                    // skip login screen if any service has stored credentials
                    SteamUtils.hasStoredCredentials() ||
                        GOGService.hasStoredCredentials(context) ||
                        EpicService.hasStoredCredentials(context) ||
                        AmazonService.hasStoredCredentials(context) ||
                        app.gamenative.itch.ItchPaths.hasCredentials(context) ->
                        PluviaScreen.Home.route + "?offline=true"
                    else -> PluviaScreen.LoginUser.route
                }
            }

            // GCDS 4.3: fade + 16dp axis slide; direction signals travel
            // (push slides in from the end edge, pop returns from the start edge).
            // NavHost transition lambdas are not composable, so the reduced-motion
            // read happens here and plain specs are captured.
            val navMotionMs = 220
            val reduceMotion = LocalReduceMotion.current
            val navFloatSpec: FiniteAnimationSpec<Float> = if (reduceMotion) snap() else tween(navMotionMs)
            val navIntSpec: FiniteAnimationSpec<IntOffset> = if (reduceMotion) snap() else tween(navMotionMs)
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = {
                    fadeIn(animationSpec = navFloatSpec) +
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = navIntSpec,
                            initialOffset = { it / 4 },
                        )
                },
                exitTransition = {
                    fadeOut(animationSpec = navFloatSpec)
                },
                popEnterTransition = {
                    fadeIn(animationSpec = navFloatSpec) +
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = navIntSpec,
                            initialOffset = { it / 4 },
                        )
                },
                popExitTransition = {
                    fadeOut(animationSpec = navFloatSpec)
                },
            ) {
                /** Login **/
                composable(route = PluviaScreen.LoginUser.route) {
                    UserLoginScreen(
                        connectionState = state.connectionState,
                        onRetryConnection = viewModel::retryConnection,
                        onContinueOffline = {
                            explicitSteamOffline = true
                            navController.navigate(PluviaScreen.Home.route + "?offline=true")
                        },
                        onPlatformSignedIn = {
                            navController.navigate(PluviaScreen.Home.route + "?offline=true") {
                                popUpTo(PluviaScreen.LoginUser.route) { inclusive = true }
                            }
                        },
                    )
                }
                /** Library, Downloads **/
                composable(
                    route = PluviaScreen.Home.route + "?offline={offline}",
                    deepLinks = listOf(navDeepLink { uriPattern = "pluvia://home" }),
                    arguments = listOf(
                        navArgument("offline") {
                            type = NavType.BoolType
                            defaultValue = false // default when the query param isn’t present
                        },
                    ),
                ) { backStackEntry ->
                    val routeIsOffline = backStackEntry.arguments?.getBoolean("offline") ?: false
                    // The route selects the initial mode only. Keeping the live value in the
                    // ViewModel lets Steam change from offline to online without recreating Home.
                    LaunchedEffect(routeIsOffline) {
                        viewModel.setOffline(routeIsOffline)
                    }
                    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()

                    // Show update/crash/support dialogs when Home is first displayed
                    // Skip when offline with Steam credentials (avoid flash when Steam reconnects)
                    LaunchedEffect(Unit) {
                        val shouldShowDialogs = !isOffline || !SteamUtils.hasStoredCredentials()

                        if (shouldShowDialogs && !state.annoyingDialogShown && PluviaApp.xEnvironment == null && !SteamService.keepAlive && !MainActivity.wasLaunchedViaExternalIntent) {
                            val currentUpdateInfo = updateInfo
                            if (currentUpdateInfo != null) {
                                viewModel.setAnnoyingDialogShown(true)
                                msgDialogState = MessageDialogState(
                                    visible = true,
                                    type = DialogType.APP_UPDATE,
                                    title = context.getString(R.string.main_update_available_title),
                                    message = context.getString(
                                        R.string.main_update_available_message,
                                        currentUpdateInfo.versionName,
                                        currentUpdateInfo.releaseNotes?.let { "\n\n$it" } ?: "",
                                    ),
                                    confirmBtnText = context.getString(R.string.main_update_button),
                                    dismissBtnText = context.getString(R.string.main_later_button),
                                )
                            } else if (state.hasCrashedLastStart) {
                                viewModel.setAnnoyingDialogShown(true)
                                msgDialogState = MessageDialogState(
                                    visible = true,
                                    type = DialogType.CRASH,
                                    title = context.getString(R.string.main_recent_crash_title),
                                    message = context.getString(R.string.main_recent_crash_message),
                                    confirmBtnText = context.getString(R.string.ok),
                                    actionBtnText = context.getString(R.string.crash_report_send),
                                )
                            }
                        }
                    }

                    HomeScreen(
                        onClickPlay = play@{ appId, asContainer ->
                            if (buranSessionAppId != null || viewModel.state.value.loadingDialogVisible) return@play
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(asContainer)
                            viewModel.setTestGraphics(false)
                            viewModel.setDiagnostics(false)
                            viewModel.setOffline(isOffline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = isOffline,
                                bootToContainer = asContainer,
                                explicitSteamOffline = explicitSteamOffline,
                                launchWithBuran = ::launchBuranGame,
                            )
                        },
                        onTestGraphics = { appId ->
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(true)
                            viewModel.setTestGraphics(true)
                            viewModel.setDiagnostics(false)
                            viewModel.setOffline(isOffline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = isOffline,
                                bootToContainer = true,
                            )
                        },
                        onPlayWithDiagnostics = { appId ->
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(false)
                            viewModel.setTestGraphics(false)
                            viewModel.setDiagnostics(true)
                            viewModel.setOffline(isOffline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = isOffline,
                                bootToContainer = false,
                            )
                        },
                        onClickExit = {
                            if (!PrefManager.warnBeforeExit) {
                                PluviaApp.events.emit(AndroidEvent.EndProcess)
                            } else if (exitSnackbarVisible) {
                                PluviaApp.events.emit(AndroidEvent.EndProcess)
                            } else {
                                exitSnackbarVisible = true
                                SnackbarManager.show(context.getString(R.string.back_press_exit_warning))
                            }
                        },
                        onChat = {
                            navController.navigate(PluviaScreen.Chat.route(it))
                        },
                        onNavigateRoute = {
                            if (it == PluviaScreen.Home.route + "?offline=true") explicitSteamOffline = true
                            navController.navigate(it)
                        },
                        onLogout = {
                            SteamService.logOut()
                        },
                        onGoOnline = {
                            explicitSteamOffline = false
                            navController.navigate(
                                if (!SteamService.isLoggedIn) PluviaScreen.LoginUser.route
                                else PluviaScreen.Home.route
                            )
                        },
                        downloadsRequested = requestDownloads,
                        onDownloadsRequestedHandled = { requestDownloads = false },
                        isOffline = isOffline,
                        isSteamConnected = state.isSteamConnected,
                        buranSessionAppId = buranSessionAppId,
                    )
                }

                /** Full Screen Chat **/
                // Chat feature temporarily disabled - screen component removed
                /* composable(
                    route = "chat/{id}",
                    arguments = listOf(
                        navArgument(PluviaScreen.Chat.ARG_ID) {
                            type = NavType.LongType
                        },
                    ),
                ) {
                    val id = it.arguments?.getLong(PluviaScreen.Chat.ARG_ID) ?: throw RuntimeException("Unable to get ID to chat")
                    ChatScreen(
                        friendId = id,
                        onBack = {
                            CoroutineScope(Dispatchers.Main).launch {
                                navController.popBackStack()
                            }
                        },
                    )
                } */

                /** Game Screen **/
                composable(route = PluviaScreen.XServer.route) {
                    // Navigation can compose before the app ID StateFlow update reaches this frame.
                    val appId = state.launchedAppId
                    if (appId.isBlank()) return@composable

                    val xServerIsOffline by viewModel.isOffline.collectAsStateWithLifecycle()
                    XServerScreen(
                        appId = appId,
                        bootToContainer = state.bootToContainer,
                        testGraphics = state.testGraphics,
                        isOffline = xServerIsOffline,
                        registerBackAction = { cb ->
                            Timber.d("registerBackAction called: $cb")
                            gameBackAction = cb
                        },
                        navigateBack = {
                            CoroutineScope(Dispatchers.Main).launch {
                                val currentRoute = navController.currentBackStackEntry
                                    ?.destination
                                    ?.route

                                if (currentRoute == PluviaScreen.XServer.route) {
                                    if (MainActivity.wasLaunchedViaExternalIntent) {
                                        Timber.d("[IntentLaunch]: Finishing activity to return to external launcher")
                                        MainActivity.wasLaunchedViaExternalIntent = false
                                        (context as? android.app.Activity)?.finish()
                                    } else {
                                        navController.popBackStack()
                                    }
                                }
                            }
                        },
                        onWindowMapped = { context, window ->
                            viewModel.onWindowMapped(context, window, appId)
                        },
                        onExit = { onComplete ->
                            viewModel.exitSteamApp(context, appId, onComplete)
                        },
                        onGameLaunchError = { error ->
                            viewModel.onGameLaunchError(error)
                        },
                    )
                }

                /** Settings **/
                composable(route = PluviaScreen.Settings.route) {
                    SettingsScreen(
                        appTheme = state.appTheme,
                        paletteStyle = state.paletteStyle,
                        onAppTheme = viewModel::setTheme,
                        onPaletteStyle = viewModel::setPalette,
                        customThemeEnabled = state.customThemeEnabled,
                        customThemeJson = state.customThemeJson,
                        onCustomTheme = viewModel::setCustomTheme,
                        onCustomThemeEnabled = viewModel::setCustomThemeEnabled,
                        onClearCustomTheme = viewModel::clearCustomTheme,
                        onBack = { navController.navigateUp() },
                    )
                }
            }

            if (snackbarController.rootOwnsHost) {
                SnackbarHost(
                    hostState = snackbarController.hostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                        .padding(bottom = 16.dp),
                ) { data ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        GcdsToast(message = data.visuals.message)
                    }
                }
            }

            AchievementOverlay()
            GameInviteOverlay()
            DsHomePresentationHost(appearance)

            // Global system menu (L3 overlay) — visible from every screen. The
            // second display owns its own full-screen hub, so skip here when DS.
            if (layerController.isSystemOpen && !hasExternalDisplay) {
                SystemMenu(
                    isOpen = true,
                    onDismiss = { layerController.closeSystem() },
                    onNavigateRoute = {
                        if (it == PluviaScreen.Home.route + "?offline=true") explicitSteamOffline = true
                        navController.navigate(it)
                    },
                    onDownloadsClick = {
                        layerController.closeSystem()
                        navController.navigate(PluviaScreen.Home.route + "?offline=false") {
                            launchSingleTop = true
                        }
                        requestDownloads = true
                    },
                    onLogout = { SteamService.logOut() },
                    onGoOnline = {
                        explicitSteamOffline = false
                        navController.navigate(
                            if (!SteamService.isLoggedIn) PluviaScreen.LoginUser.route
                            else PluviaScreen.Home.route,
                        )
                    },
                    isOffline = systemIsOffline,
                    gogLoggedIn = gogLoggedIn,
                    epicLoggedIn = epicLoggedIn,
                    amazonLoggedIn = amazonLoggedIn,
                    onGogLoginClick = {
                        gogOAuthLauncher.launch(Intent(context, GOGOAuthActivity::class.java))
                    },
                    onGogLogoutClick = {
                        PlatformAuthUiHelpers.logoutGog(
                            context = context,
                            scope = lifecycleScope,
                            callbacks = PlatformLogoutCallbacks(),
                        )
                    },
                    onEpicLoginClick = {
                        epicOAuthLauncher.launch(Intent(context, EpicOAuthActivity::class.java))
                    },
                    onEpicLogoutClick = {
                        PlatformAuthUiHelpers.logoutEpic(
                            context = context,
                            scope = lifecycleScope,
                            callbacks = PlatformLogoutCallbacks(),
                        )
                    },
                    onAmazonLoginClick = {
                        amazonOAuthLauncher.launch(Intent(context, AmazonOAuthActivity::class.java))
                    },
                    onAmazonLogoutClick = {
                        PlatformAuthUiHelpers.logoutAmazon(
                            context = context,
                            scope = lifecycleScope,
                            callbacks = PlatformLogoutCallbacks(),
                        )
                    },
                    onNetworkToggle = {
                        explicitSteamOffline = !systemIsOffline
                        viewModel.setOffline(!systemIsOffline)
                        navController.navigate(
                            PluviaScreen.Home.route + "?offline=${!systemIsOffline}",
                        )
                    },
                    notificationsEnabled = notificationPermissionGranted,
                    onNotificationsToggle = {
                        if (!notificationPermissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            SnackbarManager.show(context.getString(R.string.system_menu_notifications_permission_denied))
                        }
                    },
                    audioEnabled = PrefManager.systemAudioEnabled,
                    onAudioToggle = {
                        PrefManager.systemAudioEnabled = !PrefManager.systemAudioEnabled
                    },
                    onExitGame = {
                        layerController.closeSystem()
                        PluviaApp.events.emit(AndroidEvent.ExitGame)
                    },
                    onRestartApp = {
                        AppUtils.restartApplication(context)
                    },
                    onExitApp = {
                        PluviaApp.events.emit(AndroidEvent.EndProcess)
                    },
                )
            }
        }
        }
    }
}

private fun buranStatusReceiver(
    appId: String,
    gameName: String,
    onReady: (BuranCompanionControls?) -> Unit,
    onMangoHudStatus: (String, Boolean, Boolean) -> Unit,
    onHudTelemetry: (String, Float, Int?) -> Unit,
    onHudVisibility: (String, Boolean) -> Unit,
    onFramegenStatus: (String, Int, Int, Boolean) -> Unit,
    onKeyboardRequested: (String) -> Unit,
): ResultReceiver {
    val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            if (resultCode == 1) {
                val controls = resultData?.let { data ->
                    BundleCompat.getParcelable(data, "companionControls", ResultReceiver::class.java)?.let { receiver ->
                        BuranCompanionControls(
                            receiver,
                            data.getStringArrayList("capabilities").orEmpty().toSet(),
                            data.getBoolean("mouseDisabled", false),
                            data.getBoolean("touchscreen", true),
                            data.getBoolean("outputFps", false),
                            data.getInt("fpsLimit"),
                            data.getString("sessionId"),
                            data.getBoolean("mangoHud", false),
                            data.getFloat("touchSensitivity", 1f),
                            data.framegenStatusMultiplier("framegenRequested"),
                            data.framegenStatusMultiplier("framegenActive"),
                            !data.getString("framegenError").isNullOrBlank(),
                            scalingMode = data.getString("scalingMode", "fit"),
                            appId = appId,
                            gameName = gameName,
                        )
                    }
                }
                onReady(controls)
            } else if (resultCode == 2 && resultData != null) {
                val sessionId = resultData.getString("sessionId") ?: return
                onMangoHudStatus(
                    sessionId,
                    resultData.getBoolean("mangoHudAvailable", true),
                    resultData.getBoolean("mangoHud", false),
                )
            } else if (resultCode == 3 && resultData?.containsKey("outputFpsSource") == true) {
                val sessionId = resultData.getString("sessionId") ?: return
                onHudTelemetry(sessionId, resultData.getFloat("outputFps", Float.NaN),
                    resultData.getInt("generatedFps", -1).takeIf { it >= 0 })
            } else if (resultCode == 4 && resultData?.containsKey("performanceHud") == true) {
                val sessionId = resultData.getString("sessionId") ?: return
                onHudVisibility(sessionId, resultData.getBoolean("performanceHud"))
            } else if (resultCode == 6 && resultData != null) {
                val sessionId = resultData.getString("sessionId") ?: return
                onFramegenStatus(
                    sessionId,
                    resultData.framegenStatusMultiplier("framegenRequested"),
                    resultData.framegenStatusMultiplier("framegenActive"),
                    !resultData.getString("framegenError").isNullOrBlank(),
                )
            } else if (resultCode == 17) {
                resultData?.getString("sessionId")?.let(onKeyboardRequested)
            }
        }
    }
    val parcel = Parcel.obtain()
    try {
        receiver.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        return ResultReceiver.CREATOR.createFromParcel(parcel)
    } finally {
        parcel.recycle()
    }
}

private fun Bundle.framegenStatusMultiplier(key: String): Int =
    getInt("${key}Multiplier").takeIf { it in setOf(1, 2, 4, 6) } ?: if (getBoolean(key)) 2 else 1

private fun preLaunchApp(
    context: Context,
    appId: String,
    ignorePendingOperations: Boolean = false,
    preferredSave: SaveLocation = SaveLocation.None,
    useTemporaryOverride: Boolean = false,
    skipCloudSync: Boolean = false,
    setLoadingDialogVisible: (Boolean) -> Unit,
    setLoadingProgress: (Float) -> Unit,
    setLoadingMessage: (String) -> Unit,
    setMessageDialogState: (MessageDialogState) -> Unit,
    onSuccess: KFunction2<Context, String, Unit>,
    retryCount: Int = 0,
    isOffline: Boolean = false,
    bootToContainer: Boolean = false,
    launchWithBuran: ((Intent, BuranSteamCloudSession?, Boolean, Closeable?) -> Unit)? = null,
    explicitSteamOffline: Boolean = false,
    retrySteamLogin: Boolean = false,
) {
    setLoadingDialogVisible(true)
    // TODO: add a way to cancel
    // TODO: add fail conditions

    fun showSetupError(error: Exception) {
        if (error is CancellationException) throw error
        Timber.tag("preLaunchApp").e(error, "Could not prepare %s", appId)
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.SYNC_FAIL,
                title = context.getString(R.string.install_failed_title),
                message = error.localizedMessage ?: context.getString(R.string.install_failed_message),
                dismissBtnText = context.getString(R.string.ok),
            ),
        )
    }

    val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)

    suspend fun promptForActiveSteamSession(usesBuran: Boolean = false): Boolean {
        if (isOffline && !usesBuran) return false
        val otherApp = try {
            val currentPlaying = SteamService.getSelfCurrentlyPlayingAppId()
            if (currentPlaying == null || currentPlaying == gameId) return false
            // Synthetic IDs from remote non-Steam shortcuts cannot be stopped by Steam.
            SteamService.getAppInfoOf(currentPlaying) ?: return false
        } catch (_: Exception) {
            return false
        }
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.ACCOUNT_SESSION_ACTIVE,
                retryWithBuran = usesBuran,
                title = context.getString(R.string.main_app_running_title),
                message = context.getString(R.string.main_app_running_message, otherApp.name),
                confirmBtnText = context.getString(R.string.main_play_anyway),
                dismissBtnText = context.getString(R.string.cancel),
            ),
        )
        return true
    }

    fun showBuranSteamLoginUnavailable() {
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.BURAN_STEAM_LOGIN_UNAVAILABLE,
                title = context.getString(R.string.no_connection_to_steam),
                message = context.getString(R.string.buran_steam_login_unavailable),
                confirmBtnText = context.getString(R.string.connection_retry),
                actionBtnText = context.getString(R.string.main_launch_anyway),
                dismissBtnText = context.getString(R.string.cancel),
            ),
        )
    }

    fun showBuranCloudSyncError(message: String) {
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.SYNC_FAIL,
                title = context.getString(R.string.sync_error_title),
                message = message,
                confirmBtnText = context.getString(R.string.main_launch_anyway),
                dismissBtnText = context.getString(R.string.ok),
                retryWithBuran = true,
            ),
        )
    }

    fun showBuranRuntimeError(message: String) {
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.BURAN_STEAM_CLIENT_UNAVAILABLE,
                title = context.getString(R.string.buran_launch_failed),
                message = message,
                dismissBtnText = context.getString(R.string.ok),
            ),
        )
    }

    suspend fun syncSteamAndLaunch(
        syncScope: CoroutineScope,
        prefixToPath: (String) -> String,
        expectedAccountId: Long? = null,
        launchGame: suspend (PostSyncInfo) -> Unit,
    ) {
        val usesBuran = expectedAccountId != null
        fun showSyncDialog(dialog: MessageDialogState) {
            setMessageDialogState(dialog.copy(retryWithBuran = usesBuran))
        }

        setLoadingMessage("Syncing cloud saves")
        setLoadingProgress(-1f)
        val postSyncInfo = SteamService.beginLaunchApp(
            appId = gameId,
            prefixToPath = prefixToPath,
            ignorePendingOperations = ignorePendingOperations,
            preferredSave = preferredSave,
            parentScope = syncScope,
            isOffline = isOffline && !usesBuran,
            expectedAccountId = expectedAccountId,
            onProgress = { message, progress ->
                setLoadingMessage(message)
                setLoadingProgress(if (progress < 0) -1f else progress)
            },
        ).await()

        val syncResult = postSyncInfo.syncResult
        if (!usesBuran || (syncResult != SyncResult.UpToDate && syncResult != SyncResult.Success)) {
            setLoadingDialogVisible(false)
        }

        when (syncResult) {
            SyncResult.Conflict -> {
                val localDate = Date(postSyncInfo.localTimestamp).toString()
                val remoteDate = Date(postSyncInfo.remoteTimestamp).toString()
                val (conflictTitle, conflictMessage) = postSyncInfo.conflictUfsVersion
                    ?.let { v ->
                        val titleId = context.resources.getIdentifier(
                            "main_save_conflict_upgrade_v${v}_title", "string", context.packageName,
                        )
                        val msgId = context.resources.getIdentifier(
                            "main_save_conflict_upgrade_v${v}_message", "string", context.packageName,
                        )
                        if (titleId != 0 && msgId != 0) {
                            context.getString(titleId) to context.getString(msgId, localDate, remoteDate)
                        } else {
                            null
                        }
                    }
                    ?: run {
                        context.getString(R.string.main_save_conflict_title) to
                            context.getString(R.string.main_save_conflict_message, localDate, remoteDate)
                    }
                showSyncDialog(
                    MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_CONFLICT,
                        title = conflictTitle,
                        message = conflictMessage,
                        dismissBtnText = context.getString(R.string.main_keep_local),
                        confirmBtnText = context.getString(R.string.main_keep_remote),
                    ),
                )
            }

            SyncResult.InProgress -> {
                if (useTemporaryOverride && retryCount < 5) {
                    // For intent launches, retry after a short delay (max 5 retries = ~10 seconds)
                    Timber.i("Sync in progress for intent launch, retrying in 2 seconds... (attempt ${retryCount + 1}/5)")
                    delay(2000)
                    preLaunchApp(
                        context = context,
                        appId = appId,
                        ignorePendingOperations = ignorePendingOperations,
                        preferredSave = preferredSave,
                        useTemporaryOverride = useTemporaryOverride,
                        skipCloudSync = skipCloudSync,
                        setLoadingDialogVisible = setLoadingDialogVisible,
                        setLoadingProgress = setLoadingProgress,
                        setLoadingMessage = setLoadingMessage,
                        setMessageDialogState = setMessageDialogState,
                        onSuccess = onSuccess,
                        retryCount = retryCount + 1,
                        isOffline = isOffline,
                        bootToContainer = bootToContainer,
                        explicitSteamOffline = explicitSteamOffline,
                        launchWithBuran = launchWithBuran,
                    )
                } else {
                    showSyncDialog(
                        MessageDialogState(
                            visible = true,
                            type = DialogType.SYNC_IN_PROGRESS,
                            title = context.getString(R.string.sync_error_title),
                            message = context.getString(R.string.main_sync_in_progress_launch_anyway_message),
                            confirmBtnText = context.getString(R.string.main_launch_anyway),
                            dismissBtnText = context.getString(R.string.main_wait),
                        ),
                    )
                }
            }

            SyncResult.UnknownFail,
            SyncResult.DownloadFail,
            SyncResult.UpdateFail,
            -> {
                showSyncDialog(
                    MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_FAIL,
                        title = context.getString(R.string.sync_error_title),
                        message = context.getString(R.string.main_sync_failed, postSyncInfo.syncResult.toString()),
                        confirmBtnText = context.getString(R.string.main_launch_anyway),
                        dismissBtnText = context.getString(R.string.ok),
                    ),
                )
            }

            SyncResult.PendingOperations -> {
                Timber.i(
                    "Pending remote operations:${
                        postSyncInfo.pendingRemoteOperations.joinToString("\n") { pro ->
                            "\n\tmachineName: ${pro.machineName}" +
                                "\n\ttimestamp: ${Date(pro.timeLastUpdated * 1000L)}" +
                                "\n\toperation: ${pro.operation}"
                        }
                    }",
                )
                if (postSyncInfo.pendingRemoteOperations.size == 1) {
                    val pro = postSyncInfo.pendingRemoteOperations.first()
                    val gameName = SteamService.getAppInfoOf(ContainerUtils.extractGameIdFromContainerId(appId))?.name ?: ""
                    val dateStr = Date(pro.timeLastUpdated * 1000L).toString()
                    when (pro.operation) {
                        ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationUploadInProgress -> {
                            // maybe this should instead wait for the upload to finish and then
                            // launch the app
                            showSyncDialog(
                                MessageDialogState(
                                    visible = true,
                                    type = DialogType.PENDING_UPLOAD_IN_PROGRESS,
                                    title = context.getString(R.string.main_upload_in_progress_title),
                                    message = context.getString(
                                        R.string.main_upload_in_progress_message,
                                        gameName,
                                        pro.machineName,
                                        dateStr,
                                    ),
                                    dismissBtnText = context.getString(R.string.ok),
                                ),
                            )
                        }

                        ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationUploadPending -> {
                            showSyncDialog(
                                MessageDialogState(
                                    visible = true,
                                    type = DialogType.PENDING_UPLOAD,
                                    title = context.getString(R.string.main_pending_upload_title),
                                    message = context.getString(
                                        R.string.main_pending_upload_message,
                                        gameName,
                                        pro.machineName,
                                        dateStr,
                                    ),
                                    confirmBtnText = context.getString(R.string.main_play_anyway),
                                    dismissBtnText = context.getString(R.string.cancel),
                                ),
                            )
                        }

                        ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationAppSessionActive -> {
                            showSyncDialog(
                                MessageDialogState(
                                    visible = true,
                                    type = DialogType.APP_SESSION_ACTIVE,
                                    title = context.getString(R.string.main_app_running_title),
                                    message = context.getString(
                                        R.string.main_app_running_other_device,
                                        pro.machineName,
                                        gameName,
                                        dateStr,
                                    ),
                                    confirmBtnText = context.getString(R.string.main_play_anyway),
                                    dismissBtnText = context.getString(R.string.cancel),
                                ),
                            )
                        }

                        ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationAppSessionSuspended -> {
                            // I don't know what this means, yet
                            showSyncDialog(
                                MessageDialogState(
                                    visible = true,
                                    type = DialogType.APP_SESSION_SUSPENDED,
                                    title = context.getString(R.string.sync_error_title),
                                    message = context.getString(R.string.main_app_session_suspended),
                                    dismissBtnText = context.getString(R.string.ok),
                                ),
                            )
                        }

                        ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationNone -> {
                            // why are we here
                            showSyncDialog(
                                MessageDialogState(
                                    visible = true,
                                    type = DialogType.PENDING_OPERATION_NONE,
                                    title = context.getString(R.string.sync_error_title),
                                    message = context.getString(R.string.main_pending_operation_none),
                                    dismissBtnText = context.getString(R.string.ok),
                                ),
                            )
                        }
                    }
                } else {
                    val uploadInProgress = postSyncInfo.pendingRemoteOperations.firstOrNull {
                        it.operation == ECloudPendingRemoteOperation.k_ECloudPendingRemoteOperationUploadInProgress
                    }
                    if (uploadInProgress != null) {
                        val gameName = SteamService.getAppInfoOf(ContainerUtils.extractGameIdFromContainerId(appId))?.name ?: ""
                        showSyncDialog(
                            MessageDialogState(
                                visible = true,
                                type = DialogType.PENDING_UPLOAD_IN_PROGRESS,
                                title = context.getString(R.string.main_upload_in_progress_title),
                                message = context.getString(
                                    R.string.main_upload_in_progress_message,
                                    gameName,
                                    uploadInProgress.machineName,
                                    Date(uploadInProgress.timeLastUpdated * 1000L).toString(),
                                ),
                                dismissBtnText = context.getString(R.string.ok),
                            ),
                        )
                    } else {
                        showSyncDialog(
                            MessageDialogState(
                                visible = true,
                                type = DialogType.MULTIPLE_PENDING_OPERATIONS,
                                title = context.getString(R.string.sync_error_title),
                                message = context.getString(R.string.main_multiple_pending_operations_message),
                                confirmBtnText = context.getString(R.string.main_play_anyway),
                                dismissBtnText = context.getString(R.string.cancel),
                            ),
                        )
                    }
                }
            }

            SyncResult.UpToDate,
            SyncResult.Success,
            -> if (usesBuran && (!SteamService.isConnected || !SteamService.isLoggedIn)) {
                showBuranSteamLoginUnavailable()
            } else {
                launchGame(postSyncInfo)
            }
        }
    }

    CoroutineScope(Dispatchers.IO).launch {
        if (LaunchReadiness.pending) {
            setLoadingDialogVisible(false)
            (context as? Activity)?.let { LaunchReadiness.resolve(it) }
            return@launch
        }

        // Avoid scanning or writing saves while the previous session is still syncing.
        app.gamenative.service.ExitCloudSyncQueue.process.await(appId)

        if (gameSource == GameSource.CUSTOM_GAME) {
            val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)
            if (folder != null && CustomGameScanner.isReceivedGameFolder(folder)) {
                try {
                    app.gamenative.service.LanGameReceiver.recoverUpdates(File(CustomGameScanner.receivedGameRootPath))
                } catch (error: Exception) {
                    showSetupError(error)
                    return@launch
                }
            }
        }

        if (gameSource == GameSource.AMAZON) {
            try {
                AmazonService.prepareLaunch(context, gameId)
            } catch (error: Exception) {
                showSetupError(error)
                return@launch
            }
        }

        // create container if it does not already exist
        // TODO: combine somehow with container creation in HomeLibraryAppScreen
        val containerManager = ContainerManager(context)

        // If a container already exists and is set to the Android platform, short-circuit before
        // any Wine-specific setup below. getOrCreateContainer() can extract a Wine container
        // pattern when creating a brand-new container, which a native Android launch neither
        // needs nor should be able to fail because of.
        val existing = if (containerManager.hasContainer(appId)) containerManager.getContainerById(appId) else null
        if (existing?.platform.equals(Container.PLATFORM_ANDROID, ignoreCase = true)) {
            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        val supportsBuran = gameSource == GameSource.CUSTOM_GAME || gameSource == GameSource.STEAM
        if (!bootToContainer && !useTemporaryOverride && supportsBuran &&
            BuranGameLaunch.selection(context, appId) == BuranGameLaunch.Runtime.BNL
        ) {
            setLoadingDialogVisible(false)
            context.startActivity(
                android.content.Intent(context, BnlLaunchActivity::class.java)
                    .putExtra("appId", appId),
            )
            return@launch
        }
        if (!bootToContainer && !useTemporaryOverride && supportsBuran &&
            launchWithBuran != null && BuranGameLaunch.isSelected(context, appId)
        ) {
            try {
                val steamOnlineAllowed = gameSource == GameSource.STEAM && !explicitSteamOffline &&
                    !(existing?.isSteamOfflineMode ?: PrefManager.steamOfflineMode)
                val intent = checkNotNull(BuranGameLaunch.playIntent(context, appId, existing, steamOnlineAllowed)) {
                    context.getString(R.string.local_runtime_buran_incompatible)
                }
                val controlsManager = PluviaApp.inputControlsManager
                    ?: com.winlator.inputcontrols.InputControlsManager(context)
                val controllerProfile = buranControllerProfile(controlsManager, existing)
                val touchSensitivity = controllerProfile?.cursorSpeed?.takeIf { it.isFinite() && it > 0f } ?: 1f
                intent.putExtra("touchSensitivity", touchSensitivity)
                intent.putExtra(BURAN_CONTROLLER_INPUT, buranControllerInput(existing))
                buranControllerBindings(controllerProfile)?.let { intent.putExtra(BURAN_PHYSICAL_CONTROLLER, it) }
                val requiresSteamClient = gameSource == GameSource.STEAM &&
                    (intent.getBooleanExtra("usesSteamClient", false) ||
                        (steamOnlineAllowed && intent.getBooleanExtra("hasSteamApi", false)))
                val shouldSyncCloud = steamOnlineAllowed && !skipCloudSync &&
                    !ContainerUtils.isLocalSavesOnly(context, appId)
                if (steamOnlineAllowed && (shouldSyncCloud || requiresSteamClient) &&
                    (!SteamService.isLoggedIn || !SteamService.isConnected)
                ) {
                    val hasInternet = NetworkMonitor.hasInternet.value
                    if (hasInternet) {
                        setLoadingMessage(context.getString(R.string.connecting_to_steam))
                        setLoadingProgress(-1f)
                        SteamUtils.awaitSteamLogin()
                    }
                    if (!requiresSteamClient && (hasInternet || retrySteamLogin) &&
                        (!SteamService.isLoggedIn || !SteamService.isConnected)
                    ) {
                        showBuranSteamLoginUnavailable()
                        return@launch
                    }
                }
                val steamOnline = steamOnlineAllowed && SteamService.isLoggedIn && SteamService.isConnected
                if (requiresSteamClient && !steamOnline) {
                    showBuranRuntimeError(context.getString(if (steamOnlineAllowed) R.string.buran_steam_client_sign_in_required else R.string.buran_client_offline))
                    return@launch
                }
                if (steamOnline && promptForActiveSteamSession(usesBuran = true)) return@launch
                if (existing != null) {
                    // Buran bypasses the Winlator launch setup but reads the same installed packages.
                    ContainerComponentPreparation.ensureInstalled(
                        context, existing.containerJson, setLoadingMessage, setLoadingProgress,
                    )
                    LaunchDependencies().ensureLaunchDependencies(
                        context, existing, gameSource, gameId, setLoadingMessage, setLoadingProgress,
                        prepareSteamAssets = false,
                    )
                }
                BuranCpuPackages.attach(context, existing, intent)
                BuranGraphicsPackages.attach(context, existing, intent)
                val steamAccountId = if (gameSource == GameSource.STEAM) SteamUtils.getSteam3AccountId() else null
                val resolver = steamAccountId?.takeIf { it > 0 }?.let {
                    BuranCloudPaths.prefixToPath(context, appId, it, intent)
                }
                if (steamOnline && shouldSyncCloud && steamAccountId != null &&
                    !BuranCloudPaths.pendingExitMatches(context, appId, steamAccountId, resolver)
                ) {
                    showBuranCloudSyncError(context.getString(R.string.buran_steam_save_location_changed))
                    return@launch
                }
                val cloudSession = if (resolver != null && steamAccountId != null && steamOnline && shouldSyncCloud
                ) BuranSteamCloudSession(steamAccountId, resolver) else null
                if (!requiresSteamClient && BuranInstalledProton.configuredVersion(existing) != null) {
                    try {
                        BuranInstalledProton.attach(context, appId, existing, intent)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        showBuranRuntimeError(error.localizedMessage ?: context.getString(R.string.buran_proton_prefix_unavailable))
                        return@launch
                    }
                }

                suspend fun launchBuran() {
                    var host: Closeable? = null
                    var handedOff = false
                    try {
                        if (requiresSteamClient) {
                            setLoadingMessage(context.getString(R.string.connecting_to_steam))
                            setLoadingProgress(-1f)
                            host = BuranSteamClientHost.start(
                                context, intent, existing,
                                LaunchDependencyCallbacks(setLoadingMessage, setLoadingProgress),
                            )
                        } else {
                            host = BuranInstalledProton.attachCasefoldProjection(context, intent)
                        }
                        BuranSysVShm.start(context, intent)?.let { sharedMemory ->
                            val steamClient = host
                            host = Closeable {
                                try {
                                    steamClient?.close()
                                } finally {
                                    sharedMemory.close()
                                }
                            }
                        }
                        BuranPulseAudio.start(context, intent, existing)?.let { audio ->
                            val guestHost = host
                            host = Closeable {
                                try {
                                    guestHost?.close()
                                } finally {
                                    audio.close()
                                }
                            }
                        }
                        withContext(Dispatchers.Main) {
                            launchWithBuran(intent, cloudSession, steamOnline, host)
                            handedOff = true
                            setLoadingDialogVisible(false)
                        }
                    } catch (error: Exception) {
                        if (error is CancellationException || !requiresSteamClient) throw error
                        if (error is BuranSteamAuth.Cancelled) {
                            withContext(Dispatchers.Main) { setLoadingDialogVisible(false) }
                            return
                        }
                        Timber.w("Buran Steam client could not start: %s at %s", error.javaClass.simpleName, error.stackTrace.firstOrNull { it.className.startsWith("app.gamenative") })
                        showBuranRuntimeError(error.localizedMessage ?: context.getString(R.string.buran_steam_client_unavailable))
                    } finally {
                        if (!handedOff) host?.close()
                    }
                }

                if (cloudSession != null) {
                    try {
                        coroutineScope {
                            syncSteamAndLaunch(this, cloudSession.prefixToPath, expectedAccountId = cloudSession.accountId) { sync ->
                                if ((!sync.uploadsRequired || sync.uploadsCompleted) &&
                                    SteamService.userSteamId?.accountID == cloudSession.accountId
                                ) {
                                    BuranCloudPaths.clearPendingExit(context, appId, cloudSession.accountId, cloudSession.prefixToPath)
                                }
                                launchBuran()
                            }
                        }
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        Timber.tag("preLaunchApp").e(error, "Could not prepare Steam Cloud for %s", appId)
                        showBuranCloudSyncError(context.getString(R.string.main_sync_failed, error.localizedMessage.orEmpty()))
                    }
                } else {
                    launchBuran()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Timber.w(error, "Could not prepare Buran runtime for %s", appId)
                showBuranRuntimeError(error.localizedMessage ?: context.getString(R.string.install_failed_message))
            }
            return@launch
        }

        val container = try {
            if (useTemporaryOverride) {
                ContainerUtils.getOrCreateContainerWithOverride(context, appId)
            } else {
                ContainerUtils.getOrCreateContainer(context, appId)
            }
        } catch (e: Exception) {
            showSetupError(e)
            return@launch
        }

        // Native Android (Steam Frame / Lepton) build: no Wine/Proton container, no manifest
        // components to resolve — skip straight to launch.
        if (container.platform.equals(Container.PLATFORM_ANDROID, ignoreCase = true)) {
            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        if (!bootToContainer && container.getExtra("gameRuntime") == "html5") {
            val root = app.gamenative.html5.host.Html5GameActivity.installedRoot(appId)
            withContext(Dispatchers.Main) {
                setLoadingDialogVisible(false)
                if (root != null) app.gamenative.html5.host.Html5GameActivity.launch(context, appId, root)
                else showSetupError(IllegalStateException(context.getString(R.string.html5_entry_missing)))
            }
            return@launch
        }

        if (!bootToContainer && AppImageRuntime.selected(appId, container)) {
            try {
                setLoadingMessage(context.getString(R.string.main_installing_glibc))
                AppImageRuntime.prepare(context, container, setLoadingProgress)
                container.clearSessionMetadata()
                setLoadingDialogVisible(false)
                onSuccess(context, appId)
            } catch (error: Exception) {
                showSetupError(error)
            }
            return@launch
        }

        // Clear session metadata on every launch to ensure fresh values
        container.clearSessionMetadata()

        val isLocalSavesOnly = ContainerUtils.isLocalSavesOnly(context, appId)

        // Migrate legacy on-disk imagefs layout (e.g. legacy Proton → shared paths) before manifest
        // installs or launch deps — resolveMissingManifestInstallRequests can install Proton too.
        val legacyImageFsRoot = File(context.filesDir, "imagefs")
        val migrationOk = ImageFSLegacyMigrator.migrateLegacyDirsIfNeeded(
            context,
            legacyImageFsRoot,
            container.wineVersion,
        )
        if (!migrationOk) {
            Timber.tag("preLaunchApp").e(
                "Legacy ImageFS migration failed: ${legacyImageFsRoot.absolutePath}",
            )
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.install_failed_title),
                    message = context.getString(R.string.install_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        // When "Open container" is used we boot to desktop/file manager only — skip executable check
        if (!bootToContainer) {
            // Verify we have a launch executable for all platforms before proceeding (fail fast, avoid black screen)
            val effectiveExe = when (gameSource) {
                GameSource.STEAM -> SteamService.getLaunchExecutable(appId, container)
                GameSource.GOG -> GOGService.getLaunchExecutable(appId, container)
                GameSource.EPIC -> EpicService.getLaunchExecutable(appId)
                GameSource.CUSTOM_GAME -> CustomGameScanner.getLaunchExecutable(container)
                GameSource.AMAZON -> AmazonService.getLaunchExecutable(appId)
                GameSource.ITCH -> CustomGameScanner.getLaunchExecutable(container)
                else -> ""
            }
            if (effectiveExe.isBlank()) {
                val folder = when (gameSource) {
                    GameSource.CUSTOM_GAME -> CustomGameScanner.getFolderPathFromAppId(appId)
                    GameSource.ITCH -> app.gamenative.itch.ItchGameCache.get(gameId.toLong())?.installRoot
                    else -> null
                }?.takeIf { it.isNotBlank() }?.let(::File)
                val htmlRoot = folder?.let { app.gamenative.html5.host.Html5GameActivity.entryRoot(it) }
                if (container.getExtra("gameRuntime") != "wine" && folder != null && htmlRoot != null && container.executablePath.isNullOrBlank() &&
                    CustomGameScanner.findAllValidExeFiles(folder).isEmpty()) {
                    withContext(Dispatchers.Main) {
                        setLoadingDialogVisible(false)
                        app.gamenative.html5.host.Html5GameActivity.launch(context, appId, htmlRoot)
                    }
                    return@launch
                }
                Timber.tag("preLaunchApp").w("Cannot launch $appId: no executable found (game source: $gameSource)")
                setLoadingDialogVisible(false)
                setMessageDialogState(
                    MessageDialogState(
                        visible = true,
                        type = DialogType.EXECUTABLE_NOT_FOUND,
                        title = context.getString(R.string.game_executable_not_found_title),
                        message = context.getString(R.string.game_executable_not_found),
                        dismissBtnText = context.getString(R.string.ok),
                        actionBtnText = context.getString(AppOptionMenuType.EditContainer.title),
                    ),
                )
                return@launch
            }
            if (gameSource == GameSource.CUSTOM_GAME) {
                try {
                    configureWowForeverDxvk(effectiveExe, container)
                } catch (e: Exception) {
                    showSetupError(e)
                    return@launch
                }
            }
        }

        // download any manifest components (wine/proton, dxvk, etc.) the container's config
        // references but that aren't installed yet — all sources, including custom games
        try {
            ContainerComponentPreparation.ensureInstalled(context, container.containerJson, setLoadingMessage, setLoadingProgress)
        } catch (e: Exception) {
            showSetupError(e)
            return@launch
        }

        // Check if this is a Custom Game and validate executable selection before installing components
        // Skip the check if booting to container (Open Container menu option)
        val isCustomGame = gameSource == GameSource.CUSTOM_GAME || gameSource == GameSource.ITCH

        // set up Ubuntu file system — download required files and install
        try {
            LaunchDependencies().ensureLaunchDependencies(
                context = context,
                container = container,
                gameSource = gameSource,
                gameId = gameId,
                setLoadingMessage = setLoadingMessage,
                setLoadingProgress = setLoadingProgress,
            )
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "ensureLaunchDependencies failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.launch_dependency_failed_title),
                    message = e.message ?: context.getString(R.string.launch_dependency_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        try {
            if (!SteamService.isImageFsInstallable(context, container.containerVariant)) {
                setLoadingMessage("Downloading first-time files")
                SteamService.downloadImageFs(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    variant = container.containerVariant,
                    context = context,
                ).await()
            }
            if (container.containerVariant.equals(Container.GLIBC) &&
                !SteamService.isFileInstallable(context, "imagefs_patches_gamenative.tzst")
            ) {
                setLoadingMessage("Downloading Wine")
                SteamService.downloadImageFsPatches(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                ).await()
            }

            if (gameSource == GameSource.STEAM && !container.isUseLegacyDRM &&
                !container.isLaunchRealSteam && !container.isLaunchBionicSteam &&
                !SteamService.isFileInstallable(context, STEAM_EMULATOR_ARCHIVE)
            ) {
                setLoadingMessage("Downloading extras")
                SteamService.downloadFile(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                    STEAM_EMULATOR_ARCHIVE,
                ).await()
            }
            if ((container.isLaunchRealSteam || container.isLaunchBionicSteam) && !SteamService.isFileInstallable(context, "steam.tzst")) {
                setLoadingMessage(context.getString(R.string.main_downloading_steam))
                SteamService.downloadSteam(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                ).await()
            }
            if ((container.isLaunchRealSteam || container.isLaunchBionicSteam) && !SteamService.isFileInstallable(context, "steam-token.tzst")) {
                setLoadingMessage("Downloading steam-token")
                SteamService.downloadFile(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                    "steam-token.tzst",
                ).await()
            }
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "File download failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.download_failed_title),
                    message = e.message ?: context.getString(R.string.download_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        val loadingMessage = if (container.containerVariant.equals(Container.GLIBC)) {
            context.getString(R.string.main_installing_glibc)
        } else {
            context.getString(R.string.main_installing_bionic)
        }
        setLoadingMessage(loadingMessage)
        val imageFsInstallSuccess = try {
            ImageFsInstaller.installIfNeededFuture(context, context.assets, container) { progress ->
                setLoadingProgress(progress / 100f)
            }.get()
        } catch (e: Exception) {
            showSetupError(e)
            return@launch
        }

        if (!imageFsInstallSuccess) {
            Timber.tag("preLaunchApp").e("ImageFS installation failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.install_failed_title),
                    message = context.getString(R.string.install_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        setLoadingMessage(context.getString(R.string.main_loading))
        setLoadingProgress(-1f)

        // must activate container before downloading save files
        containerManager.activateContainer(container)

        if (gameSource == GameSource.STEAM && promptForActiveSteamSession()) return@launch

        // For Custom Games, bypass Steam Cloud operations entirely and proceed to launch
        if (isCustomGame) {
            Timber.tag("preLaunchApp").i("Custom Game detected for $appId — skipping Steam Cloud sync and launching container")
            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        // For GOG Games, sync cloud saves before launch (executable already verified above via GOGService.getLaunchExecutable)
        val isGOGGame = gameSource == GameSource.GOG
        if (isGOGGame) {
            if (isLocalSavesOnly || skipCloudSync) {
                Timber.tag("GOG").i("[Cloud Saves] Skipping pre-game cloud sync for $appId")
            } else {
                Timber.tag("GOG").i("[Cloud Saves] GOG Game detected for $appId — syncing cloud saves before launch")

                // Map an explicit user choice (from the conflict dialog) to a forced sync direction.
                val gogPreferredAction = when (preferredSave) {
                    SaveLocation.Local -> "forceupload" // "Keep local" -> force local up, past the conflict guard
                    SaveLocation.Remote -> "download" // "Keep remote" -> pull cloud down
                    SaveLocation.None -> null
                }

                // Initial launch (no choice yet): detect a conflict and prompt before syncing.
                if (gogPreferredAction == null) {
                    val conflict = GOGService.detectCloudSaveConflict(context, appId)
                    if (conflict != null) {
                        Timber.tag("GOG").i("[Cloud Saves] Conflict detected for $appId — prompting user")
                        val localDate = Date(conflict.localTimestamp).toString()
                        val remoteDate = Date(conflict.remoteTimestamp).toString()
                        setLoadingDialogVisible(false)
                        setMessageDialogState(
                            MessageDialogState(
                                visible = true,
                                type = DialogType.SYNC_CONFLICT,
                                title = context.getString(R.string.main_save_conflict_title),
                                message = context.getString(R.string.main_save_conflict_message, localDate, remoteDate),
                                dismissBtnText = context.getString(R.string.main_keep_local),
                                confirmBtnText = context.getString(R.string.main_keep_remote),
                            ),
                        )
                        // Wait for the user; the dialog handlers re-enter preLaunchApp with a SaveLocation.
                        return@launch
                    }
                }

                // No conflict, or the user already chose a side: perform the sync.
                val action = gogPreferredAction ?: "none"
                Timber.tag("GOG").d("[Cloud Saves] Starting pre-game sync for $appId (action: $action)")
                val syncSuccess = GOGService.syncCloudSaves(
                    context = context,
                    appId = appId,
                    preferredAction = action,
                )

                if (!syncSuccess) {
                    Timber.tag("GOG").w("[Cloud Saves] Pre-game sync failed for $appId, proceeding with launch anyway")
                    // Don't block launch on sync failure - log warning and continue
                } else {
                    Timber.tag("GOG").i("[Cloud Saves] Pre-game sync completed successfully for $appId")
                }
            }

            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        // For Amazon Games, skip cloud sync entirely (Amazon doesn't support cloud saves)
        val isAmazonGame = gameSource == GameSource.AMAZON
        if (isAmazonGame) {
            Timber.tag("preLaunchApp").i("Amazon Game detected for $appId — skipping cloud sync and launching container")
            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        // For Epic Games, sync cloud saves before launch (executable already verified above via EpicService.getLaunchExecutable)
        val isEpicGame = gameSource == GameSource.EPIC
        if (isEpicGame) {
            if (isLocalSavesOnly || skipCloudSync) {
                Timber.tag("Epic").i("[Cloud Saves] Skipping pre-game cloud sync for $appId")
            } else {
                // Handle Cloud Saves
                Timber.tag("Epic").i("[Cloud Saves] Epic Game detected for $appId — syncing cloud saves before launch")
                // Sync cloud saves (download latest saves before playing)
                Timber.tag("Epic").d("[Cloud Saves] Starting pre-game download sync for $appId")
                val syncSuccess = app.gamenative.service.epic.EpicCloudSavesManager.syncCloudSaves(
                    context = context,
                    appId = gameId,
                )

                if (!syncSuccess) {
                    Timber.tag("Epic").w("[Cloud Saves] Download sync failed for $appId, proceeding with launch anyway")
                    // Don't block launch on sync failure - log warning and continue
                } else {
                    Timber.tag("Epic").i("[Cloud Saves] Download sync completed successfully for $appId")
                }
            }

            // Delete Ownership Token if exists
            Timber.tag("Epic").i("[Ownership Tokens] Cleaning up launch tokens for Epic games...")
            EpicService.cleanupLaunchTokens(context, container)

            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        if (skipCloudSync || isLocalSavesOnly) {
            if (isLocalSavesOnly) {
                Timber.tag("preLaunchApp").i("Local saves only enabled for $appId — skipping Steam Cloud sync")
            } else {
                Timber.tag("preLaunchApp").w("Skipping Steam Cloud sync for $appId by user request")
            }
            setLoadingDialogVisible(false)
            onSuccess(context, appId)
            return@launch
        }

        // For Steam games, sync save files and check no pending remote operations are running
        val prefixToPath: (String) -> String = { prefix ->
            PathType.from(prefix).toAbsPath(container, gameId, SteamService.userSteamId!!.accountID)
        }

        // Workshop mod sync: check for updates and download if needed
        val appDao = SteamService.instance?.appDao
        val workshopMods = appDao?.getWorkshopMods(gameId) ?: false
        val enabledWorkshopIds = WorkshopManager.parseEnabledIds(
            appDao?.getEnabledWorkshopItemIds(gameId),
        )
        Timber.tag("Workshop").i(
            "Workshop launch check: workshopMods=$workshopMods, enabledIds=${enabledWorkshopIds.size}"
        )
        if (workshopMods && enabledWorkshopIds.isNotEmpty()) {
            try {
                // Skip workshop sync if Steam isn't fully connected yet
                // (can happen if the user taps Play immediately after opening the app).
                if (isOffline || !SteamService.isConnected || !SteamService.isLoggedIn) {
                    Timber.tag("Workshop").w(
                        "Steam not connected/logged in or offline, skipping workshop sync for appId=$gameId"
                    )
                    if (gameId == SlayTheSpireModTheSpireCompatibility.APP_ID) {
                        setLoadingMessage(context.getString(R.string.workshop_processing))
                        setLoadingProgress(-1f)
                        WorkshopManager.configureLocalWorkshopContentForEnabledIds(
                            context = context,
                            appId = gameId,
                            enabledIds = enabledWorkshopIds,
                        )
                    }
                } else {
                // If a background download is still running from the save
                // handler, wait for it to finish so its markers are on disk
                // before we check for updates (avoids false re-download prompt).
                SteamService.getAppDownloadInfo(gameId)?.let { activeDownload ->
                    Timber.tag("Workshop").i(
                        "Active workshop download in progress for appId=$gameId, waiting…"
                    )
                    setLoadingMessage(context.getString(R.string.workshop_checking_mods))
                    setLoadingProgress(-1f)
                    activeDownload.awaitCompletion(timeoutMs = 120_000)
                    Timber.tag("Workshop").i("Active download finished, proceeding with update check")
                }

                setLoadingMessage(context.getString(R.string.workshop_checking_mods))
                setLoadingProgress(-1f)

                val updateCheck = WorkshopManager.checkForWorkshopUpdates(
                    appId = gameId,
                    enabledIds = enabledWorkshopIds,
                    context = context,
                )

                if (updateCheck != null) {
                    val totalBytes = updateCheck.totalUpdateBytes
                    val thresholdBytes = WorkshopManager.getUpdateThresholdBytes()
                    val sizeMB = String.format(Locale.US, "%.0f", totalBytes / 1_048_576.0)
                    Timber.tag("Workshop").i(
                        "${updateCheck.itemsToSync.size} mod update(s), ${sizeMB}MB total"
                    )

                    // Decide whether to download: auto if under threshold, prompt if over
                    val shouldDownload = if (totalBytes > thresholdBytes) {
                        val userChoice = CompletableDeferred<Boolean>()
                        setLoadingDialogVisible(false)
                        setMessageDialogState(
                            MessageDialogState(
                                visible = true,
                                type = DialogType.WORKSHOP_UPDATE_PROMPT,
                                title = context.getString(R.string.workshop_update_title),
                                message = context.getString(R.string.workshop_update_prompt, sizeMB),
                                confirmBtnText = context.getString(R.string.workshop_download_btn),
                                dismissBtnText = context.getString(R.string.workshop_skip_btn),
                            )
                        )
                        workshopUpdateDeferred = userChoice
                        val result = userChoice.await()
                        workshopUpdateDeferred = null
                        setMessageDialogState(MessageDialogState(false))
                        setLoadingDialogVisible(true)
                        result
                    } else {
                        true // Under threshold, download automatically
                    }

                    var downloadedItems = false

                    if (shouldDownload) {
                        val spaceError = WorkshopManager.checkDiskSpace(
                            updateCheck.workshopContentDir, totalBytes * 2,
                        )
                        if (spaceError != null) {
                            Timber.tag("Workshop").e(spaceError)
                            SnackbarManager.show(spaceError)
                        } else {
                            val steamClient = SteamService.instance?.steamClient
                            if (steamClient != null) {
                                setLoadingMessage("Downloading Workshop Mods (0/${updateCheck.itemsToSync.size})")
                                val licenses = SteamService.getLicensesFromDb()
                                var currentCompleted = 0
                                var currentTitle = updateCheck.itemsToSync.firstOrNull()?.title ?: ""

                                val successCount = WorkshopManager.downloadItems(
                                    items = updateCheck.itemsToSync,
                                    steamClient = steamClient,
                                    licenses = licenses,
                                    workshopContentDir = updateCheck.workshopContentDir,
                                    onItemProgress = { completed, total, title ->
                                        currentCompleted = completed
                                        currentTitle = title
                                        setLoadingMessage(
                                            context.getString(R.string.workshop_downloading, completed, total) +
                                                "\n$title"
                                        )
                                    },
                                    onBytesProgress = { downloaded, total ->
                                        if (total > 0) {
                                            setLoadingProgress(downloaded.toFloat() / total.toFloat())
                                            setLoadingMessage(
                                                context.getString(R.string.workshop_downloading, currentCompleted, updateCheck.itemsToSync.size) +
                                                    "\n$currentTitle\n" +
                                                    "${StringUtils.formatBytes(downloaded)} / ${StringUtils.formatBytes(total)}"
                                            )
                                        }
                                    },
                                )

                                val failedCount = updateCheck.itemsToSync.size - successCount
                                if (failedCount > 0) {
                                    Timber.tag("Workshop").w("$failedCount mod update(s) failed")
                                    SnackbarManager.show(context.getString(R.string.workshop_failed_count, failedCount))
                                }
                                downloadedItems = true
                            }
                        }
                    } else {
                        Timber.tag("Workshop").i("User skipped workshop mod updates")
                    }

                    // Post-processing and symlinks (runs for both download and skip paths)
                    setLoadingMessage(context.getString(R.string.workshop_processing))
                    setLoadingProgress(-1f)
                    WorkshopManager.runPostProcessing(
                        if (downloadedItems) updateCheck.itemsToSync else null,
                        updateCheck.allItems, updateCheck.workshopContentDir,
                    ) { status ->
                        setLoadingMessage(status)
                    }
                    WorkshopManager.configureSymlinksForApp(
                        context, gameId, updateCheck.allItems,
                        updateCheck.winePrefix, updateCheck.workshopContentDir,
                    )
                }
                // If updateCheck is null, checkForWorkshopUpdates already handled everything
                Timber.tag("Workshop").i("Workshop mod sync complete for appId=$gameId")
                } // else (isLoggedIn)
            } catch (e: Exception) {
                Timber.tag("Workshop").e(e, "Workshop mod sync failed, continuing without mods")
            }
        } else if (
            gameId == SlayTheSpireModTheSpireCompatibility.APP_ID &&
            File(SteamService.getAppDirPath(gameId)).isDirectory
        ) {
            withContext(Dispatchers.IO) {
                WorkshopManager.cleanupDisabledWorkshopArtifactsForApp(context, gameId)
            }
        }

        syncSteamAndLaunch(this, prefixToPath) { onSuccess(context, appId) }
    }
}
