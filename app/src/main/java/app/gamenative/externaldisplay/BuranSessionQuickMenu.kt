package app.gamenative.externaldisplay

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.gamenative.ui.component.QuickMenu
import app.gamenative.ui.component.QuickMenuAction
import app.gamenative.ui.component.dialog.GameControllerLayouts

@Composable
internal fun BuranSessionQuickMenu(
    channel: BuranCompanionControls,
    onDismiss: () -> Unit,
    onKeyboard: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    upperScreen: Boolean = false,
) {
    val appId = channel.appId
    val canEditController = appId.isNotBlank() && channel.supports("physicalController")
    var controllerEditor by remember(channel) { mutableStateOf<Int?>(null) }
    if (controllerEditor != null && canEditController) {
        Box(modifier) {
            GameControllerLayouts(
                appId = appId,
                gameName = channel.gameName,
                onDismiss = { controllerEditor = null },
                layoutsOnly = controllerEditor == QuickMenuAction.CONTROLLER_LAYOUTS,
                embedded = true,
                supportsRadialMenu = false,
                onSaved = { profile ->
                    channel.updatePhysicalControllerProfile(profile)
                    controllerEditor = null
                },
            )
        }
        return
    }
    val actions = remember(channel, channel.hudOnLowerScreen, onKeyboard != null, canEditController) {
        buildSet {
            if (canEditController) {
                add(QuickMenuAction.CONTROLLER_LAYOUTS)
                add(QuickMenuAction.EDIT_PHYSICAL_CONTROLLER)
            }
            if (onKeyboard != null && "keyboard" in channel.capabilities) add(QuickMenuAction.KEYBOARD)
            if ("disableMouse" in channel.capabilities) add(QuickMenuAction.DISABLE_MOUSE)
            if ("touchscreenMode" in channel.capabilities) add(QuickMenuAction.TOUCHSCREEN_MODE)
            if (channel.supportsPerformanceHud || (!channel.hudOnLowerScreen && "outputFps" in channel.capabilities)) {
                add(QuickMenuAction.PERFORMANCE_HUD)
            }
            if ("restart" in channel.capabilities) add(QuickMenuAction.CONTAINER_RESTART)
        }
    }
    QuickMenu(
        isVisible = true,
        onDismiss = onDismiss,
        onItemSelected = { action ->
            when (action) {
                QuickMenuAction.EXIT_GAME -> {
                    channel.stop()
                    onDismiss()
                }
                QuickMenuAction.KEYBOARD -> onKeyboard?.invoke()
                QuickMenuAction.CONTROLLER_LAYOUTS, QuickMenuAction.EDIT_PHYSICAL_CONTROLLER -> {
                    controllerEditor = action
                }
                QuickMenuAction.DISABLE_MOUSE -> channel.toggleMouse()
                QuickMenuAction.TOUCHSCREEN_MODE -> channel.toggleTouchscreen()
                QuickMenuAction.PERFORMANCE_HUD -> channel.togglePerformanceHud()
                QuickMenuAction.MANGO_HUD -> channel.toggleMangoHud()
                QuickMenuAction.CONTAINER_RESTART -> {
                    channel.restart()
                    onDismiss()
                }
            }
            false
        },
        fullScreen = true,
        modifier = modifier,
        externalOverlay = upperScreen,
        availableControllerActions = actions,
        hasPhysicalController = canEditController,
        exitEnabled = !channel.stopping,
        activeToggleIds = buildSet {
            if (channel.mouseDisabled) add(QuickMenuAction.DISABLE_MOUSE)
            if (channel.touchscreen) add(QuickMenuAction.TOUCHSCREEN_MODE)
        },
        isPerformanceHudEnabled = channel.performanceHudEnabled,
        performanceHudConfig = channel.performanceHudConfig,
        onPerformanceHudConfigChanged = channel::changePerformanceHudConfig,
        externalPerformanceHudAvailable = channel.supportsPerformanceHud,
        externalMangoHudEnabled = channel.mangoHudEnabled.takeIf { channel.mangoHudAvailable && !channel.hudOnLowerScreen },
        externalFramegenMultiplier = channel.framegenMultiplier,
        externalFramegenOptions = channel.framegenMultipliers,
        externalFramegenPending = channel.framegenPending,
        externalFramegenFailed = channel.framegenFailed,
        onExternalFramegenMultiplier = channel::requestFramegenMultiplier,
        externalScalingMode = channel.scalingMode.takeIf { channel.supports("scaling") },
        onExternalScalingChanged = channel::setScaling,
        externalFpsLimiterAvailable = "fpsLimit" in channel.capabilities,
        externalFpsLimiterMin = 15,
        fpsLimiterEnabled = channel.fpsLimiterEnabled,
        fpsLimiterTarget = channel.fpsTarget,
        fpsLimiterMax = 120,
        onFpsLimiterEnabledChanged = channel::setFpsLimiter,
        onFpsLimiterChanged = channel::changeFpsTarget,
    )
}
