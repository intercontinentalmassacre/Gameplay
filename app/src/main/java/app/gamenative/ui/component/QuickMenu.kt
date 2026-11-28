package app.gamenative.ui.component

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import app.gamenative.ui.screen.library.directXSummary
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.gamenative.PrefManager
import app.gamenative.data.GameSource
import app.gamenative.R
import app.gamenative.display.GameNativeDrm
import app.gamenative.display.GamescopeCommandQueue
import app.gamenative.display.GamescopeFeature
import app.gamenative.display.GamescopeLook
import app.gamenative.display.GamescopeScalingFilter
import app.gamenative.display.GamescopeScalingMode
import app.gamenative.display.GamescopeSettings
import app.gamenative.ui.component.settings.SettingsListDropdown
import app.gamenative.utils.LsfgQuickMenuHelper
import app.gamenative.ui.data.PerformanceHudConfig
import app.gamenative.ui.data.PerformanceHudSize
import app.gamenative.ui.screen.xserver.InGameAchievements
import app.gamenative.ui.screen.xserver.InGameAchievementsOverlay
import app.gamenative.ui.screen.xserver.InGameContainerSettings
import app.gamenative.ui.screen.xserver.InGameContainerSettingsOverlay
import app.gamenative.ui.theme.PluviaTheme
import app.gamenative.ui.theme.motionSpec
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.LsfgVkManager
import app.gamenative.ui.util.adaptivePanelWidth
import app.gamenative.utils.MathUtils.normalizedProgress
import app.gamenative.utils.rememberHasExternalDisplay
import com.winlator.container.Container
import com.winlator.renderer.GLRenderer
import com.winlator.renderer.VulkanRenderer
import com.winlator.winhandler.ProcessInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import kotlin.math.roundToInt

object QuickMenuAction {
    const val KEYBOARD = 1
    const val INPUT_CONTROLS = 2
    const val EXIT_GAME = 3
    const val EDIT_CONTROLS = 4
    const val EDIT_PHYSICAL_CONTROLLER = 5
    const val PERFORMANCE_HUD = 6
    const val TOUCHSCREEN_MODE = 7
    const val DISABLE_MOUSE = 8
    const val SHOOTER_MODE = 9
    const val RADIAL_MENU = 10
    const val CONTAINER_SETTINGS = 11
    const val CONTAINER_RESTART = 12
    const val SYSTEM_MENU = 13
    // Steam Controller (Triton) live editors — shown in the CONTROLLER tab only when an SC is connected.
    const val SC_BINDINGS = 14
    const val SC_LAYOUT = 15
    // Single root entry that opens the Steam Controller editor hub (lists the editors above).
    const val SC_ROOT = 16
    const val CONTROLLER_LAYOUTS = 17
    const val LIVE_INPUT = 18
    const val MANGO_HUD = 19
}

private object QuickMenuTab {
    const val HUD = 0
    const val LSFG = 1
    const val EFFECTS = 2
    const val CONTROLLER = 3
    const val TOOLS = 4
    const val INVITE = 5
}

data class QuickMenuItem(
    val id: Int,
    val icon: ImageVector,
    val labelResId: Int,
    val accentColor: Color = Color.Unspecified,
    val enabled: Boolean = true,
)

private enum class PerformanceHudPreset(val labelResId: Int) {
    FPS_ONLY(R.string.performance_hud_preset_fps_only),
    ESSENTIAL(R.string.performance_hud_preset_essential),
    BATTERY(R.string.performance_hud_preset_battery),
    FULL(R.string.performance_hud_preset_full),
}

private fun applyPerformanceHudPreset(
    currentConfig: PerformanceHudConfig,
    preset: PerformanceHudPreset,
): PerformanceHudConfig {
    return when (preset) {
        PerformanceHudPreset.FPS_ONLY -> currentConfig.copy(
            showFrameRate = true,
            showCpuUsage = false,
            showGpuUsage = false,
            showRamUsage = false,
            showBatteryLevel = false,
            showPowerDraw = false,
            showBatteryRuntime = false,
            showBatteryTemperature = false,
            showClockTime = false,
            showCpuTemperature = false,
            showGpuTemperature = false,
            showFrameRateGraph = false,
            showCpuUsageGraph = false,
            showGpuUsageGraph = false,
        )

        PerformanceHudPreset.ESSENTIAL -> currentConfig.copy(
            showFrameRate = true,
            showCpuUsage = true,
            showGpuUsage = true,
            showRamUsage = true,
            showBatteryLevel = false,
            showPowerDraw = false,
            showBatteryRuntime = false,
            showBatteryTemperature = false,
            showClockTime = false,
            showCpuTemperature = false,
            showGpuTemperature = false,
            showFrameRateGraph = false,
            showCpuUsageGraph = false,
            showGpuUsageGraph = false,
        )

        PerformanceHudPreset.BATTERY -> currentConfig.copy(
            showFrameRate = true,
            showCpuUsage = true,
            showGpuUsage = true,
            showRamUsage = true,
            showBatteryLevel = true,
            showPowerDraw = false,
            showBatteryRuntime = true,
            showBatteryTemperature = true,
            showClockTime = false,
            showCpuTemperature = false,
            showGpuTemperature = false,
            showFrameRateGraph = true,
            showCpuUsageGraph = false,
            showGpuUsageGraph = false,
        )

        PerformanceHudPreset.FULL -> currentConfig.copy(
            showFrameRate = true,
            showCpuUsage = true,
            showGpuUsage = true,
            showRamUsage = true,
            showBatteryLevel = true,
            showPowerDraw = true,
            showBatteryRuntime = true,
            showBatteryTemperature = true,
            showClockTime = true,
            showCpuTemperature = true,
            showGpuTemperature = true,
            showFrameRateGraph = true,
            showCpuUsageGraph = true,
            showGpuUsageGraph = true,
        )
    }
}

private fun matchesPerformanceHudPreset(
    currentConfig: PerformanceHudConfig,
    preset: PerformanceHudPreset,
): Boolean {
    val presetConfig = applyPerformanceHudPreset(currentConfig, preset)
    return currentConfig.showFrameRate == presetConfig.showFrameRate &&
        currentConfig.showCpuUsage == presetConfig.showCpuUsage &&
        currentConfig.showGpuUsage == presetConfig.showGpuUsage &&
        currentConfig.showRamUsage == presetConfig.showRamUsage &&
        currentConfig.showBatteryLevel == presetConfig.showBatteryLevel &&
        currentConfig.showPowerDraw == presetConfig.showPowerDraw &&
        currentConfig.showBatteryRuntime == presetConfig.showBatteryRuntime &&
        currentConfig.showBatteryTemperature == presetConfig.showBatteryTemperature &&
        currentConfig.showClockTime == presetConfig.showClockTime &&
        currentConfig.showCpuTemperature == presetConfig.showCpuTemperature &&
        currentConfig.showGpuTemperature == presetConfig.showGpuTemperature &&
        currentConfig.showFrameRateGraph == presetConfig.showFrameRateGraph &&
        currentConfig.showCpuUsageGraph == presetConfig.showCpuUsageGraph &&
        currentConfig.showGpuUsageGraph == presetConfig.showGpuUsageGraph
}

// fpsLimiterSteps / fpsLimiterCurrentIndex / fpsLimiterProgress /
// nextFpsLimiterValue / previousFpsLimiterValue live in FpsLimiterUtils.kt

@Composable
fun QuickMenu(
    isVisible: Boolean,
    onDismiss: () -> Unit,
    onItemSelected: (Int) -> Boolean,
    renderer: VulkanRenderer? = null,
    glRenderer: GLRenderer? = null,
    container: Container? = null,
    wineProcesses: List<ProcessInfo> = emptyList(),
    isWineProcessesLoading: Boolean = false,
    onToolsVisibilityChanged: (Boolean) -> Unit = {},
    onEndWineProcess: (ProcessInfo) -> Unit = {},
    isPerformanceHudEnabled: Boolean = false,
    performanceHudConfig: PerformanceHudConfig = PerformanceHudConfig(),
    fpsLimiterEnabled: Boolean = true,
    fpsLimiterTarget: Int = 60,
    fpsLimiterMax: Int = 60,
    onPerformanceHudConfigChanged: (PerformanceHudConfig) -> Unit = {},
    onFpsLimiterEnabledChanged: (Boolean) -> Unit = {},
    onFpsLimiterChanged: (Int) -> Unit = {},
    hasPhysicalController: Boolean = false,
    /** A Steam Controller (Triton) is live this session — surface its rich editors and hide the generic gamepad
     *  mapper (the BLE Triton isn't an Android input device, so the generic mapper doesn't apply to it). */
    isSteamControllerLive: Boolean = false,
    isTouchscreenModeActive: Boolean = false,
    onTouchGestureSettingsClick: () -> Unit = {},
    isShooterModeActive: Boolean = false,
    onShooterModeSettingsClick: () -> Unit = {},
    activeToggleIds: Set<Int> = emptySet(),
    // LSFG hot-reload state (tab only visible when isLsfgAvailable)
    isLsfgAvailable: Boolean = false,
    lsfgMultiplier: Int = 2,
    lsfgFlowScale: Float = 0.80f,
    lsfgPerformanceMode: Boolean = true,
    onLsfgMultiplierChanged: (Int) -> Unit = {},
    onLsfgFlowScaleChanged: (Float) -> Unit = {},
    onLsfgPerformanceModeChanged: (Boolean) -> Unit = {},
    onAnimationComplete: (Boolean) -> Unit = {},
    /** Lets the menu open itself when the running game asks for its Steam invite dialog. */
    onRequestOpen: () -> Unit = {},
    onResumeGame: () -> Unit = onDismiss,
    fullScreen: Boolean = false,
    modifier: Modifier = Modifier,
    isGamescopeSession: Boolean = false,
    availableControllerActions: Set<Int>? = null,
    exitEnabled: Boolean = true,
    externalFpsLimiterAvailable: Boolean = false,
    externalFpsLimiterMin: Int = 5,
    externalPerformanceHudAvailable: Boolean = false,
    externalMangoHudEnabled: Boolean? = null,
    externalOverlay: Boolean = false,
    externalFramegenMultiplier: Int = 1,
    externalFramegenOptions: List<Int> = emptyList(),
    externalFramegenPending: Boolean = false,
    externalFramegenFailed: Boolean = false,
    onExternalFramegenMultiplier: (Int) -> Unit = {},
    externalScalingMode: String? = null,
    onExternalScalingChanged: (String) -> Unit = {},
) {
    val controllerItems = buildList {
        // Steam Controller editors live behind a single root entry (most relevant when a Triton is connected).
        if (isSteamControllerLive) {
            add(QuickMenuItem(QuickMenuAction.SC_ROOT, Icons.Filled.Gamepad, R.string.sc_edit_root, PluviaTheme.colors.accentPurple))
        }
        add(
            QuickMenuItem(
                id = QuickMenuAction.KEYBOARD,
                icon = Icons.Default.Keyboard,
                labelResId = R.string.keyboard,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.INPUT_CONTROLS,
                icon = Icons.Default.TouchApp,
                labelResId = R.string.input_controls,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.DISABLE_MOUSE,
                icon = Icons.Filled.Mouse,
                labelResId = R.string.disable_mouse_input,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        // The generic gamepad mapper doesn't apply to the BLE Steam Controller — hide it when an SC is live.
        if (hasPhysicalController && !isSteamControllerLive) {
            add(QuickMenuItem(QuickMenuAction.CONTROLLER_LAYOUTS, Icons.Default.Gamepad, R.string.controller_layouts, PluviaTheme.colors.accentPurple))
            add(
                QuickMenuItem(
                    id = QuickMenuAction.EDIT_PHYSICAL_CONTROLLER,
                    icon = Icons.Default.Gamepad,
                    labelResId = R.string.edit_physical_controller,
                    accentColor = PluviaTheme.colors.accentPurple,
                )
            )
        }
        add(
            QuickMenuItem(
                id = QuickMenuAction.EDIT_CONTROLS,
                icon = Icons.Default.Edit,
                labelResId = R.string.edit_controls,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.TOUCHSCREEN_MODE,
                icon = Icons.Default.Fingerprint,
                labelResId = R.string.touchscreen_mode,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.SHOOTER_MODE,
                icon = Icons.Default.Gamepad,
                labelResId = R.string.shooter_mode_toggle,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.RADIAL_MENU,
                icon = Icons.Default.Settings,
                labelResId = R.string.radial_menu,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
        add(
            QuickMenuItem(
                id = QuickMenuAction.SYSTEM_MENU,
                icon = Icons.Default.Menu,
                labelResId = R.string.system_menu_title,
                accentColor = PluviaTheme.colors.accentPurple,
            )
        )
    }

    if (availableControllerActions != null) {
        if (isVisible) {
            Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                var showHud by remember { mutableStateOf(false) }
                val resumeFocus = remember { FocusRequester() }
                LaunchedEffect(externalOverlay) {
                    if (externalOverlay) resumeFocus.requestFocus()
                }
                Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.width(if (externalOverlay) 148.dp else 108.dp).verticalScroll(rememberScrollState())) {
                        if (externalOverlay) {
                            QuickMenuTabButton(
                                icon = Icons.Default.Gamepad,
                                labelResId = R.string.resume_game,
                                selected = false,
                                onSelected = onDismiss,
                                activateOnFocus = false,
                                modifier = Modifier.focusRequester(resumeFocus),
                            )
                        }
                        if (externalPerformanceHudAvailable) {
                            QuickMenuTabButton(
                                icon = Icons.Default.Gamepad,
                                labelResId = R.string.quick_menu_tab_controller,
                                selected = !showHud,
                                onSelected = { showHud = false },
                            )
                            QuickMenuTabButton(
                                icon = Icons.Default.QueryStats,
                                labelResId = R.string.quick_menu_hud_tab,
                                selected = showHud,
                                onSelected = { showHud = true },
                            )
                        }
                        QuickMenuExitButton(
                            labelResId = R.string.second_screen_exit_to_library,
                            enabled = exitEnabled,
                            onClick = { if (onItemSelected(QuickMenuAction.EXIT_GAME)) onDismiss() },
                        )
                    }
                    if (showHud && externalPerformanceHudAvailable) {
                        PerformanceHudQuickMenuTab(
                            isPerformanceHudEnabled = isPerformanceHudEnabled,
                            performanceHudConfig = performanceHudConfig,
                            fpsLimiterEnabled = fpsLimiterEnabled,
                            fpsLimiterTarget = fpsLimiterTarget,
                            fpsLimiterMax = fpsLimiterMax,
                            lsfgMultiplier = 1,
                            onTogglePerformanceHud = { onItemSelected(QuickMenuAction.PERFORMANCE_HUD) },
                            onPerformanceHudConfigChanged = onPerformanceHudConfigChanged,
                            onFpsLimiterEnabledChanged = onFpsLimiterEnabledChanged,
                            onFpsLimiterChanged = onFpsLimiterChanged,
                            scrollState = rememberScrollState(),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            showFpsLimiter = externalFpsLimiterAvailable,
                            fpsLimiterMin = externalFpsLimiterMin,
                            describeExternalFrameRate = true,
                            framegenMultiplier = externalFramegenMultiplier,
                            framegenOptions = externalFramegenOptions,
                            framegenPending = externalFramegenPending,
                            framegenFailed = externalFramegenFailed,
                            framegenCanChange = exitEnabled,
                            onFramegenMultiplier = onExternalFramegenMultiplier,
                        )
                    } else Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        var confirmRestart by remember { mutableStateOf(false) }
                        var touchpadHaptics by remember { mutableStateOf(PrefManager.touchpadMotionHaptics) }
                        val accentColor = MaterialTheme.colorScheme.primary
                        if (externalScalingMode != null) {
                            val scalingModes = listOf(
                                "center" to R.string.buran_scaler_center,
                                "fit" to R.string.gamescope_scaler_fit,
                                "fill" to R.string.gamescope_scaler_fill,
                                "stretch" to R.string.gamescope_scaler_stretch,
                            )
                            val modeIndex = scalingModes.indexOfFirst { it.first == externalScalingMode }.coerceAtLeast(0)
                            QuickMenuAdjustmentRow(
                                title = stringResource(R.string.gamescope_scaling_mode),
                                valueText = stringResource(scalingModes[modeIndex].second),
                                progress = modeIndex.toFloat() / scalingModes.lastIndex,
                                onDecrease = {
                                    scalingModes.getOrNull(modeIndex - 1)?.let { onExternalScalingChanged(it.first) }
                                },
                                onIncrease = {
                                    scalingModes.getOrNull(modeIndex + 1)?.let { onExternalScalingChanged(it.first) }
                                },
                                accentColor = accentColor,
                            )
                        }
                        QuickMenuToggleRow(
                            title = stringResource(R.string.settings_touchpad_scroll_haptics),
                            subtitle = stringResource(R.string.settings_touchpad_scroll_haptics_summary),
                            enabled = touchpadHaptics,
                            onToggle = {
                                touchpadHaptics = !touchpadHaptics
                                PrefManager.touchpadMotionHaptics = touchpadHaptics
                            },
                            accentColor = accentColor,
                        )
                        controllerItems.filter { it.id in availableControllerActions }.forEach { item ->
                            QuickMenuItemRow(item, isActive = item.id in activeToggleIds, onClick = {
                                if (onItemSelected(item.id)) onDismiss()
                            })
                        }
                        if (!externalPerformanceHudAvailable && QuickMenuAction.PERFORMANCE_HUD in availableControllerActions) {
                            QuickMenuToggleRow(
                                title = stringResource(R.string.second_screen_output_fps),
                                subtitle = stringResource(R.string.second_screen_output_fps_description),
                                enabled = isPerformanceHudEnabled,
                                onToggle = { onItemSelected(QuickMenuAction.PERFORMANCE_HUD) },
                                accentColor = accentColor,
                            )
                        }
                        if (externalMangoHudEnabled != null) {
                            QuickMenuToggleRow(
                                title = stringResource(R.string.second_screen_mangohud),
                                subtitle = stringResource(R.string.second_screen_mangohud_description),
                                enabled = externalMangoHudEnabled,
                                onToggle = { onItemSelected(QuickMenuAction.MANGO_HUD) },
                                accentColor = accentColor,
                            )
                        }
                        if (externalFpsLimiterAvailable && !externalPerformanceHudAvailable) {
                            QuickMenuToggleRow(
                                title = stringResource(R.string.performance_hud_fps_limiter),
                                subtitle = stringResource(R.string.performance_hud_fps_limiter_description, fpsLimiterMax),
                                enabled = fpsLimiterEnabled,
                                onToggle = { onFpsLimiterEnabledChanged(!fpsLimiterEnabled) },
                                accentColor = accentColor,
                            )
                            if (fpsLimiterEnabled) {
                                QuickMenuAdjustmentRow(
                                    title = stringResource(R.string.performance_hud_fps_limiter_target),
                                    valueText = stringResource(R.string.performance_hud_fps_limiter_value, fpsLimiterTarget),
                                    progress = fpsLimiterProgress(fpsLimiterTarget, fpsLimiterMax, externalFpsLimiterMin),
                                    onDecrease = { onFpsLimiterChanged(previousFpsLimiterValue(fpsLimiterTarget, fpsLimiterMax, externalFpsLimiterMin)) },
                                    onIncrease = { onFpsLimiterChanged(nextFpsLimiterValue(fpsLimiterTarget, fpsLimiterMax, externalFpsLimiterMin)) },
                                    accentColor = accentColor,
                                )
                            }
                        }
                        if (QuickMenuAction.CONTAINER_RESTART in availableControllerActions) {
                            if (confirmRestart) {
                                Text(stringResource(R.string.second_screen_restart_confirm))
                                Row {
                                    TextButton(onClick = { confirmRestart = false }) {
                                        Text(stringResource(R.string.cancel))
                                    }
                                    TextButton(onClick = {
                                        confirmRestart = false
                                        if (onItemSelected(QuickMenuAction.CONTAINER_RESTART)) onDismiss()
                                    }) { Text(stringResource(R.string.second_screen_restart_game)) }
                                }
                            } else {
                                QuickMenuItemRow(
                                    QuickMenuItem(
                                        id = QuickMenuAction.CONTAINER_RESTART,
                                        icon = Icons.Default.Refresh,
                                        labelResId = R.string.second_screen_restart_game,
                                        enabled = exitEnabled,
                                    ),
                                    onClick = { confirmRestart = true },
                                )
                            }
                        }
                        var showUnavailable by remember { mutableStateOf(false) }
                        TextButton(onClick = { showUnavailable = !showUnavailable }) {
                            Text(stringResource(R.string.second_screen_buran_unavailable))
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.rotate(if (showUnavailable) 180f else 0f),
                            )
                        }
                        if (showUnavailable) {
                            val hasExternalDisplay = rememberHasExternalDisplay()
                            Text(
                                text = stringResource(R.string.second_screen_buran_unavailable_details),
                                modifier = Modifier.padding(horizontal = 12.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            val unavailableActions = listOfNotNull(
                                R.string.performance_hud.takeUnless { externalPerformanceHudAvailable },
                                R.string.second_screen_mangohud.takeUnless { externalMangoHudEnabled != null },
                                R.string.keyboard.takeUnless { QuickMenuAction.KEYBOARD in availableControllerActions },
                                R.string.disable_mouse_input.takeUnless { QuickMenuAction.DISABLE_MOUSE in availableControllerActions },
                                R.string.touchscreen_mode.takeUnless { QuickMenuAction.TOUCHSCREEN_MODE in availableControllerActions },
                                R.string.second_screen_output_fps.takeUnless { QuickMenuAction.PERFORMANCE_HUD in availableControllerActions },
                                R.string.performance_hud_fps_limiter.takeUnless { externalFpsLimiterAvailable },
                                R.string.gamescope_scaling_mode.takeUnless { externalScalingMode != null },
                                R.string.controller_layouts.takeUnless { QuickMenuAction.CONTROLLER_LAYOUTS in availableControllerActions },
                                R.string.external_display_swap.takeIf { hasExternalDisplay },
                                R.string.second_screen_restart_game.takeUnless { QuickMenuAction.CONTAINER_RESTART in availableControllerActions },
                            )
                            if (unavailableActions.isNotEmpty()) {
                                Text(
                                    text = stringResource(
                                        R.string.second_screen_buran_missing_capabilities,
                                        unavailableActions.map { stringResource(it) }.joinToString(", "),
                                    ),
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Created here rather than plumbed through XServerScreen: that composable
    // sits at the dex verifier's register limit and any extra locals there
    // trip a VerifyError at class load (dex methods over 255 registers hit a
    // broken D8 codegen path).
    val inviteMenu = remember(container?.id) { SteamInviteState.createIfAvailable(container) }
    val containerSettings = remember(container?.id) { container?.let { InGameContainerSettings(it) } }
    val inGameAchievements = remember(container?.id) {
        container
            ?.takeIf {
                runCatching {
                    ContainerUtils.extractGameSourceFromContainerId(it.id) == GameSource.STEAM
                }.getOrDefault(false)
            }
            ?.let { InGameAchievements(it) }
    }

    val hasEffects = isGamescopeSession || renderer != null || glRenderer != null
    val effectsTitle = if (isGamescopeSession) R.string.gamescope_tab_title else R.string.screen_effects
    var selectedTab by rememberSaveable {
        mutableIntStateOf(
            if ((PrefManager.quickMenuLastTab == QuickMenuTab.LSFG && !isLsfgAvailable) ||
                (PrefManager.quickMenuLastTab == QuickMenuTab.INVITE && inviteMenu == null)
            )
                QuickMenuTab.HUD
            else PrefManager.quickMenuLastTab
        )
    }
    var lsfgFrameGenerationConfirmed by remember(container?.id) { mutableStateOf(false) }
    LaunchedEffect(isVisible, selectedTab, isLsfgAvailable, isGamescopeSession, container?.id) {
        val activeContainer = container
        if (!isLsfgAvailable || activeContainer == null || isGamescopeSession) {
            lsfgFrameGenerationConfirmed = false
            return@LaunchedEffect
        }
        while (
            isVisible &&
            selectedTab == QuickMenuTab.LSFG &&
            !lsfgFrameGenerationConfirmed
        ) {
            lsfgFrameGenerationConfirmed =
                LsfgVkManager.hasPresentedGeneratedFrame(activeContainer)
            if (!lsfgFrameGenerationConfirmed) delay(750)
        }
    }
    val hudScrollState = rememberScrollState()
    val effectsScrollState = rememberScrollState()
    val lsfgScrollState = rememberScrollState()
    val controllerScrollState = rememberScrollState()
    val hudItemFocusRequester = remember { FocusRequester() }
    val effectsItemFocusRequester = remember { FocusRequester() }
    val controllerItemFocusRequester = remember { FocusRequester() }
    val toolsItemFocusRequester = remember { FocusRequester() }
    val lsfgItemFocusRequester = remember { FocusRequester() }
    val inviteItemFocusRequester = remember { FocusRequester() }

    // The game's own "Invite friends" button reaches us as an engine callback the bionic host
    // captures. Open on the invite tab rather than drawing a separate panel, so controller focus
    // and back-to-dismiss behave like the rest of the menu.
    if (inviteMenu != null) {
        LaunchedEffect(inviteMenu) {
            while (true) {
                if (!isVisible && inviteMenu.consumeGameInviteRequest()) {
                    selectedTab = QuickMenuTab.INVITE
                    PrefManager.quickMenuLastTab = selectedTab
                    SteamInviteState.openedForGameRequest = true
                    onRequestOpen()
                }
                delay(1000)
            }
        }
    }

    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = isVisible

    LaunchedEffect(visibleState.currentState, visibleState.isIdle) {
        if (visibleState.isIdle) {
            onAnimationComplete(visibleState.currentState)
        }
    }

    BackHandler(enabled = isVisible) {
        if (fullScreen) onResumeGame() else onDismiss()
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (!fullScreen) {
            AnimatedVisibility(
                visible = isVisible,
                enter = fadeIn(animationSpec = motionSpec(tween(200))),
                exit = fadeOut(animationSpec = motionSpec(tween(150))),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        ),
                )
            }
        }

        AnimatedVisibility(
            visibleState = visibleState,
            enter = if (fullScreen) EnterTransition.None else slideInHorizontally(
                initialOffsetX = { fullWidth -> -fullWidth },
                animationSpec = motionSpec(tween(200)),
            ),
            exit = if (fullScreen) ExitTransition.None else slideOutHorizontally(
                targetOffsetX = { fullWidth -> -fullWidth },
                animationSpec = motionSpec(tween(150)),
            ),
            modifier = if (fullScreen) Modifier.fillMaxSize() else Modifier.align(Alignment.CenterStart),
        ) {
            Surface(
                modifier = if (fullScreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .width(adaptivePanelWidth(400.dp))
                        .fillMaxHeight()
                },
                shape = if (fullScreen) RoundedCornerShape(0.dp)
                    else RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = if (fullScreen) 0.dp else 2.dp,
                shadowElevation = if (fullScreen) 0.dp else 24.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                ) {
                    val compact = fullScreen && PluviaTheme.tokens.densityCompact
                    if (!fullScreen) QuickMenuHeader(onResumeGame = onResumeGame)

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 4.dp else 12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(108.dp)
                                .fillMaxHeight()
                                .focusGroup(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val tabScrollState = rememberScrollState()
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    // Always scrollable: fullScreen (second display) has even less
                                    // vertical room, and without scroll the middle tabs clip away.
                                    .verticalScroll(tabScrollState),
                                verticalArrangement = Arrangement.spacedBy(if (fullScreen) 6.dp else 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                QuickMenuTabButton(
                                    icon = Icons.Default.QueryStats,
                                    labelResId = R.string.quick_menu_hud_tab,
                                    selected = selectedTab == QuickMenuTab.HUD,
                                    onSelected = {
                                        selectedTab = QuickMenuTab.HUD
                                        PrefManager.quickMenuLastTab = selectedTab
                                    },
                                )
                                if (isLsfgAvailable) {
                                    QuickMenuTabButton(
                                        icon = Icons.Default.Speed,
                                        labelResId = R.string.lsfg_tab_title,
                                        selected = selectedTab == QuickMenuTab.LSFG,
                                        onSelected = {
                                            selectedTab = QuickMenuTab.LSFG
                                            PrefManager.quickMenuLastTab = selectedTab
                                        },
                                    )
                                }
                                if (inviteMenu != null) {
                                    QuickMenuTabButton(
                                        icon = Icons.Default.PersonAdd,
                                        labelResId = R.string.steam_invite_tab_title,
                                        selected = selectedTab == QuickMenuTab.INVITE,
                                        onSelected = {
                                            selectedTab = QuickMenuTab.INVITE
                                            PrefManager.quickMenuLastTab = selectedTab
                                        },
                                    )
                                }
                                if (hasEffects) {
                                    QuickMenuTabButton(
                                        icon = Icons.Default.AutoFixHigh,
                                        labelResId = effectsTitle,
                                        selected = selectedTab == QuickMenuTab.EFFECTS,
                                        onSelected = {
                                            selectedTab = QuickMenuTab.EFFECTS
                                            PrefManager.quickMenuLastTab = selectedTab
                                        },
                                    )
                                }
                                QuickMenuTabButton(
                                    icon = Icons.Default.Gamepad,
                                    labelResId = R.string.quick_menu_tab_controller,
                                    selected = selectedTab == QuickMenuTab.CONTROLLER,
                                    onSelected = {
                                        selectedTab = QuickMenuTab.CONTROLLER
                                        PrefManager.quickMenuLastTab = selectedTab
                                    },
                                )
                                QuickMenuTabButton(
                                    icon = Icons.Default.BarChart,
                                    labelResId = R.string.task_manager,
                                    selected = selectedTab == QuickMenuTab.TOOLS,
                                    onSelected = { selectedTab = QuickMenuTab.TOOLS },
                                )

                                if (inGameAchievements != null) {
                                    QuickMenuTabButton(
                                        icon = Icons.Default.EmojiEvents,
                                        labelResId = R.string.achievements,
                                        selected = false,
                                        onSelected = {
                                            inGameAchievements.open()
                                            if (!fullScreen) onDismiss()
                                        },
                                        activateOnFocus = false,
                                    )
                                }

                                if (containerSettings != null) QuickMenuTabButton(
                                    icon = Icons.Default.Tune,
                                    labelResId = R.string.quick_menu_container_settings,
                                    selected = false,
                                    onSelected = {
                                        containerSettings.open()
                                        if (!fullScreen) onDismiss()
                                    },
                                    activateOnFocus = false,
                                )

                                QuickMenuExitButton(
                                    onClick = {
                                        if (onItemSelected(QuickMenuAction.EXIT_GAME)) {
                                            onDismiss()
                                        }
                                    },
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxSize(),
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                            ) {
                                when (selectedTab) {
                                    QuickMenuTab.HUD -> {
                                        PerformanceHudQuickMenuTab(
                                            isPerformanceHudEnabled = isPerformanceHudEnabled,
                                            performanceHudConfig = performanceHudConfig,
                                            fpsLimiterEnabled = fpsLimiterEnabled,
                                            fpsLimiterTarget = fpsLimiterTarget,
                                            fpsLimiterMax = fpsLimiterMax,
                                            lsfgMultiplier = if (isLsfgAvailable) lsfgMultiplier else 0,
                                            onTogglePerformanceHud = {
                                                onItemSelected(QuickMenuAction.PERFORMANCE_HUD)
                                            },
                                            onPerformanceHudConfigChanged = onPerformanceHudConfigChanged,
                                            onFpsLimiterEnabledChanged = onFpsLimiterEnabledChanged,
                                            onFpsLimiterChanged = onFpsLimiterChanged,
                                            scrollState = hudScrollState,
                                            focusRequester = hudItemFocusRequester,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }

                                    QuickMenuTab.LSFG -> {
                                        LsfgQuickMenuTab(
                                            multiplier = lsfgMultiplier,
                                            flowScale = lsfgFlowScale,
                                            performanceMode = lsfgPerformanceMode,
                                            runtimeConfirmed = lsfgFrameGenerationConfirmed,
                                            gamescopeContainer = container.takeIf { isGamescopeSession },
                                            onMultiplierChanged = onLsfgMultiplierChanged,
                                            onFlowScaleChanged = onLsfgFlowScaleChanged,
                                            onPerformanceModeChanged = onLsfgPerformanceModeChanged,
                                            scrollState = lsfgScrollState,
                                            focusRequester = lsfgItemFocusRequester,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }

                                    QuickMenuTab.INVITE -> {
                                        if (inviteMenu != null) {
                                            SteamInviteQuickMenuTab(
                                                state = inviteMenu,
                                                focusRequester = inviteItemFocusRequester,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }

                                    QuickMenuTab.EFFECTS -> {
                                        if (isGamescopeSession) {
                                            GamescopeEffectsTab(
                                                container = container,
                                                scrollState = effectsScrollState,
                                                focusRequester = effectsItemFocusRequester,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else if (renderer != null) {
                                            ScreenEffectsTabContent(
                                                renderer = renderer,
                                                container = container,
                                                modifier = Modifier.fillMaxSize(),
                                                firstItemFocusRequester = effectsItemFocusRequester,
                                                scrollState = effectsScrollState,
                                            )
                                        } else if (glRenderer != null) {
                                            GLScreenEffectsTabContent(
                                                renderer = glRenderer,
                                                container = container,
                                                modifier = Modifier.fillMaxSize(),
                                                firstItemFocusRequester = effectsItemFocusRequester,
                                                scrollState = effectsScrollState,
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 8.dp, vertical = 16.dp),
                                                contentAlignment = Alignment.TopStart,
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.main_loading),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }

                                    QuickMenuTab.TOOLS -> {
                                        ToolsQuickMenuTab(
                                            container = container,
                                            processes = wineProcesses,
                                            isLoadingProcesses = isWineProcessesLoading,
                                            onEndProcess = onEndWineProcess,
                                            firstItemFocusRequester = toolsItemFocusRequester,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }

                                    else -> {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(controllerScrollState)
                                                .focusGroup(),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (fullScreen) {
                                                var touchpadHaptics by remember { mutableStateOf(PrefManager.touchpadMotionHaptics) }
                                                QuickMenuToggleRow(
                                                    title = stringResource(R.string.settings_touchpad_scroll_haptics),
                                                    subtitle = stringResource(R.string.settings_touchpad_scroll_haptics_summary),
                                                    enabled = touchpadHaptics,
                                                    onToggle = {
                                                        touchpadHaptics = !touchpadHaptics
                                                        PrefManager.touchpadMotionHaptics = touchpadHaptics
                                                    },
                                                    accentColor = MaterialTheme.colorScheme.primary,
                                                    focusRequester = controllerItemFocusRequester,
                                                )
                                            }
                                            controllerItems.forEachIndexed { index, item ->
                                                QuickMenuItemRow(
                                                    item = item,
                                                    isActive = item.id in activeToggleIds,
                                                    onClick = {
                                                        if (onItemSelected(item.id)) {
                                                            onDismiss()
                                                        }
                                                    },
                                                    focusRequester = if (index == 0 && !fullScreen) controllerItemFocusRequester else null,
                                                    secondaryIcon = if (item.id == QuickMenuAction.TOUCHSCREEN_MODE && isTouchscreenModeActive)
                                                        Icons.Default.Settings
                                                    else if (item.id == QuickMenuAction.SHOOTER_MODE && isShooterModeActive)
                                                        Icons.Default.Settings
                                                    else null,
                                                    secondaryContentDescriptionResId = if (item.id == QuickMenuAction.TOUCHSCREEN_MODE && isTouchscreenModeActive)
                                                        R.string.gesture_settings_title
                                                    else if (item.id == QuickMenuAction.SHOOTER_MODE && isShooterModeActive)
                                                        R.string.shooter_mode_settings_title
                                                    else null,
                                                    onSecondaryClick = if (item.id == QuickMenuAction.TOUCHSCREEN_MODE && isTouchscreenModeActive)
                                                        onTouchGestureSettingsClick
                                                    else if (item.id == QuickMenuAction.SHOOTER_MODE && isShooterModeActive)
                                                        onShooterModeSettingsClick
                                                    else null,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (containerSettings != null) {
        InGameContainerSettingsOverlay(
            state = containerSettings,
            renderer = renderer,
            glRenderer = glRenderer,
            onRestart = {
                if (onItemSelected(QuickMenuAction.CONTAINER_RESTART)) {
                    onDismiss()
                }
            },
            embedded = fullScreen,
        )
    }

    if (inGameAchievements != null) {
        InGameAchievementsOverlay(state = inGameAchievements)
    }

    LaunchedEffect(isVisible, selectedTab) {
        onToolsVisibilityChanged(isVisible && selectedTab == QuickMenuTab.TOOLS)
    }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            repeat(3) {
                try {
                    when (selectedTab) {
                        QuickMenuTab.HUD -> hudItemFocusRequester.requestFocus()
                        QuickMenuTab.LSFG -> lsfgItemFocusRequester.requestFocus()
                        QuickMenuTab.INVITE -> inviteItemFocusRequester.requestFocus()
                        QuickMenuTab.EFFECTS -> effectsItemFocusRequester.requestFocus()
                        QuickMenuTab.TOOLS -> toolsItemFocusRequester.requestFocus()
                        else -> controllerItemFocusRequester.requestFocus()
                    }
                    return@LaunchedEffect
                } catch (_: Exception) {
                    delay(80)
                }
            }
        }
    }
}

@Composable
private fun SteamInviteQuickMenuTab(
    state: SteamInviteState,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val accentColor = PluviaTheme.colors.accentPurple
    val scope = rememberCoroutineScope()

    // Keep polling while the tab is up: a friend joining our lobby is the only signal Steam
    // gives us that an invite was acted on, so the rows would otherwise go stale.
    LaunchedEffect(Unit) {
        state.refresh()
        while (true) {
            delay(3000)
            state.refreshQuietly()
        }
    }

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QuickMenuSectionHeader(
            title = when {
                state.isLoading -> stringResource(R.string.main_loading)
                state.hostUnavailable -> stringResource(R.string.steam_invite_unavailable)
                else -> stringResource(R.string.steam_invite_header, state.friends.size)
            },
            subtitle = state.lastError?.let { stringResource(it) },
        )

        state.friends.forEachIndexed { index, friend ->
            QuickMenuDetailRow(
                title = friend.name,
                subtitle = stringResource(
                    when {
                        friend.inOurLobby -> R.string.steam_invite_joined
                        friend.isJoinable -> R.string.steam_invite_joinable
                        friend.steamId in state.inviteSent -> R.string.steam_invite_sent
                        friend.isOnline -> R.string.steam_invite_online
                        else -> R.string.steam_invite_offline
                    },
                ),
                accentColor = accentColor,
                onActivate = {
                    scope.launch {
                        // Someone already in this game gets joined, not invited.
                        if (friend.isJoinable) state.join(friend) else state.invite(friend.steamId)
                    }
                },
                focusRequester = if (index == 0) focusRequester else null,
            )
        }
    }
}

@Composable
private fun ToolsQuickMenuTab(
    container: Container?,
    processes: List<ProcessInfo>,
    isLoadingProcesses: Boolean,
    onEndProcess: (ProcessInfo) -> Unit,
    firstItemFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val accentColor = PluviaTheme.colors.accentPurple

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QuickMenuSectionHeader(
            title = if (isLoadingProcesses) {
                stringResource(R.string.main_loading)
            } else {
                stringResource(R.string.tools_wine_processes_running_hint, processes.size)
            },
        )

        if (!isLoadingProcesses && processes.isEmpty()) {
            Text(
                text = stringResource(R.string.tools_wine_processes_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else {
            processes.forEachIndexed { index, process ->
                QuickMenuDetailRow(
                    title = process.name + if (process.wow64Process) " *32" else "",
                    subtitle = process.formattedMemoryUsage,
                    accentColor = accentColor,
                    onActivate = {
                        onEndProcess(process)
                    },
                    focusRequester = if (index == 0) firstItemFocusRequester else null,
                )
            }
        }

        if (container != null) {
            QuickMenuDisclosure(
                labelResId = R.string.settings_runtime_title,
                focusRequester = firstItemFocusRequester.takeIf { processes.isEmpty() },
            ) {
                QuickMenuRuntimeRow(container)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceHudQuickMenuTab(
    isPerformanceHudEnabled: Boolean,
    performanceHudConfig: PerformanceHudConfig,
    fpsLimiterEnabled: Boolean,
    fpsLimiterTarget: Int,
    fpsLimiterMax: Int,
    lsfgMultiplier: Int,
    onTogglePerformanceHud: () -> Unit,
    onPerformanceHudConfigChanged: (PerformanceHudConfig) -> Unit,
    onFpsLimiterEnabledChanged: (Boolean) -> Unit,
    onFpsLimiterChanged: (Int) -> Unit,
    scrollState: ScrollState,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    showFpsLimiter: Boolean = true,
    fpsLimiterMin: Int = 5,
    describeExternalFrameRate: Boolean = false,
    framegenMultiplier: Int = 1,
    framegenOptions: List<Int> = emptyList(),
    framegenPending: Boolean = false,
    framegenFailed: Boolean = false,
    framegenCanChange: Boolean = false,
    onFramegenMultiplier: (Int) -> Unit = {},
) {
    val accentColor = PluviaTheme.colors.accentPurple

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // ── FPS Limiter (topmost) ────────────────────────────────────────
        if (showFpsLimiter) {
            val limiterControlledByLsfg = lsfgMultiplier >= 2
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_fps_limiter),
                subtitle = if (limiterControlledByLsfg) {
                    stringResource(R.string.performance_hud_fps_limiter_lsfg_override)
                } else null,
                enabled = fpsLimiterEnabled && !limiterControlledByLsfg,
                onToggle = {
                    if (!limiterControlledByLsfg) onFpsLimiterEnabledChanged(!fpsLimiterEnabled)
                },
                accentColor = accentColor,
                focusRequester = focusRequester,
            )

            AnimatedVisibility(
                visible = fpsLimiterEnabled && !limiterControlledByLsfg,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column {
                    Spacer(modifier = Modifier.height(4.dp))
                    QuickMenuAdjustmentRow(
                        title = stringResource(R.string.performance_hud_fps_limiter_target),
                        valueText = stringResource(
                            R.string.performance_hud_fps_limiter_value,
                            fpsLimiterTarget,
                        ),
                        progress = fpsLimiterProgress(fpsLimiterTarget, fpsLimiterMax, fpsLimiterMin),
                        onDecrease = {
                            onFpsLimiterChanged(previousFpsLimiterValue(fpsLimiterTarget, fpsLimiterMax, fpsLimiterMin))
                        },
                        onIncrease = {
                            onFpsLimiterChanged(nextFpsLimiterValue(fpsLimiterTarget, fpsLimiterMax, fpsLimiterMin))
                        },
                        accentColor = accentColor,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }

        if (framegenOptions.isNotEmpty()) {
            QuickMenuSectionHeader(title = stringResource(R.string.buran_framegen))
            FlowRow(
                modifier = Modifier.padding(horizontal = 8.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                framegenOptions.forEach { multiplier ->
                    QuickMenuChoiceChip(
                        text = if (multiplier == 1) stringResource(R.string.buran_framegen_off) else "${multiplier}×",
                        selected = multiplier == framegenMultiplier,
                        accentColor = accentColor,
                        enabled = framegenCanChange && !framegenPending && !framegenFailed,
                        onClick = { onFramegenMultiplier(multiplier) },
                    )
                }
            }
            if (framegenPending || framegenFailed) {
                Text(
                    text = stringResource(
                        if (framegenFailed) R.string.buran_framegen_unavailable else R.string.buran_framegen_pending,
                    ),
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // ── Performance HUD ──────────────────────────────────────────────
        QuickMenuToggleRow(
            title = stringResource(R.string.performance_hud),
            enabled = isPerformanceHudEnabled,
            onToggle = onTogglePerformanceHud,
            accentColor = accentColor,
        )

        Spacer(modifier = Modifier.height(8.dp))

        QuickMenuSectionHeader(
            title = stringResource(R.string.performance_hud_presets),
        )

        FlowRow(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PerformanceHudPreset.values().forEach { preset ->
                QuickMenuChoiceChip(
                    text = stringResource(preset.labelResId),
                    selected = matchesPerformanceHudPreset(performanceHudConfig, preset),
                    accentColor = accentColor,
                    onClick = {
                        onPerformanceHudConfigChanged(applyPerformanceHudPreset(performanceHudConfig, preset))
                        if (!isPerformanceHudEnabled) {
                            onTogglePerformanceHud()
                        }
                    },
                    modifier = Modifier.width(56.dp),
                )
            }
        }

        QuickMenuDisclosure(labelResId = R.string.container_config_tab_advanced) {
            QuickMenuSectionHeader(
                title = stringResource(R.string.performance_hud_appearance),
            )

            Text(
                text = stringResource(R.string.performance_hud_size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )

            FlowRow(
                modifier = Modifier.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    PerformanceHudSize.SMALL to R.string.performance_hud_size_small,
                    PerformanceHudSize.MEDIUM to R.string.performance_hud_size_medium,
                    PerformanceHudSize.LARGE to R.string.performance_hud_size_large,
                ).forEach { (size, labelResId) ->
                    QuickMenuChoiceChip(
                        text = stringResource(labelResId),
                        selected = performanceHudConfig.size == size,
                        accentColor = accentColor,
                        onClick = {
                            onPerformanceHudConfigChanged(performanceHudConfig.copy(size = size))
                        },
                        modifier = Modifier.width(56.dp),
                    )
                }
            }

            QuickMenuAdjustmentRow(
                title = stringResource(R.string.performance_hud_background_opacity),
                valueText = stringResource(
                    R.string.performance_hud_percentage_value,
                    (performanceHudConfig.backgroundOpacity * 100f).roundToInt(),
                ),
                progress = normalizedProgress(performanceHudConfig.backgroundOpacity, 0f, 1f),
                onDecrease = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(
                            backgroundOpacity = (performanceHudConfig.backgroundOpacity - 0.05f).coerceIn(0f, 1f),
                        ),
                    )
                },
                onIncrease = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(
                            backgroundOpacity = (performanceHudConfig.backgroundOpacity + 0.05f).coerceIn(0f, 1f),
                        ),
                    )
                },
                accentColor = accentColor,
            )

            QuickMenuAdjustmentRow(
                title = stringResource(R.string.performance_hud_color_intensity),
                valueText = stringResource(
                    R.string.performance_hud_percentage_value,
                    (performanceHudConfig.colorIntensity * 100f).roundToInt(),
                ),
                progress = normalizedProgress(performanceHudConfig.colorIntensity, 0f, 1f),
                onDecrease = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(
                            colorIntensity = (performanceHudConfig.colorIntensity - 0.05f).coerceIn(0f, 1f),
                        ),
                    )
                },
                onIncrease = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(
                            colorIntensity = (performanceHudConfig.colorIntensity + 0.05f).coerceIn(0f, 1f),
                        ),
                    )
                },
                accentColor = accentColor,
            )

            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_text_outline),
                enabled = performanceHudConfig.showTextOutline,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showTextOutline = !performanceHudConfig.showTextOutline),
                    )
                },
                accentColor = accentColor,
            )

            Spacer(modifier = Modifier.height(8.dp))

            QuickMenuSectionHeader(
                title = stringResource(R.string.performance_hud_metrics),
            )

            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_frame_rate),
                subtitle = if (describeExternalFrameRate) stringResource(R.string.second_screen_hud_output_fps_description) else null,
                enabled = performanceHudConfig.showFrameRate,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showFrameRate = !performanceHudConfig.showFrameRate),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_frame_rate_graph),
                enabled = performanceHudConfig.showFrameRateGraph,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showFrameRateGraph = !performanceHudConfig.showFrameRateGraph),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_cpu_usage),
                enabled = performanceHudConfig.showCpuUsage,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showCpuUsage = !performanceHudConfig.showCpuUsage),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_cpu_usage_graph),
                enabled = performanceHudConfig.showCpuUsageGraph,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showCpuUsageGraph = !performanceHudConfig.showCpuUsageGraph),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_gpu_usage),
                enabled = performanceHudConfig.showGpuUsage,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showGpuUsage = !performanceHudConfig.showGpuUsage),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_gpu_usage_graph),
                enabled = performanceHudConfig.showGpuUsageGraph,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showGpuUsageGraph = !performanceHudConfig.showGpuUsageGraph),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_ram_usage),
                enabled = performanceHudConfig.showRamUsage,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showRamUsage = !performanceHudConfig.showRamUsage),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_battery_level),
                enabled = performanceHudConfig.showBatteryLevel,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showBatteryLevel = !performanceHudConfig.showBatteryLevel),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_low_battery_warning),
                enabled = performanceHudConfig.lowBatteryWarningEnabled,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(lowBatteryWarningEnabled = !performanceHudConfig.lowBatteryWarningEnabled),
                    )
                },
                accentColor = accentColor,
            )
            if (performanceHudConfig.lowBatteryWarningEnabled) {
                QuickMenuAdjustmentRow(
                    title = stringResource(R.string.performance_hud_low_battery_threshold),
                    valueText = stringResource(
                        R.string.performance_hud_percentage_value,
                        performanceHudConfig.lowBatteryThresholdPercent,
                    ),
                    progress = normalizedProgress(performanceHudConfig.lowBatteryThresholdPercent.toFloat(), 5f, 50f),
                    onDecrease = {
                        onPerformanceHudConfigChanged(
                            performanceHudConfig.copy(
                                lowBatteryThresholdPercent = (performanceHudConfig.lowBatteryThresholdPercent - 5).coerceAtLeast(5),
                            ),
                        )
                    },
                    onIncrease = {
                        onPerformanceHudConfigChanged(
                            performanceHudConfig.copy(
                                lowBatteryThresholdPercent = (performanceHudConfig.lowBatteryThresholdPercent + 5).coerceAtMost(50),
                            ),
                        )
                    },
                    accentColor = accentColor,
                )
            }
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_power_draw),
                enabled = performanceHudConfig.showPowerDraw,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showPowerDraw = !performanceHudConfig.showPowerDraw),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_runtime_left),
                enabled = performanceHudConfig.showBatteryRuntime,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showBatteryRuntime = !performanceHudConfig.showBatteryRuntime),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_battery_temperature),
                enabled = performanceHudConfig.showBatteryTemperature,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showBatteryTemperature = !performanceHudConfig.showBatteryTemperature),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_high_battery_temperature_warning),
                enabled = performanceHudConfig.highBatteryTemperatureWarningEnabled,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(
                            highBatteryTemperatureWarningEnabled =
                                !performanceHudConfig.highBatteryTemperatureWarningEnabled,
                        ),
                    )
                },
                accentColor = accentColor,
            )
            if (performanceHudConfig.highBatteryTemperatureWarningEnabled) {
                QuickMenuAdjustmentRow(
                    title = stringResource(R.string.performance_hud_high_battery_temperature_threshold),
                    valueText = stringResource(
                        R.string.performance_hud_temperature_value,
                        performanceHudConfig.highBatteryTemperatureThresholdC,
                    ),
                    progress = normalizedProgress(performanceHudConfig.highBatteryTemperatureThresholdC.toFloat(), 30f, 60f),
                    onDecrease = {
                        onPerformanceHudConfigChanged(
                            performanceHudConfig.copy(
                                highBatteryTemperatureThresholdC =
                                    (performanceHudConfig.highBatteryTemperatureThresholdC - 1).coerceAtLeast(30),
                            ),
                        )
                    },
                    onIncrease = {
                        onPerformanceHudConfigChanged(
                            performanceHudConfig.copy(
                                highBatteryTemperatureThresholdC =
                                    (performanceHudConfig.highBatteryTemperatureThresholdC + 1).coerceAtMost(60),
                            ),
                        )
                    },
                    accentColor = accentColor,
                )
            }
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_clock_time),
                enabled = performanceHudConfig.showClockTime,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showClockTime = !performanceHudConfig.showClockTime),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_cpu_temperature),
                enabled = performanceHudConfig.showCpuTemperature,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showCpuTemperature = !performanceHudConfig.showCpuTemperature),
                    )
                },
                accentColor = accentColor,
            )
            QuickMenuToggleRow(
                title = stringResource(R.string.performance_hud_gpu_temperature),
                enabled = performanceHudConfig.showGpuTemperature,
                onToggle = {
                    onPerformanceHudConfigChanged(
                        performanceHudConfig.copy(showGpuTemperature = !performanceHudConfig.showGpuTemperature),
                    )
                },
                accentColor = accentColor,
            )

        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun GamescopeEffectsTab(
    container: Container?,
    scrollState: ScrollState,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    if (container == null) return
    val context = LocalContext.current
    val accent = PluviaTheme.colors.accentPurple
    var featureMask by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            featureMask = GameNativeDrm.nativeDisplayInfo().substringAfter("features=0x", "")
                .substringBefore(';').toIntOrNull(16) ?: 0
            delay(1000)
        }
    }
    val filters = GamescopeScalingFilter.entries
        .filter { it.feature == null || GamescopeFeature.advertised(featureMask, it.feature) }
        .sortedBy { it == GamescopeScalingFilter.SGSR }
    val scalingModes = GamescopeScalingMode.entries
    val looks = GamescopeLook.entries
    val shaders = remember(context) {
        runCatching {
            val entries = JSONArray(File(context.filesDir, "reshade/all_shaders.json").readText())
            List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                entry.getString("path") to entry.getString("name")
            }
        }.getOrDefault(emptyList())
    }
    var filter by remember(container) {
        mutableStateOf(GamescopeScalingFilter.fromId(container.getExtra(GamescopeSettings.EXTRA_FILTER, ""))
            ?: GamescopeScalingFilter.LINEAR)
    }
    var scaling by remember(container) {
        mutableStateOf(GamescopeScalingMode.fromId(container.getExtra(GamescopeSettings.EXTRA_SCALER, ""))
            ?: GamescopeScalingMode.DEFAULT)
    }
    var sharpness by remember(container) {
        mutableIntStateOf(
            container.getExtra(GamescopeSettings.EXTRA_SHARPNESS, "").toIntOrNull()
                ?.coerceIn(0, GamescopeSettings.SHARPNESS_STEPS) ?: GamescopeSettings.SHARPNESS_DEFAULT,
        )
    }
    var look by remember(container) {
        mutableStateOf(GamescopeLook.fromId(container.getExtra(GamescopeSettings.EXTRA_LOOK, "")) ?: GamescopeLook.OFF)
    }
    var shader by remember(container) { mutableStateOf(container.getExtra(GamescopeSettings.EXTRA_RESHADE, "")) }

    fun save(key: String, value: String) {
        container.putExtra(key, value)
        container.saveData()
    }
    fun setScaling(index: Int) {
        scaling = scalingModes[index.coerceIn(scalingModes.indices)]
        GamescopeCommandQueue.setScaler(scaling)
        save(GamescopeSettings.EXTRA_SCALER, scaling.id)
    }
    fun setFilter(value: GamescopeScalingFilter) {
        filter = value
        GamescopeCommandQueue.setFilter(value)
        save(GamescopeSettings.EXTRA_FILTER, value.id)
    }
    fun setSharpness(value: Int) {
        sharpness = value.coerceIn(0, GamescopeSettings.SHARPNESS_STEPS)
        GamescopeCommandQueue.setSharpness(sharpness)
        save(GamescopeSettings.EXTRA_SHARPNESS, sharpness.toString())
    }

    Column(
        modifier = modifier.verticalScroll(scrollState).focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val modeIndex = scalingModes.indexOf(scaling).coerceAtLeast(0)
        QuickMenuAdjustmentRow(
            title = stringResource(R.string.gamescope_scaling_mode),
            valueText = stringResource(scaling.labelRes),
            progress = modeIndex.toFloat() / scalingModes.lastIndex,
            onDecrease = { setScaling(modeIndex - 1) },
            onIncrease = { setScaling(modeIndex + 1) },
            accentColor = accent,
            focusRequester = focusRequester,
        )
        SettingsListDropdown(
            title = { Text(stringResource(R.string.gamescope_scaling_filter)) },
            value = filters.indexOf(filter).coerceAtLeast(0),
            items = filters.map { stringResource(it.labelRes) },
            onItemSelected = { setFilter(filters[it]) },
        )
        if (filter in filters && filter.usesSharpness) {
            QuickMenuAdjustmentRow(
                title = stringResource(R.string.gamescope_scaling_sharpness),
                valueText = sharpness.toString(),
                progress = sharpness.toFloat() / GamescopeSettings.SHARPNESS_STEPS,
                onDecrease = { setSharpness(sharpness - 1) },
                onIncrease = { setSharpness(sharpness + 1) },
                accentColor = accent,
            )
        }
        QuickMenuChoiceChip(
            text = stringResource(R.string.gamescope_reset_default),
            selected = false,
            accentColor = accent,
            onClick = {
                setFilter(GamescopeScalingFilter.LINEAR)
                setSharpness(GamescopeSettings.SHARPNESS_DEFAULT)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
        if (GamescopeFeature.advertised(featureMask, GamescopeFeature.LOOK)) {
            SettingsListDropdown(
                title = { Text(stringResource(R.string.gamescope_look)) },
                value = looks.indexOf(look).coerceAtLeast(0),
                items = looks.map { stringResource(it.labelRes) },
                onItemSelected = { index ->
                    look = looks[index]
                    GamescopeCommandQueue.setLook(look)
                    save(GamescopeSettings.EXTRA_LOOK, look.id)
                },
            )
        }
        if (shaders.isNotEmpty()) {
            SettingsListDropdown(
                title = { Text(stringResource(R.string.gamescope_reshade)) },
                value = shaders.indexOfFirst { it.first == shader } + 1,
                items = listOf(stringResource(R.string.disabled)) + shaders.map { it.second },
                onItemSelected = { index ->
                    shader = shaders.getOrNull(index - 1)?.first.orEmpty()
                    if (shader.isEmpty()) GameNativeDrm.nativeReshadeDisable()
                    else GameNativeDrm.nativeReshadeSetEffect(shader)
                    save(GamescopeSettings.EXTRA_RESHADE, shader)
                },
            )
        }
    }
}

@Composable
private fun LsfgQuickMenuTab(
    multiplier: Int,
    flowScale: Float,
    performanceMode: Boolean,
    runtimeConfirmed: Boolean,
    gamescopeContainer: Container?,
    onMultiplierChanged: (Int) -> Unit,
    onFlowScaleChanged: (Float) -> Unit,
    onPerformanceModeChanged: (Boolean) -> Unit,
    scrollState: ScrollState,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val accentColor = PluviaTheme.colors.accentPurple
    val isEnabled = multiplier >= 2

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // ── Multiplier (Off / 2x / 3x / 4x) ───────────────────────────────
        QuickMenuSectionHeader(
            title = stringResource(R.string.lsfg_multiplier),
        )
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0, 2, 3, 4).forEach { value ->
                QuickMenuChoiceChip(
                    text = if (value == 0) "Off" else "${value}x",
                    selected = multiplier == value || (value == 0 && multiplier < 2),
                    accentColor = accentColor,
                    onClick = { onMultiplierChanged(value) },
                    modifier = Modifier.width(56.dp),
                    focusRequester = if (value == 0) focusRequester else null,
                )
            }
        }

        AnimatedVisibility(
            visible = isEnabled,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(modifier = Modifier.height(4.dp))

                if (gamescopeContainer == null) {
                    QuickMenuSectionHeader(
                        title = stringResource(
                            if (runtimeConfirmed) {
                                R.string.lsfg_runtime_confirmed
                            } else {
                                R.string.lsfg_runtime_waiting
                            },
                        ),
                    )

                } else {
                    val modes = listOf("mailbox", "fifo")
                    var mode by remember(gamescopeContainer.id) { mutableStateOf(LsfgVkManager.presentMode(gamescopeContainer)) }
                    SettingsListDropdown(
                        title = { Text(stringResource(R.string.gamescope_lsfg_present_mode)) },
                        value = modes.indexOf(mode),
                        items = listOf("Mailbox", "FIFO"),
                        onItemSelected = { index ->
                            mode = modes[index]
                            gamescopeContainer.putExtra(LsfgVkManager.EXTRA_PRESENT_MODE, mode)
                            gamescopeContainer.saveData()
                            LsfgQuickMenuHelper.applyDrmSettings(gamescopeContainer)
                        },
                    )
                }

                // ── Flow Scale ────────────────────────────────────────────
                QuickMenuAdjustmentRow(
                    title = stringResource(R.string.lsfg_flow_scale),
                    subtitle = stringResource(R.string.lsfg_flow_scale_desc),
                    valueText = String.format(java.util.Locale.US, "%.2f", flowScale),
                    progress = (flowScale - 0.25f) / 0.75f, // 0.25..1.0 → 0..1
                    onDecrease = {
                        val next = (flowScale - 0.05f).coerceIn(0.25f, 1.0f)
                        onFlowScaleChanged(String.format(java.util.Locale.US, "%.2f", next).toFloat())
                    },
                    onIncrease = {
                        val next = (flowScale + 0.05f).coerceIn(0.25f, 1.0f)
                        onFlowScaleChanged(String.format(java.util.Locale.US, "%.2f", next).toFloat())
                    },
                    accentColor = accentColor,
                )

                Spacer(modifier = Modifier.height(4.dp))

                // ── Performance Mode ──────────────────────────────────────
                QuickMenuToggleRow(
                    title = stringResource(R.string.lsfg_performance_mode),
                    subtitle = stringResource(R.string.lsfg_performance_mode_desc),
                    enabled = performanceMode,
                    onToggle = { onPerformanceModeChanged(!performanceMode) },
                    accentColor = accentColor,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun QuickMenuSectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Compact runtime honesty row shown above the quick-menu tabs while a game is
 * running: Wine/Proton, graphics driver, DXVK wrapper and container variant.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickMenuRuntimeRow(container: Container) {
    val wineValue = container.wineVersion.ifBlank { container.containerVariant }
    val driverValue = container.graphicsDriver
    val directX = directXSummary(container.dxWrapper, container.dxWrapperConfig)
    val variantValue = container.containerVariant

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = if (PluviaTheme.tokens.densityCompact) 4.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QuickMenuRuntimePill(
            label = stringResource(R.string.game_runtime_wine_proton),
            value = wineValue,
        )
        QuickMenuRuntimePill(
            label = stringResource(R.string.game_runtime_driver),
            value = driverValue,
        )
        QuickMenuRuntimePill(
            label = stringResource(R.string.game_runtime_directx),
            value = directX,
        )
        QuickMenuRuntimePill(
            label = stringResource(R.string.container_variant),
            value = variantValue,
        )
    }
}

@Composable
private fun QuickMenuRuntimePill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value.ifBlank { stringResource(R.string.quick_menu_unknown) },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickMenuHeader(onResumeGame: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.quick_menu_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = onResumeGame,
            modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.resume_game))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun QuickMenuDisclosure(
    labelResId: Int,
    focusRequester: FocusRequester? = null,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(
        onClick = { expanded = !expanded },
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .heightIn(min = 48.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
    ) {
        Text(stringResource(labelResId))
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp).size(20.dp),
        )
    }
    if (expanded) content()
}

@Composable
private fun QuickMenuTabButton(
    icon: ImageVector,
    labelResId: Int,
    selected: Boolean,
    onSelected: () -> Unit,
    activateOnFocus: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(PluviaTheme.tokens.cornerMd)
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(
                when {
                    selected -> colors.secondaryContainer
                    isFocused -> colors.surfaceContainerHigh
                    else -> Color.Transparent
                },
            )
            .focusRing(interactionSource, shape)
            .onFocusChanged {
                if (activateOnFocus && it.isFocused && !selected) onSelected()
            }
            .selectable(
                selected = selected,
                role = if (activateOnFocus) Role.Tab else Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onSelected,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(18.dp))
        Text(
            text = stringResource(labelResId),
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun QuickMenuExitButton(
    labelResId: Int = R.string.exit_game,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(PluviaTheme.tokens.cornerMd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (isFocused) colors.errorContainer else Color.Transparent)
            .focusRing(interactionSource, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val foreground = when {
            !enabled -> colors.onSurfaceVariant
            isFocused -> colors.onErrorContainer
            else -> colors.error
        }
        Icon(
            Icons.AutoMirrored.Filled.ExitToApp,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringResource(labelResId),
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
        )
    }
}

@Composable
private fun QuickMenuChoiceChip(
    text: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .height(44.dp)
            .then(
                if (isFocused) {
                    Modifier.border(
                        width = 2.dp,
                        color = accentColor.copy(alpha = 0.7f),
                        shape = shape,
                    )
                } else {
                    Modifier.border(
                        width = 1.dp,
                        color = if (selected) accentColor.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        shape = shape,
                    )
                }
            )
            .clip(shape)
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.18f)
                    isFocused -> accentColor.copy(alpha = 0.12f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                },
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .selectable(
                selected = selected,
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected || isFocused) accentColor else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun QuickMenuAdjustmentRow(
    title: String,
    valueText: String,
    progress: Float,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    subtitle: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    var isAdjustmentLocked by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                if (isFocused) {
                    Brush.horizontalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.16f),
                            accentColor.copy(alpha = 0.08f),
                        ),
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.10f),
                        ),
                    )
                },
            )
            .then(
                if (isFocused && !isAdjustmentLocked) {
                    Modifier.border(
                        width = 2.dp,
                        color = accentColor.copy(alpha = 0.7f),
                        shape = shape,
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged {
                if (!it.isFocused) {
                    isAdjustmentLocked = false
                }
            }
            .focusable(interactionSource = interactionSource)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && isFocused) {
                    when {
                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_A -> {
                            isAdjustmentLocked = !isAdjustmentLocked
                            true
                        }

                        isAdjustmentLocked && keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_B -> {
                            isAdjustmentLocked = false
                            true
                        }

                        isAdjustmentLocked && keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onDecrease()
                            true
                        }

                        isAdjustmentLocked && keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onIncrease()
                            true
                        }

                        else -> false
                    }
                } else {
                    false
                }
            }
            .selectable(
                selected = isFocused,
                interactionSource = interactionSource,
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isFocused) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isAdjustmentLocked) {
                    Text(
                        text = "●",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                    )
                }
            }
        }

        if (subtitle != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuickMenuAdjustmentButton(
                text = "-",
                rowIsFocused = isFocused,
                isAdjustmentLocked = isAdjustmentLocked,
                accentColor = accentColor,
                onClick = onDecrease,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = accentColor,
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDecrease,
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onIncrease,
                            ),
                    )
                }
            }

            QuickMenuAdjustmentButton(
                text = "+",
                rowIsFocused = isFocused,
                isAdjustmentLocked = isAdjustmentLocked,
                accentColor = accentColor,
                onClick = onIncrease,
            )
        }
    }
}

@Composable
private fun QuickMenuAdjustmentButton(
    text: String,
    rowIsFocused: Boolean,
    isAdjustmentLocked: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(44.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isAdjustmentLocked) {
                    accentColor.copy(alpha = 0.25f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (rowIsFocused) 0.32f else 0.45f)
                },
            )
            .border(
                width = if (isAdjustmentLocked) 2.dp else 1.dp,
                color = if (isAdjustmentLocked) {
                    accentColor.copy(alpha = 0.9f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (isAdjustmentLocked) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QuickMenuToggleRow(
    title: String,
    enabled: Boolean,
    onToggle: () -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    focusRequester: FocusRequester? = null,
    canToggle: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isFocused) {
                    Brush.horizontalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.16f),
                            accentColor.copy(alpha = 0.08f),
                        ),
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.10f),
                        ),
                    )
                },
            )
            .then(
                if (isFocused) {
                    Modifier.border(
                        width = 2.dp,
                        color = accentColor.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(14.dp),
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .selectable(
                selected = isFocused,
                enabled = canToggle,
                interactionSource = interactionSource,
                indication = null,
                onClick = onToggle,
            )
            .focusable(enabled = canToggle, interactionSource = interactionSource)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        QuickMenuSwitch(
            enabled = enabled,
            accentColor = accentColor,
        )
    }
}

@Composable
private fun QuickMenuSwitch(
    enabled: Boolean,
    accentColor: Color,
) {
    Box(
        modifier = Modifier
            .width(56.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (enabled) accentColor else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            )
            .border(
                width = 1.dp,
                color = if (enabled) accentColor.copy(alpha = 0.8f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(999.dp),
            )
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .align(if (enabled) Alignment.CenterEnd else Alignment.CenterStart)
                .background(Color.White, CircleShape),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickMenuDetailRow(
    title: String,
    subtitle: String,
    accentColor: Color,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(shape)
            .background(
                if (isFocused) {
                    Brush.horizontalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.14f),
                            accentColor.copy(alpha = 0.06f),
                        ),
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.10f),
                        ),
                    )
                },
            )
            .then(
                if (isFocused) {
                    Modifier.border(
                        width = 2.dp,
                        color = accentColor.copy(alpha = 0.8f),
                        shape = shape,
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .focusable(interactionSource = interactionSource)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && isFocused) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_BUTTON_A,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER -> {
                            onActivate()
                            true
                        }

                        else -> false
                    }
                } else {
                    false
                }
            }
            .selectable(
                selected = isFocused,
                interactionSource = interactionSource,
                indication = null,
                onClick = onActivate,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isFocused) accentColor else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(iterations = Int.MAX_VALUE),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFocused) accentColor.copy(alpha = 0.92f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickMenuItemRow(
    item: QuickMenuItem,
    isActive: Boolean = false,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    secondaryIcon: ImageVector? = null,
    secondaryContentDescriptionResId: Int? = null,
    onSecondaryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isEnabled = item.enabled

    val accentColor = if (item.accentColor != Color.Unspecified) {
        item.accentColor
    } else {
        MaterialTheme.colorScheme.primary
    }

    val disabledAlpha = 0.4f
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (isFocused && isEnabled) {
                    Modifier.background(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.15f),
                                accentColor.copy(alpha = 0.05f),
                            ),
                        ),
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (isEnabled) {
                    Modifier.focusRing(interactionSource, shape, width = PluviaTheme.tokens.focusRingWidth)
                } else {
                    Modifier
                }
            )
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .selectable(
                selected = isFocused,
                enabled = isEnabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .focusable(
                enabled = isEnabled,
                interactionSource = interactionSource,
            )
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .then(
                    if (isActive) {
                        Modifier.border(BorderStroke(2.dp, accentColor), CircleShape)
                    } else Modifier
                )
                .clip(CircleShape)
                .background(
                    when {
                        !isEnabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        isFocused || isActive -> accentColor.copy(alpha = 0.2f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = when {
                    !isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
                    isFocused || isActive -> accentColor
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp),
            )
        }

        Text(
            text = stringResource(item.labelResId),
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                !isEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
                isFocused -> accentColor
                else -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )

        if (secondaryIcon != null && onSecondaryClick != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .clickable(role = Role.Button, onClick = onSecondaryClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = secondaryIcon,
                    contentDescription = stringResource(
                        secondaryContentDescriptionResId ?: R.string.gesture_settings_title,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun Preview_QuickMenu() {
    PluviaTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            QuickMenu(
                isVisible = true,
                onDismiss = {},
                onItemSelected = { false },
                hasPhysicalController = false,
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun Preview_QuickMenu_WithController() {
    PluviaTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            QuickMenu(
                isVisible = true,
                onDismiss = {},
                onItemSelected = { false },
                hasPhysicalController = true,
            )
        }
    }
}
