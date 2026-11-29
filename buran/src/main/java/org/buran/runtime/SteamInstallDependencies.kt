package org.buran.runtime

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

internal class SteamInstallDependencies private constructor(
    private val steps: List<Step>,
    private val registry: List<Registry>,
) {
    private data class Registry(val key: String, val name: String, val type: String, val value: String) {
        fun arguments(gameDirectory: String, is64Bit: Boolean): List<String> = listOf("reg", "add", key) +
            (if (name == "(Default)") listOf("/ve") else listOf("/v", name)) +
            listOf("/t", type, "/d", installPath(value, gameDirectory), "/f") +
            listOfNotNull(registryViews(key, is64Bit).first())
    }

    data class Step(
        val file: File,
        val args: List<String>,
        val key: String,
        val valueName: String,
        val minimum: Int,
    ) {
        fun wineArguments(windowsPath: String, gameDirectory: String): List<String> {
            val arguments = args.map { arg ->
                val property = arg.indexOf('=')
                if (property < 0) installPath(arg, gameDirectory)
                else arg.take(property + 1) + installPath(arg.drop(property + 1), gameDirectory)
            }
            return when (file.extension.lowercase()) {
                "msi" -> listOf("msiexec", "/i", windowsPath) + arguments
                "bat" -> listOf("cmd", "/d", "/c", windowsPath, "quiet")
                else -> listOf(windowsPath) + arguments
            }
        }
    }

    val isEmpty: Boolean get() = steps.isEmpty() && registry.isEmpty()

    fun runBionic(
        game: File, output: File, onInstalling: () -> Unit,
        verifiedInstalled: (File) -> Boolean = { false },
        command: (File, List<String>, File, Long) -> Int,
    ) {
        val gameDirectory = "Z:" + game.path.replace('/', '\\')
        for (entry in registry) {
            val status = command(game, entry.arguments(gameDirectory, is64Bit = true), output, 30)
            check(status == 0) { "Не удалось применить настройки реестра Steam: ${entry.key}" }
        }
        for (step in steps) {
            val directory = checkNotNull(step.file.parentFile)
            val views = registryViews(step.key, is64Bit = true)
            fun registry(view: String?, vararg args: String) =
                command(directory, listOf("reg") + args + listOfNotNull(view), output, 30)
            // Wine's reg does not always honour /reg:32, so also query the redirected key directly.
            val keys = buildList {
                add(step.key)
                if (step.key.startsWith("HKLM\\Software\\", ignoreCase = true)) {
                    add("HKLM\\Software\\Wow6432Node\\" + step.key.substring("HKLM\\Software\\".length))
                }
            }
            fun markerPresent() = keys.any { key ->
                (views + listOf<String?>(null)).any { view ->
                    registry(view, "query", key, "/v", step.valueName) == 0 &&
                        (DWORD.find(output.readText())?.groupValues?.get(1)?.toLongOrNull(16) ?: 0) >= step.minimum
                }
            }
            if (markerPresent() || verifiedInstalled(step.file)) {
                android.util.Log.d("BuranSteamDeps", "Already installed for this prefix: ${step.file.name}")
                continue
            }
            android.util.Log.i("BuranSteamDeps", "Installing local dependency: ${step.file.name}")
            onInstalling()
            val status = command(directory, step.wineArguments("Z:" + step.file.path.replace('/', '\\'), gameDirectory), output, 180)
            if (status == 0) {
                if (!markerPresent()) {
                    check(registry(views.first(), "add", step.key, "/v", step.valueName, "/t", "REG_DWORD", "/d",
                        step.minimum.toString(), "/f") == 0) { "Не удалось сохранить результат установки ${step.file.name}" }
                }
                android.util.Log.i("BuranSteamDeps", "Installed for this prefix: ${step.file.name}")
            } else {
                android.util.Log.w("BuranSteamDeps", "${step.file.name} exited with $status; will retry next launch")
                if (status < 0) error("Истекло время установки ${step.file.name}")
            }
        }
    }

    fun writeBoxPlan(output: File, gameDirectory: String, is64Bit: Boolean, windowsPath: (File) -> String) {
        output.bufferedWriter().use { stream ->
            for (entry in registry) {
                val args = entry.arguments(gameDirectory, is64Bit)
                (listOf("registry", args.size.toString()) + args).forEach { stream.appendLine(it) }
            }
            for (step in steps) {
                val path = windowsPath(step.file)
                val directory = path.removePrefix("Z:").substringBeforeLast('\\').replace('\\', '/')
                val args = step.wineArguments(path, gameDirectory)
                val views = registryViews(step.key, is64Bit).joinToString(" ") { it ?: "default" }
                (listOf("installer", step.key, step.valueName, step.minimum.toString(), views, directory, args.size.toString()) + args).forEach {
                    stream.appendLine(it)
                }
            }
        }
    }

    fun legacyShaderLibraries(prefix: File, bits: Int): List<String> =
        steps.filter { it.file.name.equals("dxsetup.exe", true) }
            .flatMap { LegacyShaderLibraries.install(it.file.parentFile, prefix, bits) }.distinct()

    fun usesDirectory(directory: File): Boolean =
        steps.any { it.file.toPath().startsWith(directory.toPath()) }

    companion object {
        private const val MAX_PLAN_BYTES = 2 * 1024 * 1024
        private val DWORD = Regex("""REG_DWORD\s+0x([0-9a-f]+)""", RegexOption.IGNORE_CASE)

        internal fun registryViews(key: String, is64Bit: Boolean): List<String?> = when {
            !is64Bit -> listOf(null)
            key.split('\\').any { it.equals("Wow6432Node", ignoreCase = true) } -> listOf("/reg:64")
            else -> listOf("/reg:32", "/reg:64")
        }

        private fun installPath(value: String, gameDirectory: String): String =
            if (value.startsWith("A:", ignoreCase = true) &&
                (value.length == 2 || value[2] == '/' || value[2] == '\\')
            ) gameDirectory + value.drop(2).replace('/', '\\') else value

        /** Derives the plan from the installed files through the Buran native helper. */
        fun resolve(context: Context, game: File, bits: Int, scripts: List<String>, language: String?): SteamInstallDependencies? {
            val binary = File(context.applicationInfo.nativeLibraryDir, "libburan.so")
            if (!binary.isFile) return null
            val text = try {
                val output = File.createTempFile("steam-plan-", ".txt", context.cacheDir)
                try {
                    if (Thread.interrupted()) throw InterruptedException()
                    val process = ProcessBuilder(
                        listOf(binary.path, "game-dependencies", game.path,
                            language?.takeUnless(String::isBlank) ?: "english", bits.toString()) + scripts,
                    ).redirectOutput(output).redirectError(File("/dev/null")).start()
                    try {
                        // A file lets Stop/Restart interrupt the timed wait even if the helper stops writing.
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
                        while (!process.waitFor(25, TimeUnit.MILLISECONDS)) {
                            if (output.length() > MAX_PLAN_BYTES || System.nanoTime() - deadline >= 0) return null
                        }
                        if (process.exitValue() != 0 || output.length() > MAX_PLAN_BYTES) return null
                        val bytes = output.inputStream().use { input ->
                            val buffer = ByteArray(8192)
                            val data = ByteArrayOutputStream()
                            while (data.size() <= MAX_PLAN_BYTES) {
                                val count = input.read(buffer, 0, minOf(buffer.size, MAX_PLAN_BYTES + 1 - data.size()))
                                if (count < 0) break
                                data.write(buffer, 0, count)
                            }
                            data.toByteArray()
                        }
                        if (bytes.size > MAX_PLAN_BYTES) return null
                        val plan = bytes.decodeToString(throwOnInvalidSequence = true)
                        if (!plan.endsWith("END\n")) return null
                        plan.removeSuffix("END\n")
                    } finally {
                        if (process.isAlive) process.destroyForcibly()
                    }
                } finally {
                    output.delete()
                }
            } catch (error: InterruptedException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("BuranDeps", "Could not resolve game dependencies", error)
                null
            } ?: return null
            val root = runCatching { game.canonicalFile.toPath() }.getOrNull() ?: return null
            val shared = runCatching {
                root.parent?.resolve("Steamworks Shared")?.toFile()?.canonicalFile?.takeIf {
                    it.parentFile?.toPath() == root.parent && it.isDirectory
                }
            }.getOrNull()
            val steps = mutableListOf<Step>()
            val registry = mutableListOf<Registry>()
            for (line in text.lineSequence()) {
                val fields = line.split('\t')
                when (fields.firstOrNull()) {
                    "S" -> {
                        if (fields.size < 6) continue
                        val file = runCatching { File(fields[1]).canonicalFile }.getOrNull() ?: continue
                        val inside = file.toPath().startsWith(root) ||
                            shared?.let { file.toPath().startsWith(it.toPath()) } == true
                        val arguments = fields.drop(6)
                        val minimum = fields[4].toIntOrNull() ?: continue
                        if (!inside || !file.isFile || fields[5].toIntOrNull() != arguments.size ||
                            fields[2].isEmpty() || fields[3].isEmpty() ||
                            listOf(fields[2], fields[3]).any { value -> value.any(Char::isISOControl) }
                        ) continue
                        steps += Step(file, arguments, fields[2], fields[3], minimum)
                    }
                    "R" -> {
                        if (fields.size != 5 || fields[3] !in setOf("REG_SZ", "REG_DWORD") ||
                            !fields[1].startsWith("HKLM\\") && !fields[1].startsWith("HKCU\\") ||
                            fields[2].isEmpty() || fields.drop(1).any { value -> value.any(Char::isISOControl) }
                        ) continue
                        registry += Registry(fields[1], fields[2], fields[3], fields[4])
                    }
                }
            }
            steps.take(64).forEach {
                android.util.Log.d("BuranDeps", "plan ${it.file.name} marker=${it.key} /v ${it.valueName} min=${it.minimum}")
            }
            return SteamInstallDependencies(steps.take(64), registry.take(128)).takeUnless { it.isEmpty }
        }
    }
}
