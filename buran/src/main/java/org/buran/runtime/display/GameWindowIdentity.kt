package org.buran.runtime.display

import java.io.File
import java.io.IOException

internal class GameWindowIdentity(executable: String, gameRoot: File?, launcherTargets: List<String>) {
    private val launchName = executable.substringAfterLast('/').substringAfterLast('\\').lowercase()
    private val root = gameRoot?.let(::canonical)
    private val childNames = launcherTargets.take(32).mapNotNull { relative ->
        if (relative.split('/').any { it.isEmpty() || it == "." || it == ".." || ':' in it || '\\' in it }) {
            return@mapNotNull null
        }
        root?.resolve(relative)?.let(::gameExecutable)?.name?.lowercase()
    }.toSet()

    fun matches(classes: List<String>, workingDirectory: () -> File?): Boolean {
        val names = classes.map { it.lowercase() }
        if (names.any { it == launchName || it in childNames }) return true
        if (root == null) return false
        val candidates = classes.filter { isCandidateName(it.lowercase()) }
        if (candidates.isEmpty()) return false
        val directory = workingDirectory()?.let(::canonical) ?: return false
        if (!directory.toPath().startsWith(root.toPath())) return false
        return candidates.any { gameExecutable(directory.resolve(it)) != null }
    }

    private fun gameExecutable(file: File): File? {
        val root = root ?: return null
        val target = canonical(file) ?: return null
        if (!target.toPath().startsWith(root.toPath()) || !isCandidateName(target.name.lowercase())) return null
        if (root.toPath().relativize(target.toPath()).any { segment ->
            val name = segment.toString().lowercase()
            name.startsWith('.') || name in excludedDirectories
        }) return null
        return target.takeIf(File::isFile)
    }

    private fun canonical(file: File): File? = try {
        file.canonicalFile
    } catch (_: IOException) {
        null
    }

    private fun isCandidateName(name: String): Boolean =
        name.endsWith(".exe") && name.none { it.isISOControl() || it in "<>:\"/\\|?*" } &&
            !name.startsWith("vcredist") && !name.startsWith("vc_redist") && name !in excludedNames

    private companion object {
        val excludedDirectories = setOf(
            "_commonredist", "commonredist", "redist", "redistributables", "directx", "vcredist", "support"
        )
        val excludedNames = setOf(
            "setup.exe", "install.exe", "uninstall.exe", "dxsetup.exe", "explorer.exe",
            "services.exe", "winedevice.exe", "wineboot.exe", "wineserver.exe"
        )
    }
}
