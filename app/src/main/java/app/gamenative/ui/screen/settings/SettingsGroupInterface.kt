package app.gamenative.ui.screen.settings

import android.content.res.Configuration
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import app.gamenative.ui.component.IconButton
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import app.gamenative.BuildConfig
import app.gamenative.R
import app.gamenative.PrefManager
import app.gamenative.enums.AppTheme
import app.gamenative.ui.component.dialog.GameControllerLayouts
import app.gamenative.ui.component.dialog.ConsoleSettingsPage
import app.gamenative.utils.ContainerStorageManager
import app.gamenative.ui.component.dialog.SingleChoiceDialog
import app.gamenative.ui.theme.settingsTileColorsAlt
import com.alorma.compose.settings.ui.SettingsGroup
import app.gamenative.ui.component.settings.SettingsSwitch
import com.materialkolor.PaletteStyle
import kotlinx.serialization.json.Json
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.gamenative.ui.theme.PluviaTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import app.gamenative.ui.component.settings.SettingsListDropdown
import app.gamenative.ui.component.ACHIEVEMENT_NOTIFICATION_POSITION
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import app.gamenative.utils.IconSwitcher
import app.gamenative.ui.component.settings.SettingsMenuLink
import app.gamenative.ui.component.Slider
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import kotlin.math.roundToInt
import com.winlator.core.AppUtils
import app.gamenative.ui.component.dialog.MessageDialog
import app.gamenative.ui.component.dialog.LoadingDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import app.gamenative.utils.LocaleHelper
import app.gamenative.service.epic.EpicAuthManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import timber.log.Timber
import app.gamenative.PluviaApp
import app.gamenative.events.AndroidEvent
import app.gamenative.ui.screen.auth.EpicOAuthActivity
import app.gamenative.ui.screen.auth.GOGOAuthActivity
import app.gamenative.ui.screen.auth.AmazonOAuthActivity
import app.gamenative.service.amazon.AmazonAuthManager
import app.gamenative.utils.PlatformOAuthHandlers
import app.gamenative.utils.StorageUtils
import app.gamenative.data.GameSource
import app.gamenative.sync.FrontendSyncManager
import app.gamenative.ui.util.PlatformAuthUiHelpers
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.ui.theme.BuiltInThemeSwatches
import app.gamenative.ui.theme.GameplayThemeCodec
import app.gamenative.ui.theme.GameplayThemeDecodeResult
import app.gamenative.ui.theme.GameplayThemeDocument
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Icon button that triggers [FrontendSyncManager.resyncAll] and shows a spinner while syncing. */
@Composable
private fun FrontendSyncResyncButton() {
    val isSyncing by FrontendSyncManager.isSyncing.collectAsState()
    val resyncLabel = stringResource(R.string.frontend_sync_resync_all)
    IconButton(
        onClick = { FrontendSyncManager.resyncAll() },
        modifier = Modifier.semantics { contentDescription = resyncLabel },
    ) {
        if (isSyncing) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = Icons.Default.Sync,
                contentDescription = stringResource(R.string.frontend_sync_resync_all),
            )
        }
    }
}

/** Settings group covering interface preferences: theme, downloads, frontend sync, language, and icons. */
enum class InterfaceSettingsSection {
    APPEARANCE,
    CONTROLS,
    LIBRARY,
    DOWNLOADS,
}

internal fun installDestinationIndex(dirs: List<File>, externalRoot: String?): Int {
    if (externalRoot == null) return 0
    val index = dirs.indexOfFirst { dir ->
        dir.absolutePath == externalRoot || StorageUtils.publicInstallRoot(dir)?.absolutePath == externalRoot
    }
    return if (index < 0) -1 else index + 1
}

private data class BuiltInColorProfile(
    val style: PaletteStyle,
    val label: String,
    val description: String,
    val swatches: List<Color>,
)

@Composable
fun SettingsGroupInterface(
    appTheme: AppTheme,
    paletteStyle: PaletteStyle,
    onAppTheme: (AppTheme) -> Unit,
    onPaletteStyle: (PaletteStyle) -> Unit,
    customThemeEnabled: Boolean = false,
    customThemeJson: String = "",
    onCustomTheme: (String) -> Unit = {},
    onCustomThemeEnabled: (Boolean) -> Unit = {},
    onClearCustomTheme: () -> Unit = {},
    section: InterfaceSettingsSection = InterfaceSettingsSection.APPEARANCE,
) {
    val context = LocalContext.current
    val paletteProfiles = listOfNotNull(
        PaletteStyle.entries.firstOrNull { it.name == "TonalSpot" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_slate),
                stringResource(R.string.theme_profile_slate_description),
                BuiltInThemeSwatches["TonalSpot"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Neutral" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_steel),
                stringResource(R.string.theme_profile_steel_description),
                BuiltInThemeSwatches["Neutral"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Vibrant" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_ocean),
                stringResource(R.string.theme_profile_ocean_description),
                BuiltInThemeSwatches["Vibrant"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Expressive" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_dusk),
                stringResource(R.string.theme_profile_dusk_description),
                BuiltInThemeSwatches["Expressive"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Rainbow" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_forest),
                stringResource(R.string.theme_profile_forest_description),
                BuiltInThemeSwatches["Rainbow"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "FruitSalad" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_copper),
                stringResource(R.string.theme_profile_copper_description),
                BuiltInThemeSwatches["FruitSalad"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Fidelity" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_wine),
                stringResource(R.string.theme_profile_wine_description),
                BuiltInThemeSwatches["Fidelity"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Content" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_arctic),
                stringResource(R.string.theme_profile_arctic_description),
                BuiltInThemeSwatches["Content"] ?: emptyList(),
            )
        },
        PaletteStyle.entries.firstOrNull { it.name == "Monochrome" }?.let {
            BuiltInColorProfile(
                it,
                stringResource(R.string.theme_profile_high_contrast),
                stringResource(R.string.theme_profile_high_contrast_description),
                BuiltInThemeSwatches["Monochrome"] ?: emptyList(),
            )
        },
    )

    var openWebLinks by rememberSaveable { mutableStateOf(PrefManager.openWebLinksExternally) }

    var openAppThemeDialog by rememberSaveable { mutableStateOf(false) }
    var openAppPaletteDialog by rememberSaveable { mutableStateOf(false) }
    var showClearThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showThemeEditor by rememberSaveable { mutableStateOf(false) }
    var themeEditorDocument by remember { mutableStateOf<GameplayThemeDocument?>(null) }

    val customThemeDocument = remember(customThemeJson) {
        when (val result = GameplayThemeCodec.decode(customThemeJson)) {
            is GameplayThemeDecodeResult.Success -> result.document
            is GameplayThemeDecodeResult.Error -> null
        }
    }
    var pendingThemeExport by remember { mutableStateOf("") }
    val importThemeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val source = runCatching { readThemeDocument(context, uri) }
            .getOrElse {
                SnackbarManager.show(context.getString(R.string.settings_custom_theme_import_failed, it.message ?: "unknown error"))
                return@rememberLauncherForActivityResult
            }
        when (val result = GameplayThemeCodec.decode(source)) {
            is GameplayThemeDecodeResult.Success -> {
                onCustomTheme(GameplayThemeCodec.encode(result.document))
                SnackbarManager.show(context.getString(R.string.settings_custom_theme_imported, result.document.name))
            }
            is GameplayThemeDecodeResult.Error -> {
                SnackbarManager.show(context.getString(R.string.settings_custom_theme_import_failed, result.reason))
            }
        }
    }
    val exportThemeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null || pendingThemeExport.isBlank()) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { writer ->
                writer.write(pendingThemeExport)
            } ?: error("Could not open the selected file")
        }.onSuccess {
            SnackbarManager.show(context.getString(R.string.settings_custom_theme_exported))
        }.onFailure {
            SnackbarManager.show(context.getString(R.string.settings_custom_theme_export_failed))
        }
        pendingThemeExport = ""
    }

    var openStartScreenDialog by rememberSaveable { mutableStateOf(false) }
    var startScreenOption by rememberSaveable(openStartScreenDialog) { mutableStateOf(PrefManager.startScreen) }

    // Status bar hide/show confirmation dialog
    var showStatusBarRestartDialog by rememberSaveable { mutableStateOf(false) }
    var pendingStatusBarValue by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showStatusBarLoadingDialog by rememberSaveable { mutableStateOf(false) }
    var hideStatusBar by rememberSaveable { mutableStateOf(PrefManager.hideStatusBarWhenNotInGame) }
    var swapFaceButtons by rememberSaveable { mutableStateOf(PrefManager.swapFaceButtons) }

    // Controller/gamepad hints visibility
    var showGamepadHints by rememberSaveable { mutableStateOf(PrefManager.showGamepadHints) }

    // Achievements
    var showAchievementNotifications by rememberSaveable { mutableStateOf(PrefManager.achievementShowNotification) }
    var playAchievementSound by rememberSaveable { mutableStateOf(PrefManager.achievementPlaySound) }

    // Language selection dialog
    var openLanguageDialog by rememberSaveable { mutableStateOf(false) }
    var showLanguageRestartDialog by rememberSaveable { mutableStateOf(false) }
    var pendingLanguageCode by rememberSaveable { mutableStateOf<String?>(null) }
    var showLanguageLoadingDialog by rememberSaveable { mutableStateOf(false) }
    val languageCodes = remember { LocaleHelper.getSupportedLanguageCodes() }
    val languageNames = remember { LocaleHelper.getSupportedLanguageNames() }
    var selectedLanguageIndex by rememberSaveable {
        mutableStateOf(
            languageCodes.indexOf(PrefManager.appLanguage).takeIf { it >= 0 } ?: 0,
        )
    }

    // Load Steam regions from assets
    val steamRegionsMap: Map<Int, String> = remember {
        val jsonString = context.assets.open("steam_regions.json").bufferedReader().use { it.readText() }
        Json.decodeFromString<Map<String, String>>(jsonString).mapKeys { it.key.toInt() }
    }
    val steamRegionsList = remember {
        // Always put 'Automatic' (id 0) first, then sort the rest alphabetically
        val entries = steamRegionsMap.toList()
        val (autoEntries, otherEntries) = entries.partition { it.first == 0 }
        autoEntries + otherEntries.sortedBy { it.second }
    }
    var openRegionDialog by rememberSaveable { mutableStateOf(false) }
    var selectedRegionIndex by rememberSaveable { mutableStateOf(
        steamRegionsList.indexOfFirst { it.first == PrefManager.cellId }.takeIf { it >= 0 } ?: 0
    ) }

    // GOG login state
    var gogLoginLoading by rememberSaveable { mutableStateOf(false) }

    // GOG library sync state
    var gogLibrarySyncing by rememberSaveable { mutableStateOf(false) }
    var gogLibrarySyncError by rememberSaveable { mutableStateOf<String?>(null) }
    var gogLibrarySyncSuccess by rememberSaveable { mutableStateOf(false) }
    var gogLibraryGameCount by rememberSaveable { mutableStateOf(0) }

    // Epic login state
    var epicLoginLoading by rememberSaveable { mutableStateOf(false) }

    // Amazon login state
    var amazonLoginLoading by rememberSaveable { mutableStateOf(false) }

    // Epic logout confirmation dialog state
    var showEpicLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var epicLogoutLoading by rememberSaveable { mutableStateOf(false) }

    var showFrontendSyncDialog by rememberSaveable { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    // Use Activity lifecycle scope for the OAuth result callback so it stays valid after
    // returning from GOGOAuthActivity (composition may have been left → rememberCoroutineScope cancelled).
    val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope

    // OAuth launchers are now provided by a parent composable so they can be
    // reused from both Settings and the System Menu. Settings continues to
    // derive its own loading state and toasts via callbacks in that parent.

    // Listen for GOG OAuth callback (e.g. from event)
    DisposableEffect(Unit) {
        Timber.d("[SettingsGOG]: Setting up GOG auth code event listener")
        val onGOGAuthCodeReceived: (AndroidEvent.GOGAuthCodeReceived) -> Unit = { event ->
            Timber.i("[SettingsGOG]: ✓ Received GOG auth code event")

            coroutineScope.launch {
                PlatformOAuthHandlers.handleGogAuthentication(
                    context = context,
                    authCode = event.authCode,
                    coroutineScope = coroutineScope,
                    onLoadingChange = { gogLoginLoading = it },
                    onError = { msg ->
                        if (msg != null) {
                            SnackbarManager.show(msg)
                        }
                    },
                    onSuccess = { count ->
                        gogLibraryGameCount = count
                        SnackbarManager.show(context.getString(R.string.gog_login_success_title))
                    },
                    onDialogClose = { }
                )
            }
        }

        PluviaApp.events.on<AndroidEvent.GOGAuthCodeReceived, Unit>(onGOGAuthCodeReceived)
        Timber.d("[SettingsGOG]: GOG auth code event listener registered")

        onDispose {
            PluviaApp.events.off<AndroidEvent.GOGAuthCodeReceived, Unit>(onGOGAuthCodeReceived)
            Timber.d("[SettingsGOG]: GOG auth code event listener unregistered")
        }
    }

    if (section == InterfaceSettingsSection.APPEARANCE || section == InterfaceSettingsSection.CONTROLS) SettingsGroup(
        modifier = Modifier.background(Color.Transparent),
    ) {
        if (section == InterfaceSettingsSection.APPEARANCE) {
        val themeOptions = listOf(
            stringResource(R.string.settings_app_theme_system),
            stringResource(R.string.settings_app_theme_light),
            stringResource(R.string.settings_app_theme_dark),
            stringResource(R.string.settings_app_theme_oled),
        )
        val activePaletteProfile = paletteProfiles.firstOrNull { it.style == paletteStyle }

        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_app_theme_title)) },
            subtitle = { Text(text = themeOptions[appTheme.ordinal]) },
            onClick = { openAppThemeDialog = true },
        )
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_color_profile_title)) },
            subtitle = {
                Text(
                    text = activePaletteProfile?.label
                        ?: paletteStyle.name.replace(Regex("([a-z])([A-Z])"), "$1 $2"),
                )
            },
            onClick = { openAppPaletteDialog = true },
        )

        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            enabled = customThemeDocument != null,
            title = { Text(text = stringResource(R.string.settings_custom_theme_enabled)) },
            subtitle = {
                Text(
                    text = customThemeDocument?.name
                        ?: stringResource(R.string.settings_custom_theme_not_imported),
                )
            },
            state = customThemeEnabled && customThemeDocument != null,
            onCheckedChange = onCustomThemeEnabled,
        )
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_custom_theme_edit)) },
            onClick = {
                themeEditorDocument = customThemeDocument ?: GameplayThemeCodec.safeDocument()
                showThemeEditor = true
            },
        )
        if (customThemeDocument != null) {
            SettingsMenuLink(
                colors = settingsTileColorsAlt(),
                title = { Text(text = stringResource(R.string.settings_custom_theme_duplicate)) },
                onClick = {
                    customThemeDocument?.let { document ->
                        themeEditorDocument = document.copy(
                            name = context.getString(
                                R.string.settings_custom_theme_duplicate_name,
                                document.name,
                            ).take(48),
                        )
                        showThemeEditor = true
                    }
                },
            )
        }
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_custom_theme_import)) },
            subtitle = { Text(text = stringResource(R.string.settings_custom_theme_import_subtitle)) },
            onClick = { importThemeLauncher.launch(arrayOf("*/*")) },
        )
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_custom_theme_export)) },
            subtitle = { Text(text = stringResource(R.string.settings_custom_theme_export_subtitle)) },
            onClick = {
                val document = customThemeDocument ?: GameplayThemeCodec.safeDocument()
                pendingThemeExport = GameplayThemeCodec.encode(document)
                val filename = document.name
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
                    .ifBlank { "gameplay-theme" }
                exportThemeLauncher.launch("$filename.gameplay-theme.json")
            },
        )
        if (customThemeDocument != null) {
            SettingsMenuLink(
                colors = settingsTileColorsAlt(),
                title = { Text(text = stringResource(R.string.settings_custom_theme_remove)) },
                subtitle = { Text(text = stringResource(R.string.settings_custom_theme_remove_subtitle)) },
                onClick = { showClearThemeDialog = true },
            )
        }
        }

        if (section == InterfaceSettingsSection.CONTROLS) {
            ControllerLayoutsSetting()
            GamepadQuickMenuSetting()
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_achievement_show_notification)) },
            state = showAchievementNotifications,
            onCheckedChange = {
                showAchievementNotifications = it
                PrefManager.achievementShowNotification = it
            },
        )
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_achievement_play_sound)) },
            state = playAchievementSound,
            onCheckedChange = {
                playAchievementSound = it
                PrefManager.achievementPlaySound = it
            },
        )
        // Achievement notification position
        val achPositionKeys = remember { ACHIEVEMENT_NOTIFICATION_POSITION.keys.toList() }
        val achPositionLabelResIds = remember { ACHIEVEMENT_NOTIFICATION_POSITION.values.toList() }
        val achPositionLabels = achPositionLabelResIds.map { stringResource(it) }
        var achPositionIndex by rememberSaveable {
            mutableStateOf(
                achPositionKeys.indexOf(PrefManager.achievementNotificationPosition).takeIf { it >= 0 } ?: achPositionKeys.indexOf("bottom_right")
            )
        }
        SettingsListDropdown(
            title = { Text(text = stringResource(R.string.settings_achievement_notification_position)) },
            items = achPositionLabels,
            value = achPositionIndex,
            onItemSelected = { idx ->
                achPositionIndex = idx
                PrefManager.achievementNotificationPosition = achPositionKeys[idx]
            },
            colors = settingsTileColorsAlt(),
        )
        }

        if (section == InterfaceSettingsSection.APPEARANCE) {
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_external_links_title)) },
            state = openWebLinks,
            onCheckedChange = {
                openWebLinks = it
                PrefManager.openWebLinksExternally = it
            },
        )
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_hide_statusbar_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_interface_hide_statusbar_subtitle)) },
            state = hideStatusBar,
            onCheckedChange = { newValue ->
                // Update UI immediately for responsive feel
                hideStatusBar = newValue
                // Store the pending value and show confirmation dialog
                pendingStatusBarValue = newValue
                showStatusBarRestartDialog = true
            },
        )

        var reduceMotion by rememberSaveable { mutableStateOf(PrefManager.reduceMotion) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_reduce_motion_title)) },
            state = reduceMotion,
            onCheckedChange = {
                reduceMotion = it
                PrefManager.reduceMotion = it
            },
        )
        }

        if (section == InterfaceSettingsSection.CONTROLS) {
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_swap_face_buttons_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_interface_swap_face_buttons_subtitle)) },
            state = swapFaceButtons,
            onCheckedChange = {
                swapFaceButtons = it
                PrefManager.swapFaceButtons = it
            },
        )

        // Steam Controller (2026 "Triton") support is opt-in: when on, every game launch connects to the controller
        // over BLE, which needs the runtime Bluetooth permissions (manifest entries alone don't grant them on API
        // 31+). Turning the switch on requests them and only sticks if they're granted — so the launch path can
        // never reach a Bluetooth call ungranted, and users without the hardware run exactly as before.
        // Shown as on only if the permissions are ALSO still granted: the user can revoke "Nearby devices" in
        // Android settings at any time, and the launch path refuses to start the transport without them — a switch
        // that still reads "on" would be claiming a feature that silently can't run.
        var steamControllerEnabled by rememberSaveable {
            mutableStateOf(
                PrefManager.steamControllerEnabled &&
                    app.gamenative.steamcontroller.TritonBle.hasPermissions(context),
            )
        }
        val setSteamControllerEnabled: (Boolean) -> Unit = { enabled ->
            steamControllerEnabled = enabled
            PrefManager.steamControllerEnabled = enabled
        }
        val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            val granted = result.values.all { it }
            setSteamControllerEnabled(granted)
            if (!granted) {
                // Android stops showing the dialog once a permission is permanently denied — requestPermissions
                // then returns "denied" instantly and tapping the switch again looks like it does nothing. In that
                // state the only route left is the app's own settings page, so say so and go there.
                val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                    .filterIsInstance<android.app.Activity>()
                    .firstOrNull()
                val canAskAgain = activity != null && app.gamenative.steamcontroller.TritonBle.REQUIRED_PERMISSIONS.any {
                    androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
                }
                if (canAskAgain) {
                    SnackbarManager.show(context.getString(R.string.settings_interface_steam_controller_denied))
                } else {
                    SnackbarManager.show(context.getString(R.string.settings_interface_steam_controller_denied_forever))
                    runCatching {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = android.net.Uri.parse("package:${context.packageName}")
                            },
                        )
                    }.onFailure { Timber.w(it, "Could not open app settings for the Bluetooth permission") }
                }
            }
        }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_steam_controller_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_interface_steam_controller_subtitle)) },
            state = steamControllerEnabled,
            onCheckedChange = { enabled ->
                if (!enabled || app.gamenative.steamcontroller.TritonBle.hasPermissions(context)) {
                    setSteamControllerEnabled(enabled)
                } else {
                    bluetoothPermissionLauncher.launch(app.gamenative.steamcontroller.TritonBle.REQUIRED_PERMISSIONS)
                }
            },
        )

        var warnBeforeExit by rememberSaveable { mutableStateOf(PrefManager.warnBeforeExit) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_warn_before_exit_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_interface_warn_before_exit_subtitle)) },
            state = warnBeforeExit,
            onCheckedChange = {
                warnBeforeExit = it
                PrefManager.warnBeforeExit = it
            },
        )

        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_show_gamepad_hints_title)) },
            state = showGamepadHints,
            onCheckedChange = { newValue ->
                showGamepadHints = newValue
                PrefManager.showGamepadHints = newValue
            },
        )
        }

        if (section == InterfaceSettingsSection.APPEARANCE) {
        if (!BuildConfig.MODERN_ANDROID) {
            val anyFrontendSyncConfigured by FrontendSyncManager.anyConfigured.collectAsState()
            SettingsMenuLink(
                colors = settingsTileColorsAlt(),
                title = { Text(text = stringResource(R.string.settings_interface_frontend_sync_title)) },
                subtitle = { Text(text = stringResource(R.string.settings_interface_frontend_sync_subtitle)) },
                action = if (anyFrontendSyncConfigured) {
                    { FrontendSyncResyncButton() }
                } else null,
                onClick = { showFrontendSyncDialog = true },
            )
        }

        // Language selection
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_language)) },
            subtitle = { Text(text = LocaleHelper.getLanguageDisplayName(PrefManager.appLanguage)) },
            onClick = { openLanguageDialog = true },
        )

        // Unified visual icon picker (affects app and notification icons)
        var selectedVariant by rememberSaveable { mutableStateOf(if (PrefManager.useAltLauncherIcon || PrefManager.useAltNotificationIcon) 1 else 0) }
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.settings_interface_icon_style),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconVariantCard(
                    label = stringResource(R.string.settings_theme_default),
                    launcherIconRes = R.mipmap.ic_launcher,
                    notificationIconRes = R.drawable.ic_notification,
                    selected = selectedVariant == 0,
                    onClick = {
                        selectedVariant = 0
                        PrefManager.useAltLauncherIcon = false
                        PrefManager.useAltNotificationIcon = false
                        IconSwitcher.applyLauncherIcon(context, false)
                    },
                )
                IconVariantCard(
                    label = stringResource(R.string.settings_theme_alternate),
                    launcherIconRes = R.mipmap.ic_launcher_alt,
                    notificationIconRes = R.drawable.ic_notification_alt,
                    selected = selectedVariant == 1,
                    onClick = {
                        selectedVariant = 1
                        PrefManager.useAltLauncherIcon = true
                        PrefManager.useAltNotificationIcon = true
                        IconSwitcher.applyLauncherIcon(context, true)
                    },
                )
            }
        }
        }
    }

    // Custom Game Settings
    if (section == InterfaceSettingsSection.LIBRARY) SettingsGroup(
        modifier = Modifier.background(Color.Transparent),
        title = { Text(text = stringResource(R.string.settings_interface_custom_games)) },
    ) {
        var importCustomGameAsSteamGame by rememberSaveable { mutableStateOf(PrefManager.importCustomGameAsSteamGame) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_custom_game_import_as_steam)) },
            state = importCustomGameAsSteamGame,
            onCheckedChange = {
                importCustomGameAsSteamGame = it
                PrefManager.importCustomGameAsSteamGame = it
            },
        )
    }

    if (section == InterfaceSettingsSection.LIBRARY) SettingsGroup(
        modifier = Modifier.background(Color.Transparent),
        title = { Text(text = stringResource(R.string.settings_shortcuts_group_title)) },
    ) {
        var shortcutOpensGamePage by rememberSaveable { mutableStateOf(PrefManager.shortcutOpensGamePage) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_shortcut_opens_page_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_shortcut_opens_page_subtitle)) },
            state = shortcutOpensGamePage,
            onCheckedChange = {
                shortcutOpensGamePage = it
                PrefManager.shortcutOpensGamePage = it
            },
        )
    }

    if (section == InterfaceSettingsSection.LIBRARY) SettingsGroup(
        modifier = Modifier.background(Color.Transparent),
        title = { Text(text = stringResource(R.string.settings_interface_second_screen_group)) },
    ) {
        val secondScreenEnabled = PrefManager.dualScreenLauncherState.value
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_second_screen_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_interface_second_screen_subtitle)) },
            state = secondScreenEnabled,
            onCheckedChange = {
                PrefManager.dualScreenLauncher = it
            },
        )

        var heroTitleMode by rememberSaveable {
            mutableStateOf(if (PrefManager.dualScreenHeroUseLogo) 0 else 1)
        }
        SettingsListDropdown(
            enabled = secondScreenEnabled,
            colors = settingsTileColorsAlt(),
            value = heroTitleMode,
            items = listOf(
                stringResource(R.string.settings_interface_second_screen_title_logo),
                stringResource(R.string.settings_interface_second_screen_title_text),
            ),
            title = { Text(stringResource(R.string.settings_interface_second_screen_hero_title)) },
            onItemSelected = { selected ->
                heroTitleMode = selected
                PrefManager.dualScreenHeroUseLogo = selected == 0
            },
        )

        var gameTitleMode by rememberSaveable {
            mutableStateOf(if (PrefManager.dualScreenGameUseLogo) 0 else 1)
        }
        SettingsListDropdown(
            enabled = secondScreenEnabled,
            colors = settingsTileColorsAlt(),
            value = gameTitleMode,
            items = listOf(
                stringResource(R.string.settings_interface_second_screen_title_logo),
                stringResource(R.string.settings_interface_second_screen_title_text),
            ),
            title = { Text(stringResource(R.string.settings_interface_second_screen_game_title)) },
            onItemSelected = { selected ->
                gameTitleMode = selected
                PrefManager.dualScreenGameUseLogo = selected == 0
            },
        )

        var motionHaptics by rememberSaveable { mutableStateOf(PrefManager.touchpadMotionHaptics) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(stringResource(R.string.settings_touchpad_scroll_haptics)) },
            subtitle = { Text(stringResource(R.string.settings_touchpad_scroll_haptics_summary)) },
            state = motionHaptics,
            onCheckedChange = {
                motionHaptics = it
                PrefManager.touchpadMotionHaptics = it
            },
        )

        var defaultGamePanel by rememberSaveable {
            mutableStateOf(PrefManager.dualScreenGameDefaultPanel)
        }
        SettingsListDropdown(
            enabled = secondScreenEnabled,
            colors = settingsTileColorsAlt(),
            value = defaultGamePanel,
            items = listOf(
                stringResource(R.string.settings_interface_second_screen_panel_game),
                stringResource(R.string.quick_menu_title),
            ),
            title = { Text(stringResource(R.string.settings_interface_second_screen_default_panel_title)) },
            onItemSelected = { selected ->
                defaultGamePanel = selected
                PrefManager.dualScreenGameDefaultPanel = selected
            },
        )
    }

    // Platform integrations now live in the System Menu. The detailed
    // integration tiles and logout flows have been removed from Settings
    // to avoid duplication.

    // Downloads settings
    if (section == InterfaceSettingsSection.DOWNLOADS) SettingsGroup(
        modifier = Modifier.background(Color.Transparent),
    ) {
        var wifiOnlyDownload by rememberSaveable { mutableStateOf(PrefManager.downloadOnWifiOnly) }
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_wifi_only_title)) },
            state = wifiOnlyDownload,
            onCheckedChange = {
                wifiOnlyDownload = it
                PrefManager.downloadOnWifiOnly = it
            },
        )

        // Download speed setting
        val downloadSpeedLabels = listOf(
            stringResource(R.string.settings_download_slow),
            stringResource(R.string.settings_download_medium),
            stringResource(R.string.settings_download_fast),
            stringResource(R.string.settings_download_blazing),
        )
        val downloadSpeedValues = remember { listOf(8, 16, 24, 32) }
        var downloadSpeedValue by rememberSaveable {
            mutableStateOf(
                downloadSpeedValues.indexOf(PrefManager.downloadSpeed).takeIf { it >= 0 }?.toFloat() ?: 2f
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_download_speed),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.settings_download_heat_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.size(8.dp))
            Slider(
                value = downloadSpeedValue,
                onValueChange = { newIndex ->
                    downloadSpeedValue = newIndex
                    val index = newIndex.roundToInt().coerceIn(0, 3)
                    PrefManager.downloadSpeed = downloadSpeedValues[index]
                },
                valueRange = 0f..3f,
                steps = 2, // Creates exactly 4 positions: 0, 1, 2, 3
            )
            // Labels below slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                downloadSpeedLabels.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(60.dp)
                    )
                }
            }
        }

        val ctx = LocalContext.current
        val sm = ctx.getSystemService(StorageManager::class.java)

        // All writable install target volumes (SD / USB / adopted primary storage).
        // getExternalFilesDirs misses USB OTG on most devices, so StorageUtils also
        // enumerates StorageManager.storageVolumes and synthesizes the per-app files dir.
        // Runs off the composition thread because synthesizing the USB candidate
        // may need mkdirs() on first plug-in.
        val externalStorageFallbackLabel = stringResource(R.string.storage_external)
        val volumes by produceState<List<File>?>(null, ctx) {
            value = withContext(Dispatchers.IO) {
                StorageUtils.getAllExternalFilesDirs(ctx)
                    .filter { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
                    .filter { StorageUtils.isExternalInstallTarget(sm, it) }
            }
        }

        val dirs = volumes.orEmpty()
        val labels = remember(dirs, externalStorageFallbackLabel) {
            val drives = dirs.map { sm?.getStorageVolume(it) }
            val names = drives.map { it?.getDescription(ctx) ?: externalStorageFallbackLabel }
            names.mapIndexed { index, name ->
                if (names.count { it == name } == 1) name else "$name · ${drives[index]?.uuid ?: (index + 1)}"
            }
        }
        var externalRoot by remember {
            mutableStateOf(PrefManager.externalStoragePath.takeIf { PrefManager.useExternalStorage })
        }
        var savingRoot by remember { mutableStateOf(false) }
        val selected = installDestinationIndex(dirs, externalRoot)
        SettingsListDropdown(
            title = { Text(stringResource(R.string.game_install_destination)) },
            items = listOf(stringResource(R.string.game_install_internal)) + labels,
            value = selected,
            fallbackDisplay = stringResource(if (volumes == null) R.string.container_storage_loading else R.string.game_install_unavailable),
            enabled = volumes != null && !savingRoot && (dirs.isNotEmpty() || externalRoot != null),
            onItemSelected = { index ->
                val dir = dirs.getOrNull(index - 1)
                if (index != selected && !savingRoot && (index == 0 || dir != null)) {
                    savingRoot = true
                    coroutineScope.launch {
                        try {
                            val root = withContext(Dispatchers.IO) { dir?.let(StorageUtils::preferredInstallRoot) }
                            PrefManager.setGameInstallRoot(root)
                            externalRoot = root
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SnackbarManager.show(ctx.getString(R.string.game_install_destination_failed))
                        } finally {
                            savingRoot = false
                        }
                    }
                }
            },
            colors = settingsTileColorsAlt(),
        )
        // Steam download server selection
        SettingsMenuLink(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.settings_interface_download_server_title)) },
            subtitle = {
                Text(text = steamRegionsList.getOrNull(selectedRegionIndex)?.second ?: stringResource(R.string.settings_region_default))
            },
            onClick = { openRegionDialog = true },
        )

        // Local save-backup retention (CloudSaveBackupManager keeps this many PRE_SYNC snapshots per game)
        val saveBackupsToKeepValues = remember { listOf(0, 1, 3, 5, 10) }
        val saveBackupsToKeepLabels = listOf(
            stringResource(R.string.save_backup_keep_off),
            stringResource(R.string.save_backup_keep_count, 1),
            stringResource(R.string.save_backup_keep_count, 3),
            stringResource(R.string.save_backup_keep_count, 5),
            stringResource(R.string.save_backup_keep_count, 10),
        )
        var saveBackupsToKeepIndex by rememberSaveable {
            mutableStateOf(
                saveBackupsToKeepValues.indexOf(PrefManager.saveBackupsToKeep).takeIf { it >= 0 } ?: 2
            )
        }
        SettingsListDropdown(
            colors = settingsTileColorsAlt(),
            value = saveBackupsToKeepIndex,
            items = saveBackupsToKeepLabels,
            title = { Text(text = stringResource(R.string.save_backup_keep_title)) },
            subtitle = { Text(text = stringResource(R.string.save_backup_keep_subtitle)) },
            onItemSelected = { index ->
                saveBackupsToKeepIndex = index
                PrefManager.saveBackupsToKeep = saveBackupsToKeepValues[index]
            },
        )
    }

    // Steam Download Server choice dialog
    SingleChoiceDialog(
        openDialog = openRegionDialog,
        icon = Icons.Default.Map,
        iconDescription = stringResource(R.string.settings_interface_download_server_title),
        title = stringResource(R.string.settings_interface_download_server_title),
        items = steamRegionsList.map { it.second },
        currentItem = selectedRegionIndex,
        onSelected = { index ->
            selectedRegionIndex = index
            val selectedId = steamRegionsList[index].first
            PrefManager.cellId = selectedId
            PrefManager.cellIdManuallySet = selectedId != 0
        },
        onDismiss = { openRegionDialog = false },
    )

    // Status bar restart confirmation dialog
    MessageDialog(
        visible = showStatusBarRestartDialog,
        title = stringResource(R.string.settings_interface_restart_required_title),
        message = stringResource(R.string.settings_language_restart_message),
        confirmBtnText = stringResource(R.string.settings_language_restart_confirm),
        dismissBtnText = stringResource(R.string.cancel),
        onConfirmClick = {
            showStatusBarRestartDialog = false
            val newValue = pendingStatusBarValue ?: return@MessageDialog
            // Save preference and show loading dialog
            PrefManager.hideStatusBarWhenNotInGame = newValue
            showStatusBarLoadingDialog = true
            pendingStatusBarValue = null
        },
        onDismissRequest = {
            showStatusBarRestartDialog = false
            // Revert toggle to original value
            hideStatusBar = PrefManager.hideStatusBarWhenNotInGame
            pendingStatusBarValue = null
        },
        onDismissClick = {
            showStatusBarRestartDialog = false
            // Revert toggle to original value
            hideStatusBar = PrefManager.hideStatusBarWhenNotInGame
            pendingStatusBarValue = null
        },
    )

    // Loading dialog while saving and restarting
    LaunchedEffect(showStatusBarLoadingDialog) {
        if (showStatusBarLoadingDialog) {
            // Wait a bit for the preference to be saved (DataStore operations are async)
            delay(300)
            // Verify the preference was saved by reading it back
            withContext(Dispatchers.IO) {
                // Small delay to ensure DataStore write completes
                delay(200)
            }
            // Restart the app
            AppUtils.restartApplication(context)
        }
    }

    LoadingDialog(
        visible = showStatusBarLoadingDialog,
        progress = -1f, // Indeterminate progress
        message = context.getString(R.string.settings_saving_restarting),
    )

    SingleChoiceDialog(
        openDialog = openAppThemeDialog,
        icon = Icons.Default.BrightnessMedium,
        title = stringResource(R.string.settings_app_theme_title),
        items = listOf(
            stringResource(R.string.settings_app_theme_system),
            stringResource(R.string.settings_app_theme_light),
            stringResource(R.string.settings_app_theme_dark),
            stringResource(R.string.settings_app_theme_oled),
        ),
        currentItem = appTheme.ordinal,
        onSelected = { index ->
            onAppTheme(AppTheme.entries[index])
            openAppThemeDialog = false
        },
        onDismiss = { openAppThemeDialog = false },
    )

    MessageDialog(
        visible = showClearThemeDialog,
        title = stringResource(R.string.settings_custom_theme_remove),
        message = stringResource(R.string.settings_custom_theme_remove_message),
        confirmBtnText = stringResource(R.string.settings_custom_theme_remove_confirm),
        dismissBtnText = stringResource(R.string.cancel),
        onConfirmClick = {
            showClearThemeDialog = false
            onClearCustomTheme()
        },
        onDismissRequest = { showClearThemeDialog = false },
        onDismissClick = { showClearThemeDialog = false },
    )

    ThemeEditorPage(
        visible = showThemeEditor,
        initialDocument = themeEditorDocument ?: customThemeDocument ?: GameplayThemeCodec.safeDocument(),
        onSave = { document ->
            onCustomTheme(GameplayThemeCodec.encode(document))
            showThemeEditor = false
            themeEditorDocument = null
            SnackbarManager.show(context.getString(R.string.settings_custom_theme_saved, document.name))
        },
        onDismiss = {
            showThemeEditor = false
            themeEditorDocument = null
        },
    )

    val paletteEntries = paletteProfiles.map { it.style }
    val selectedPaletteIndex = paletteEntries.indexOf(paletteStyle).takeIf { it >= 0 } ?: 0
    SingleChoiceDialog(
        openDialog = openAppPaletteDialog,
        icon = Icons.Default.ColorLens,
        title = stringResource(R.string.settings_color_profile_title),
        items = paletteProfiles.map { it.label },
        currentItem = selectedPaletteIndex,
        onSelected = { index ->
            onPaletteStyle(paletteEntries[index])
            openAppPaletteDialog = false
        },
        onDismiss = { openAppPaletteDialog = false },
        itemDescription = { index -> paletteProfiles[index].description },
        itemPreview = { index ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                paletteProfiles[index].swatches.forEach { color ->
                    Box(
                        modifier = Modifier
                            .size(width = 10.dp, height = 32.dp)
                            .background(color, RoundedCornerShape(2.dp)),
                    )
                }
            }
        },
    )

    // Language selection dialog
    SingleChoiceDialog(
        openDialog = openLanguageDialog,
        icon = Icons.Default.Map,
        iconDescription = stringResource(R.string.settings_language),
        title = stringResource(R.string.settings_select_language),
        items = languageNames,
        currentItem = selectedLanguageIndex,
        onSelected = { index ->
            selectedLanguageIndex = index
            val selectedCode = languageCodes[index]
            // Check if language actually changed
            if (selectedCode != PrefManager.appLanguage) {
                pendingLanguageCode = selectedCode
                showLanguageRestartDialog = true
            }
            openLanguageDialog = false
        },
        onDismiss = { openLanguageDialog = false },
    )

    // Language change restart confirmation dialog
    MessageDialog(
        visible = showLanguageRestartDialog,
        title = stringResource(R.string.settings_language_restart_title),
        message = stringResource(R.string.settings_language_restart_message),
        confirmBtnText = stringResource(R.string.settings_language_restart_confirm),
        dismissBtnText = stringResource(R.string.cancel),
        onConfirmClick = {
            showLanguageRestartDialog = false
            val newLanguage = pendingLanguageCode ?: return@MessageDialog
            // Save preference and show loading dialog
            PrefManager.appLanguage = newLanguage
            showLanguageLoadingDialog = true
            pendingLanguageCode = null
        },
        onDismissRequest = {
            showLanguageRestartDialog = false
            // Revert selection to original value
            selectedLanguageIndex = languageCodes.indexOf(PrefManager.appLanguage).takeIf { it >= 0 } ?: 0
            pendingLanguageCode = null
        },
        onDismissClick = {
            showLanguageRestartDialog = false
            // Revert selection to original value
            selectedLanguageIndex = languageCodes.indexOf(PrefManager.appLanguage).takeIf { it >= 0 } ?: 0
            pendingLanguageCode = null
        },
    )

    // Loading dialog while saving and restarting for language change
    LaunchedEffect(showLanguageLoadingDialog) {
        if (showLanguageLoadingDialog) {
            // Wait a bit for the preference to be saved (DataStore operations are async)
            delay(300)
            // Verify the preference was saved by reading it back
            withContext(Dispatchers.IO) {
                // Small delay to ensure DataStore write completes
                delay(200)
            }
            // Restart the app
            AppUtils.restartApplication(context)
        }
    }

    LoadingDialog(
        visible = showLanguageLoadingDialog,
        progress = -1f, // Indeterminate progress
        message = stringResource(R.string.settings_language_changing),
    )

    if (showFrontendSyncDialog) {
        FrontendSyncDialog(onDismiss = { showFrontendSyncDialog = false })
    }

    // GOG/Epic/Amazon login and logout flows (including loading dialogs and
    // confirmations) are now owned by the System Menu and shared helpers.

}

private const val MAX_THEME_FILE_BYTES = 128 * 1024

private fun readThemeDocument(context: Context, uri: Uri): String {
    val declaredSize = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    require(declaredSize <= MAX_THEME_FILE_BYTES || declaredSize < 0L) { "Theme file is larger than 128 KiB" }
    return context.contentResolver.openInputStream(uri)?.use(::readThemeDocument)
        ?: error("Could not open the selected file")
}

private fun readThemeDocument(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size() + count <= MAX_THEME_FILE_BYTES) { "Theme file is larger than 128 KiB" }
        output.write(buffer, 0, count)
    }
    return output.toString(Charsets.UTF_8.name())
}


@Composable
private fun IconVariantCard(
    label: String,
    launcherIconRes: Int,
    notificationIconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val border = if (selected) BorderStroke(2.dp, PluviaTheme.colors.accentPurple) else BorderStroke(
        1.dp,
        PluviaTheme.colors.borderDefault.copy(alpha = 0.5f),
    )
    Card(
        modifier = Modifier
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        border = border,
        colors = CardDefaults.cardColors(),
    ) {
        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(72.dp), contentAlignment = Alignment.BottomEnd) {
                AndroidView(
                    modifier = Modifier.matchParentSize(),
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            setImageResource(launcherIconRes)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                        }
                    },
                )
                Image(
                    painter = painterResource(id = notificationIconRes),
                    contentDescription = stringResource(
                        R.string.settings_notification_icon_description,
                        label,
                    ),
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = label)
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
@Composable
private fun Preview_SettingsScreen() {
    val isPreview = LocalInspectionMode.current
    if (!isPreview) {
        val context = LocalContext.current
        PrefManager.init(context)
    }
    PluviaTheme {
        SettingsGroupInterface(
            appTheme = AppTheme.DAY,
            paletteStyle = PaletteStyle.TonalSpot,
            onAppTheme = { },
            onPaletteStyle = { },
        )
    }
}



@Composable
private fun GamepadQuickMenuSetting() {
    val buttons = listOf(
        android.view.KeyEvent.KEYCODE_UNKNOWN to R.string.disabled,
        android.view.KeyEvent.KEYCODE_BUTTON_START to R.string.button_start,
        android.view.KeyEvent.KEYCODE_BUTTON_SELECT to R.string.button_select,
        android.view.KeyEvent.KEYCODE_BUTTON_THUMBL to R.string.button_l3,
        android.view.KeyEvent.KEYCODE_BUTTON_THUMBR to R.string.button_r3,
    )
    var selected by rememberSaveable {
        mutableStateOf(buttons.indexOfFirst { it.first == PrefManager.gamepadQuickMenuButton }.coerceAtLeast(0))
    }
    SettingsListDropdown(
        colors = settingsTileColorsAlt(),
        value = selected,
        items = buttons.map { stringResource(it.second) },
        title = { Text(stringResource(R.string.settings_gamepad_quick_menu_title)) },
        subtitle = { Text(stringResource(R.string.settings_gamepad_quick_menu_description)) },
        onItemSelected = { index ->
            selected = index
            PrefManager.gamepadQuickMenuButton = buttons[index].first
        },
    )
}

@Composable
private fun ControllerLayoutsSetting() {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsMenuLink(
        colors = settingsTileColorsAlt(),
        title = { Text(stringResource(R.string.controller_layouts)) },
        subtitle = { Text(stringResource(R.string.layout_choose_game)) },
        onClick = { open = true },
    )
    if (!open) return

    val context = LocalContext.current
    val games by produceState<List<ContainerStorageManager.InstalledGame>?>(null, context) {
        value = ContainerStorageManager.installedGamesForSelection(context)
    }
    var gameId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = games?.firstOrNull { it.appId == gameId }
    val installed = games
    if (selected != null) {
        GameControllerLayouts(selected.appId, selected.displayName, onDismiss = { gameId = null })
    } else if (!installed.isNullOrEmpty()) {
        SingleChoiceDialog(openDialog = true, title = stringResource(R.string.layout_choose_game),
            items = installed.map { it.displayName }, currentItem = -1,
            itemDescription = { gameSourceLabel(installed[it].gameSource) },
            onSelected = { gameId = installed[it].appId }, onDismiss = { open = false })
    } else {
        ConsoleSettingsPage(visible = true, title = stringResource(R.string.controller_layouts), onDismissRequest = { open = false }) {
            if (installed == null) CircularProgressIndicator() else Text(stringResource(R.string.layout_no_games))
        }
    }
}
