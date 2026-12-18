package org.buran.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import org.buran.runtime.files.deleteTreeNoFollow

/** Called under .wine-install.lock. Keep a working payload until the staged rename succeeds. */
internal class WineRuntimeInstall(private val root: File) {
    private val backup = root.resolveSibling("wine-runtime.previous")

    fun recover() {
        if (!Files.exists(backup.toPath(), NOFOLLOW_LINKS)) return
        if (!Files.exists(root.toPath(), NOFOLLOW_LINKS)) {
            check(backup.renameTo(root)) { "Failed to restore Wine runtime" }
        } else {
            check(backup.deleteTreeNoFollow()) { "Failed to remove old Wine runtime" }
        }
    }

    fun publish(stage: File) {
        require(stage.parentFile == root.parentFile && stage != root && stage != backup)
        require(Files.isDirectory(stage.toPath(), NOFOLLOW_LINKS))
        check(!Files.exists(backup.toPath(), NOFOLLOW_LINKS))
        val previous = Files.exists(root.toPath(), NOFOLLOW_LINKS)
        if (previous) check(root.renameTo(backup)) { "Failed to back up Wine runtime" }
        if (!stage.renameTo(root)) {
            recover()
            error("Failed to install Wine runtime")
        }
        // Interrupted cleanup is retried on the next launch.
        if (previous) backup.deleteTreeNoFollow()
    }
}
