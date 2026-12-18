package org.buran.runtime.files

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Wine prefixes can contain links to shared saves, game installs and even the filesystem root. */
fun File.deleteTreeNoFollow(): Boolean {
    val root = toPath()
    if (root.fileName == null || name.isBlank() || name == "." || name == "..") return false
    return try {
        if (Files.notExists(root, NOFOLLOW_LINKS)) return true
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
