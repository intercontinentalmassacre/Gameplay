package app.gamenative.localgames

import android.os.Bundle
import app.gamenative.PrefManager
import com.winlator.container.Container
import com.winlator.inputcontrols.Binding
import com.winlator.inputcontrols.ControlsProfile
import com.winlator.inputcontrols.InputControlsManager
import com.winlator.winhandler.WinHandler.PreferredInputApi

internal const val BURAN_PHYSICAL_CONTROLLER = "buran.physicalController"
internal const val BURAN_CONTROLLER_INPUT = "buran.controllerInput"

internal fun buranControllerInput(container: Container?): Bundle {
    val api = container?.let { PreferredInputApi.entries.getOrNull(it.inputType) } ?: when {
        PrefManager.xinputEnabled && PrefManager.dinputEnabled -> PreferredInputApi.BOTH
        PrefManager.xinputEnabled -> PreferredInputApi.XINPUT
        PrefManager.dinputEnabled -> PreferredInputApi.DINPUT
        else -> PreferredInputApi.AUTO
    }
    return Bundle().apply {
        putString("api", api.name)
        putInt("dinputMapper", container?.dinputMapperType?.toInt() ?: PrefManager.dinputMapperType)
        putString("vibrationMode", container?.let {
            PrefManager.normalizeVibrationModeInput(it.getExtra("vibrationMode", "controller"))
        } ?: PrefManager.vibrationMode)
        putInt("vibrationIntensity", (container?.let {
            it.getExtra("vibrationIntensity", "100").toIntOrNull() ?: 100
        } ?: PrefManager.vibrationIntensity).coerceIn(0, 100))
        putBoolean("disableMouseInput", container?.isDisableMouseInput ?: PrefManager.disableMouseInput)
        container?.let { putBoolean("touchscreenMode", it.isTouchscreenMode) }
    }
}

internal fun buranControllerProfile(manager: InputControlsManager, container: Container?): ControlsProfile? {
    val profileId = container?.getExtra("profileId", "0")?.toIntOrNull() ?: 0
    return manager.getProfile(profileId) ?: manager.getProfile(0) ?: manager.getProfiles(false).let {
        it.getOrNull(2) ?: it.firstOrNull()
    }
}

internal fun buranControllerBindings(profile: ControlsProfile?): Bundle? {
    val controllers = profile?.controllers?.takeIf { it.isNotEmpty() } ?: return null
    return Bundle().apply {
        putFloat("cursorSpeed", profile.cursorSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f)
        for (controller in controllers) {
            putBundle(controller.id, Bundle().apply {
                for (mapping in controller.controllerBindings) {
                    val binding = mapping.binding
                    val evdev = (binding.keycode.id.toInt() and 0xff) - 8
                    val target = when {
                        binding != Binding.KEY_TILDE && binding.name.startsWith("KEY_") && evdev > 0 -> "KEY:$evdev"
                        else -> binding.name
                    }
                    putString(mapping.keyCodeForAxis.toString(), target)
                }
            })
        }
    }
}
