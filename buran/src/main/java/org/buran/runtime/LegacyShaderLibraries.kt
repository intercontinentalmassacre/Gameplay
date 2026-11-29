package org.buran.runtime

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.FileTime
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

/** DXSETUP can keep Wine's same-version D3DX builtins, which lack legacy HLSL assembly. */
internal object LegacyShaderLibraries {
    private val cabinet = Regex("""[a-z]{3}[0-9]{4}_(d3dx9_[0-9]{2}|d3dcompiler_[0-9]{2})_(x86|x64)\.cab""", RegexOption.IGNORE_CASE)

    fun install(redist: File, prefix: File, bits: Int): List<String> {
        val arch = if (bits == 32) "x86" else "x64"
        val windows = prefix.resolve("drive_c/windows")
        val directory = windows.resolve(if (bits == 32) "syswow64" else "system32").canonicalFile
        check(directory.toPath().startsWith(prefix.canonicalFile.toPath()))
        return redist.listFiles().orEmpty().mapNotNull { cab ->
            val match = cabinet.matchEntire(cab.name) ?: return@mapNotNull null
            if (!match.groupValues[2].equals(arch, true) || !cab.isFile ||
                cab.canonicalFile.parentFile != redist.canonicalFile) return@mapNotNull null
            val name = match.groupValues[1].lowercase()
            val dll = directory.resolve("$name.dll")
            if (Files.isSymbolicLink(dll.toPath()) || !dll.isFile || dll.lastModified() != cab.lastModified()) {
                extract(cab, dll)
            }
            name
        }
    }

    private fun extract(cab: File, dll: File) {
        val archive = Archive.readNew()
        try {
            Archive.readSupportFormatCab(archive)
            Archive.readOpenFileName(archive, cab.path.toByteArray(), 65536L)
            while (true) {
                val entry = try { Archive.readNextHeader(archive) } catch (e: ArchiveException) {
                    if (e.code == Archive.ERRNO_EOF) break else throw e
                }
                if (entry == 0L) break
                if (!ArchiveEntry.pathname(entry)?.decodeToString().equals(dll.name, true)) continue
                val size = ArchiveEntry.size(entry)
                check(size in 1..32L * 1024 * 1024 && ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG)
                val temp = Files.createTempFile(dll.parentFile.toPath(), ".dxredist-", ".dll")
                try {
                    FileChannel.open(temp, WRITE).use { channel ->
                        val buffer = ByteBuffer.allocateDirect(65536)
                        while (channel.position() < size) {
                            buffer.clear()
                            Archive.readData(archive, buffer)
                            check(buffer.position() > 0 && channel.position() + buffer.position() <= size)
                            buffer.flip()
                            while (buffer.hasRemaining()) channel.write(buffer)
                        }
                    }
                    Files.setLastModifiedTime(temp, FileTime.fromMillis(cab.lastModified()))
                    Files.move(temp, dll.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(temp)
                }
                return
            }
            error("Missing ${dll.name} in ${cab.name}")
        } finally {
            Archive.readFree(archive)
        }
    }
}
