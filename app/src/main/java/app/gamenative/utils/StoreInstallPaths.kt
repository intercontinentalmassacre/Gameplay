package app.gamenative.utils

import java.io.File
import java.nio.file.Files

internal object StoreInstallPaths {
    fun folderName(title: String, disallowed: Regex): String =
        title.replace(disallowed, "").trim().ifEmpty {
            "game_" + java.util.UUID.nameUUIDFromBytes(title.toByteArray())
        }

    /** Only Steam allows nested install names. No child of the configured root may be a redirect. */
    fun checkedDirectory(path: String, roots: List<String>, allowNested: Boolean = false): File {
        val dir = File(path).toPath()
        require(dir.isAbsolute && dir.normalize() == dir) { "Invalid game directory: $dir" }
        for (root in roots) {
            if (root.isBlank()) continue
            val base = File(root).toPath().normalize()
            if (!base.isAbsolute || dir == base || !dir.startsWith(base)) continue
            if (!allowNested && dir.parent != base) continue
            var current = base
            for (part in base.relativize(dir)) {
                current = current.resolve(part)
                require(!Files.isSymbolicLink(current)) { "Game directory contains a symbolic link: $current" }
            }
            return dir.toFile()
        }
        throw IllegalArgumentException("Game directory is outside the configured libraries: $dir")
    }
}
