package org.buran.runtime

internal object BuranControllerInput {
    const val EXTRA = "buran.controllerInput"

    fun controllerMode(api: String?, mapper: Int): String? = when {
        api != "DINPUT" -> null
        mapper == 1 -> "generic"
        mapper == 2 -> "xinput"
        else -> null
    }

    fun sdlEnvironment(api: String?): Map<String, String> {
        if (api == null) return emptyMap()
        val (xinput, directInput) = when (api) {
            "AUTO", "XINPUT" -> "1" to "0"
            "DINPUT" -> "0" to "1"
            "BOTH" -> "1" to "1"
            else -> return emptyMap()
        }
        return mapOf(
            "SDL_XINPUT_ENABLED" to xinput,
            "SDL_DIRECTINPUT_ENABLED" to directInput,
            "SDL_JOYSTICK_HIDAPI" to xinput,
            "SDL_JOYSTICK_WGI" to "0",
            "SDL_JOYSTICK_RAWINPUT" to "0",
            "SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS" to "1",
            "SDL_HINT_FORCE_RAISEWINDOW" to "0",
            "SDL_ALLOW_TOPMOST" to "0",
            "SDL_MOUSE_FOCUS_CLICKTHROUGH" to "1",
        )
    }
}
