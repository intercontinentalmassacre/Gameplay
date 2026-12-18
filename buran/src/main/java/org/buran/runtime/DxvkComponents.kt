package org.buran.runtime

import android.content.Context
import android.os.Bundle
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object DxvkComponents {
    const val EXTRA = "buranGraphics"
    private val names = setOf("d3d8.dll", "d3d9.dll", "d3d10core.dll", "d3d11.dll", "dxgi.dll")
    private val vkd3d = setOf("d3d12.dll", "d3d12core.dll")
    private val required = setOf("d3d11.dll", "dxgi.dll")
    private val settings = setOf("DXVK_ASYNC", "DXVK_GPLASYNCCACHE", "DXVK_STATE_CACHE", "DXVK_CONFIG",
        "DXVK_FEATURE_LEVEL", "DXVK_FRAME_RATE")

    fun environment(graphics: Bundle?): Map<String, String> {
        val bundle = graphics?.getBundle("dxvkEnvironment") ?: return emptyMap()
        return settings.mapNotNull { name ->
            bundle.getString(name)?.takeUnless { '\u0000' in it }?.let { name to it }
        }.toMap()
    }

    class Installed internal constructor(internal val x64: Map<String, File>, internal val x86: Map<String, File>) {
        fun files(bits: Int): Map<String, File> {
            val files = if (bits == 64) x64 else x86
            if (!files.keys.containsAll(required)) return emptyMap()
            return if (files.keys.containsAll(vkd3d)) files else files - vkd3d
        }
    }

    fun resolve(context: Context, graphics: Bundle?): Installed? {
        val entries = graphics?.getStringArrayList("dxvkFiles") ?: return null
        require(entries.size <= (names.size + vkd3d.size) * 2) { "Неверный состав пакета DXVK" }
        val roots = listOf(context.filesDir.resolve("contents/DXVK"),
            context.buranFilesDir.resolve("dxvk-selected")).map { it.canonicalFile.toPath() }
        val vkd3dRoot = context.filesDir.resolve("contents/VKD3D").canonicalFile.toPath()
        val x64 = linkedMapOf<String, File>()
        val x86 = linkedMapOf<String, File>()
        for (entry in entries) {
            val target = entry.substringBefore('=')
            val name = target.substringAfter('/')
            require('=' in entry && (name in names || name in vkd3d)) { "Неверный файл пакета DXVK" }
            val source = File(entry.substringAfter('=')).canonicalFile
            val allowed = if (name in vkd3d) source.toPath().startsWith(vkd3dRoot)
                else roots.any { source.toPath().startsWith(it) }
            require(allowed && source.isFile) { "Пакет DXVK недоступен" }
            when (target.substringBefore('/')) {
                "system32" -> if (isWindowsDll(source, 0x8664, 0x20b)) x64.putUnique(name, source)
                "syswow64" -> if (isWindowsDll(source, 0x014c, 0x10b)) x86.putUnique(name, source)
            }
        }
        return Installed(x64, x86)
    }

    private fun MutableMap<String, File>.putUnique(name: String, source: File) {
        require(put(name, source) == null) { "Повторяющийся файл DXVK: $name" }
    }

    private fun isWindowsDll(source: File, machine: Int, magic: Int): Boolean =
        RandomAccessFile(source, "r").use { file ->
            if (file.length() < 90 || file.readUnsignedShort() != 0x4d5a) return@use false
            file.seek(0x3c)
            val pe = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()))
            if (pe !in 64..(file.length() - 26)) return@use false
            file.seek(pe)
            if (file.readInt() != 0x50450000 || file.readUnsignedShort() !=
                (java.lang.Short.reverseBytes(machine.toShort()).toInt() and 0xffff)
            ) return@use false
            file.seek(pe + 22)
            val characteristics = file.readUnsignedByte() or (file.readUnsignedByte() shl 8)
            val optionalMagic = file.readUnsignedByte() or (file.readUnsignedByte() shl 8)
            characteristics and 0x2000 != 0 && optionalMagic == magic
        }

    data class Prepared(val hasNativeDxvk: Boolean, val overrides: String)

    fun prepareWow64(prefix: File, installed: Installed?): Prepared {
        fun usableFiles(bits: Int): Map<String, File> {
            val files = installed?.files(bits).orEmpty()
            return if ("d3d9.dll" in files) files else files - "d3d8.dll"
        }
        val x64 = usableFiles(64)
        val x86 = usableFiles(32)
        if (x64.isEmpty() && x86.isEmpty()) return Prepared(false, overrides(emptySet()))

        val windows = prefix.resolve("drive_c/windows").canonicalFile
        val system32 = windows.resolve("system32").canonicalFile
        val syswow64 = windows.resolve("syswow64").canonicalFile
        require(listOf(system32, syswow64).all { it.parentFile == windows && it.isDirectory } &&
            system32 != syswow64) { "Каталог DLL Wine недоступен" }

        val nativeOnly = x64.keys intersect x86.keys
        val nativeWithFallback = (x64.keys + x86.keys - nativeOnly).filterTo(mutableSetOf()) { name ->
            val otherDirectory = if (name in x64) syswow64 else system32
            canFallBackToBuiltin(otherDirectory.resolve(name))
        }
        // D3D11 and DXGI need to come from the same implementation.
        if (!(nativeOnly + nativeWithFallback).containsAll(required)) {
            nativeWithFallback.removeAll(required + "d3d10core.dll")
        }
        if ("d3d9.dll" !in nativeOnly && "d3d9.dll" !in nativeWithFallback) {
            nativeWithFallback.remove("d3d8.dll")
        }
        if (!(nativeOnly + nativeWithFallback).containsAll(vkd3d + required)) {
            nativeWithFallback.removeAll(vkd3d)
        }
        val native = nativeOnly + nativeWithFallback
        copyInstalled(x64.filterKeys { it in native }, system32)
        copyInstalled(x86.filterKeys { it in native }, syswow64)
        return Prepared(native.isNotEmpty(), overrides(nativeOnly, nativeWithFallback))
    }

    private fun canFallBackToBuiltin(file: File): Boolean {
        if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) return true
        // A persistent prefix might contain a native DLL from a previous DXVK selection.
        if (!file.isFile) return false
        return RandomAccessFile(file, "r").use { input ->
            val signature = ByteArray(21)
            if (input.length() < 64 + signature.size) return@use false
            input.seek(64)
            input.readFully(signature)
            signature.decodeToString().substringBefore('\u0000') in setOf("Wine builtin DLL", "Wine placeholder DLL")
        }
    }

    fun copyInstalled(files: Map<String, File>, directory: File) {
        for ((name, source) in files) {
            val staged = Files.createTempFile(directory.toPath(), ".dxvk-", ".tmp")
            try {
                Files.copy(source.toPath(), staged, REPLACE_EXISTING)
                Files.move(staged, directory.resolve(name).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(staged)
            }
        }
    }

    fun overrides(nativeFiles: Set<String>, nativeWithFallback: Set<String> = emptySet()): String {
        val native = nativeFiles.joinToString(",") { it.removeSuffix(".dll") }
        val fallback = nativeWithFallback.joinToString(",") { it.removeSuffix(".dll") }
        val builtin = (names - nativeFiles - nativeWithFallback).joinToString(",") { it.removeSuffix(".dll") }
        return listOfNotNull(native.takeIf(String::isNotEmpty)?.plus("=n"),
            fallback.takeIf(String::isNotEmpty)?.plus("=n,b"),
            builtin.takeIf(String::isNotEmpty)?.plus("=b")).joinToString(";")
    }

    fun source(context: Context): File {
        val payload = context.assets.open("dxvk/payload.id").bufferedReader().use { it.readText().trim() }
        check(payload.matches(Regex("[0-9a-f]{64}"))) { "Неверный идентификатор комплекта DXVK" }
        val directory = context.buranFilesDir.resolve("dxvk-runtime/$payload").apply { mkdirs() }
        install(context, directory)
        return directory
    }

    fun install(context: Context, drive: File) {
        for (name in listOf("d3d11.dll", "dxgi.dll")) {
            val destination = drive.resolve(name).toPath()
            if (Files.exists(destination, NOFOLLOW_LINKS)) continue

            val staged = Files.createTempFile(drive.toPath(), ".dxvk-", ".tmp")
            try {
                context.assets.open("dxvk/$name").use { input ->
                    Files.newOutputStream(staged).use { output -> input.copyTo(output) }
                }
                try {
                    // Publish the complete file atomically while preserving any existing entry.
                    Files.createLink(destination, staged)
                } catch (_: FileAlreadyExistsException) {
                    // Another install completed first.
                }
            } finally {
                Files.deleteIfExists(staged)
            }
        }
    }
}
