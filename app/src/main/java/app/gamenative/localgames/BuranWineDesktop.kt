package app.gamenative.localgames

import com.winlator.core.WineRegistryEditor
import java.io.File

internal const val BURAN_SCREEN_SIZE = "buranScreenSize"
internal fun buranScreenSize(value: String?): String {
    val dimensions = value.orEmpty().trim().lowercase().split('x', limit = 3)
    val width = dimensions.getOrNull(0)?.toIntOrNull()
    val height = dimensions.getOrNull(1)?.toIntOrNull()
    return if (dimensions.size == 2 && width != null && height != null && width in 320..4096 && height in 200..4096) {
        "${width}x$height"
    } else "1280x720"
}

/** Let Wine create one desktop for installers, launchers and the game in this prefix. */
internal fun configureBuranWineDesktop(prefix: File, enabled: Boolean, size: String?) {
    val userRegistry = prefix.resolve("user.reg")
    if (!userRegistry.isFile) return
    WineRegistryEditor(userRegistry).use { registry ->
        val explorer = "Software\\Wine\\Explorer"
        val desktops = "$explorer\\Desktops"
        val name = "Buran"
        if (enabled) {
            registry.setCreateKeyIfNotExist(true)
            registry.setStringValue(desktops, name, buranScreenSize(size))
            registry.setStringValue(explorer, "Desktop", name)
        } else if (registry.getStringValue(explorer, "Desktop") == name) {
            registry.removeValue(explorer, "Desktop")
            registry.removeValue(desktops, name)
        }
    }
}
