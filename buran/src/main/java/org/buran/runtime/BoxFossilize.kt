package org.buran.runtime

import android.content.Context
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object BoxFossilize {
    private const val assets = "box-fossilize"
    private const val layer = "libVkLayer_fossilize.so"
    private const val replayer = "fossilize-replay"
    private const val manifest = "VkLayer_fossilize.json"
    private const val maxBytes = 200L * 1024 * 1024

    fun prepare(context: Context, state: File, guestHome: String, environment: MutableMap<String, String>) {
        try {
            if (!context.assets.list(assets).orEmpty().toSet().containsAll(listOf(layer, replayer, manifest))) {
                Log.w("BuranShaderCache", "Box64 Fossilize assets are not packaged")
                return
            }
            val root = state.canonicalFile.resolve("fossilize")
            check(root == root.canonicalFile)
            val tools = childDirectory(root, "tools")
            val records = childDirectory(root, "records")
            childDirectory(root, "mesa")
            for (name in listOf(layer, replayer, manifest)) {
                val staged = Files.createTempFile(tools.toPath(), ".fossilize-", ".tmp").toFile()
                try {
                    context.assets.open("$assets/$name").use { input ->
                        staged.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (name == replayer) check(staged.setExecutable(true, true))
                    Files.move(staged.toPath(), tools.resolve(name).toPath(), REPLACE_EXISTING)
                } finally {
                    staged.delete()
                }
            }
            val retained = retainRecordings(records)
            val session = Files.createTempDirectory(records.toPath(), "session-").fileName.toString()
            val guest = "$guestHome/fossilize"
            environment["BURAN_FOSSILIZE_ROOT"] = guest
            environment["BURAN_FOSSILIZE_SESSION"] = "$guest/records/$session"
            retained.firstOrNull()?.let { archive ->
                environment["BURAN_FOSSILIZE_REPLAY"] = "$guest/records/${archive.relativeTo(records).invariantSeparatorsPath}"
            }
        } catch (error: Exception) {
            Log.w("BuranShaderCache", "Could not prepare Box64 Fossilize", error)
        }
    }

    private fun childDirectory(root: File, name: String): File = root.resolve(name).also {
        check(it == it.canonicalFile)
        Files.createDirectories(it.toPath())
    }

    private fun retainRecordings(records: File): List<File> {
        var remaining = maxBytes
        return records.listFiles().orEmpty().filter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            .sortedByDescending(File::lastModified).flatMap { session ->
                session.listFiles().orEmpty().filter { file ->
                    Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.extension == "foz"
                }.filter { file ->
                    val size = file.length()
                    if (size <= 16 || size > remaining) {
                        file.delete()
                        false
                    } else {
                        remaining -= size
                        true
                    }
                }.also { if (session.list().isNullOrEmpty()) session.delete() }
            }
    }
}
