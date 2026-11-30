package org.buran.runtime.display

import android.content.Context
import android.os.SystemClock
import android.system.Os
import org.buran.runtime.buranFilesDir
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Starts the packaged Gamescope on the BNL loader instead of PRoot.
 *
 * The host shim redirects `/tmp` into a private directory, so the X11 socket
 * lands in the same shared `/tmp` that the Wine guest sees. Everything below the
 * compositor (Wine, Box64) keeps using the existing launch path.
 */
internal object NativeGamescopeRuntime {
    private class Session(
        val process: Process,
        val directory: File,
        val sharedTmp: File,
        val authority: File,
    )

    private val sessions = ConcurrentHashMap<Process, Session>()

    fun owns(process: Process): Boolean = sessions.containsKey(process)

    private fun log(context: Context) = context.buranFilesDir.resolve("gamescope-native.txt")

    fun start(context: Context, waylandDir: File, displayName: String, guestSize: GuestScreenSize): Process {
        require(Regex("wayland-[0-9]+").matches(displayName)) { "Некорректное имя Wayland-сокета" }
        check(waylandDir.resolve(displayName).exists()) { "Wayland-сокет Android не готов" }
        val root = GamescopeGuestInstall.rootfs(context)
        val native = File(context.applicationInfo.nativeLibraryDir)
        val loader = native.resolve("libbnl_ld.so")
        val launcher = native.resolve("libbnl_launcher.so")
        val shim = native.resolve("libbnl_gamescope.so")
        check(listOf(loader, launcher, shim).all(File::isFile)) { "В APK нет компонентов BNL" }
        val gamescope = listOf(native.resolve("libgamescope-bnl.so"), root.resolve("usr/local/bin/gamescope"))
            .firstOrNull(File::isFile) ?: error("Gamescope не найден в APK или rootfs")

        val sharedTmp = X11Connection.sharedTmp(context)
        check(sharedTmp.isDirectory || sharedTmp.mkdirs()) { "Не удалось подготовить каталог X11" }
        val directory = Files.createTempDirectory(sharedTmp.toPath(), "bnl-gamescope-").toFile()
        var process: Process? = null
        try {
            Os.chmod(directory.path, 0b111000000)
            stageXwayland(directory, root, native)
            val authority = directory.resolve("Xauthority").apply { writeBytes(ByteArray(0)) }
            Os.chmod(authority.path, 0b110000000)
            val icd = directory.resolve("freedreno_icd.json").apply {
                writeText(
                    "{\"ICD\":{\"api_version\":\"1.4.0\",\"library_path\":\"" +
                        root.resolve("usr/lib/libvulkan_freedreno.so").path +
                        "\"},\"file_format_version\":\"1.0.0\"}",
                )
            }
            val libraries = "${directory.path}:${root.path}/usr/lib"
            val command = mutableListOf(
                loader.path, "--library-path", libraries, "--inhibit-cache", gamescope.path,
                "--backend", "wayland", "--expose-wayland",
                "-f", "-W", "1280", "-H", "720",
                "-w", guestSize.width.toString(), "-h", guestSize.height.toString(), "--",
                // The placeholder child must be exec'd directly: it is a bionic binary.
                "/system/bin/sh", "-c", "while :; do sleep 3600; done",
            )
            process = ProcessBuilder(command).directory(directory).apply {
                environment().clear()
                environment()["HOME"] = directory.path
                environment()["PATH"] = "/system/bin:/usr/bin"
                environment()["TMPDIR"] = directory.path
                environment()["XDG_RUNTIME_DIR"] = waylandDir.path
                environment()["WAYLAND_DISPLAY"] = displayName
                environment()["DISPLAY"] = ":0"
                environment()["WLR_XWAYLAND"] = directory.resolve("xwayland").path
                environment()["XKB_CONFIG_ROOT"] = root.resolve("usr/share/X11/xkb").path
                environment()["VK_ICD_FILENAMES"] = icd.path
                environment()["WLR_RENDERER"] = "pixman"
                environment()["WLR_RENDER_DRM_DEVICE"] = "/dev/dri/renderD128"
                environment()["LANG"] = "C"
                environment()["LD_PRELOAD"] = shim.path
                // /tmp maps to <display root>/tmp, which is exactly sharedTmp.
                environment()["BNL_SHM_DIR"] = requireNotNull(sharedTmp.parentFile).path
                environment()["BNL_SESSION"] = directory.path
                environment()["BNL_NO_REAPER"] = "1"
                environment()["BNL_TRACE"] = "1"
                environment()["BNL_XWAYLAND_PRELOAD"] = shim.path
                environment()["BNL_LAUNCH_LOADER"] = loader.path
                environment()["BNL_LAUNCH_LIBS"] = libraries
                environment()["BNL_LAUNCH_PRELOAD"] = shim.path
                environment()["BNL_XWAYLAND_BIN"] = directory.resolve("Xwayland").path
                environment()["BNL_XKBCOMP_BIN"] = root.resolve("usr/bin/xkbcomp").path
                environment()["BNL_XWAYLAND_XKBDIR"] = root.resolve("usr/share/X11/xkb").path
                environment()["BNL_XWAYLAND_WAYLAND"] = displayName
                redirectErrorStream(true)
                redirectOutput(log(context))
            }.start()
            sessions[process] = Session(process, directory, sharedTmp, authority)
            return process
        } catch (error: Exception) {
            process?.destroy()
            directory.deleteRecursively()
            throw error
        }
    }

    fun awaitX11(process: Process): Map<String, String> {
        val session = checkNotNull(sessions[process]) { "Нативная сессия Gamescope не запущена" }
        val deadline = SystemClock.elapsedRealtime() + 60_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            check(process.isAlive) { "Gamescope завершился до запуска Xwayland" }
            val socket = session.sharedTmp.resolve(".X11-unix/X0")
            if (socket.exists()) {
                return mapOf(
                    "DISPLAY" to ":0",
                    "XAUTHORITY" to session.authority.path,
                    "TMPDIR" to session.sharedTmp.path,
                    "BURAN_X11_SOCKET" to socket.path,
                )
            }
            Thread.sleep(100)
        }
        throw IllegalStateException("Нативный Gamescope не открыл Xwayland")
    }

    fun stop(process: Process) {
        val session = sessions.remove(process) ?: return
        process.runCatching { outputStream.close() }
        process.destroy()
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
        }
        session.directory.deleteRecursively()
    }

    private fun stageXwayland(directory: File, root: File, native: File) {
        val source = root.resolve("usr/bin/Xwayland").readBytes()
        val data = indexOf(source, "/usr/share/X11/xkb".toByteArray())
        check(data > 0) { "Xwayland не содержит XKB-путь" }
        val bin = indexOfBackwards(source, "/usr/bin".toByteArray(), data, 256)
        check(bin >= 0) { "Xwayland не содержит XKB_BINDIR" }
        "./bnlbin".toByteArray().copyInto(source, bin)
        directory.resolve("Xwayland").writeBytes(source)
        Os.chmod(directory.resolve("Xwayland").path, 0b111000000)
        val launcher = native.resolve("libbnl_launcher.so")
        check(launcher.isFile) { "В APK нет лаунчера BNL" }
        val binDir = directory.resolve("bnlbin").apply { mkdirs() }
        binDir.resolve("xkbcomp").writeBytes(launcher.readBytes())
        Os.chmod(binDir.resolve("xkbcomp").path, 0b111000000)
        directory.resolve("xwayland").writeBytes(launcher.readBytes())
        Os.chmod(directory.resolve("xwayland").path, 0b111000000)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        for (index in 0..haystack.size - needle.size) {
            if (haystack.copyOfRange(index, index + needle.size).contentEquals(needle)) return index
        }
        return -1
    }

    private fun indexOfBackwards(haystack: ByteArray, needle: ByteArray, from: Int, limit: Int): Int {
        var index = minOf(from, haystack.size - needle.size)
        val floor = maxOf(0, from - limit)
        while (index >= floor) {
            if (haystack.copyOfRange(index, index + needle.size).contentEquals(needle)) return index
            index--
        }
        return -1
    }
}
