package org.buran.runtime.display

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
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
 * lands in the same shared `/tmp` that the Wine guest sees.
 */
internal object NativeGamescopeRuntime {
    private class Session(
        val directory: File,
        val x11: GamescopeX11,
    )

    private val sessions = ConcurrentHashMap<Process, Session>()

    fun x11(process: Process) = sessions[process]?.x11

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
        val gamescope = native.resolve("libgamescope-bnl.so")
        check(gamescope.isFile) { "В APK нет Gamescope для BNL" }

        val sharedTmp = X11Connection.sharedTmp(context)
        check(sharedTmp.isDirectory || sharedTmp.mkdirs()) { "Не удалось подготовить каталог X11" }
        val directory = Files.createTempDirectory(sharedTmp.toPath(), "bnl-gamescope-").toFile()
        var process: Process? = null
        try {
            Os.chmod(directory.path, 0b111000000)
            stageXwayland(directory, root, native)
            val x11 = GamescopeX11.createSession(sharedTmp, directory)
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
                launcher.path, "--keep-alive",
            )
            process = ProcessBuilder(command).directory(directory).apply {
                environment().clear()
                environment()["HOME"] = directory.path
                environment()["PATH"] = "/system/bin:/usr/bin"
                environment()["TMPDIR"] = directory.path
                environment()["XDG_RUNTIME_DIR"] = waylandDir.path
                environment()["WAYLAND_DISPLAY"] = displayName
                environment()["DISPLAY"] = ":0"
                environment()["XAUTHORITY"] = x11.authority.path
                environment()["WLR_XWAYLAND"] = directory.resolve("xwayland").path
                environment()["XKB_CONFIG_ROOT"] = root.resolve("usr/share/X11/xkb").path
                environment()["VK_ICD_FILENAMES"] = icd.path
                // Xwayland loads EGL and Mesa's GBM/DRI modules from the runtime rootfs.
                environment()["__EGL_VENDOR_LIBRARY_DIRS"] = root.resolve("usr/share/glvnd/egl_vendor.d").path
                environment()["GBM_BACKENDS_PATH"] = root.resolve("usr/lib/gbm").path
                environment()["LIBGL_DRIVERS_PATH"] = root.resolve("usr/lib/dri").path
                environment()["MESA_LOADER_DRIVER_OVERRIDE"] = "zink"
                environment()["WLR_RENDERER"] = "pixman"
                environment()["WLR_RENDER_DRM_DEVICE"] = "/dev/dri/renderD128"
                environment()["LANG"] = "C"
                environment()["LD_PRELOAD"] = shim.path
                // /tmp maps to <display root>/tmp, which is exactly sharedTmp.
                environment()["BNL_SHM_DIR"] = requireNotNull(sharedTmp.parentFile).path
                environment()["BNL_SESSION"] = directory.path
                environment()["BNL_NO_REAPER"] = "1"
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
            sessions[process] = Session(directory, x11)
            return process
        } catch (error: Exception) {
            process?.destroy()
            directory.deleteTreeNoFollow()
            throw error
        }
    }

    fun stop(process: Process) {
        val session = sessions.remove(process) ?: return
        process.runCatching { outputStream.close() }
        process.destroy()
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
        }
        session.directory.deleteTreeNoFollow()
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
            if (needle.indices.all { haystack[index + it] == needle[it] }) return index
        }
        return -1
    }

    private fun indexOfBackwards(haystack: ByteArray, needle: ByteArray, from: Int, limit: Int): Int {
        var index = minOf(from, haystack.size - needle.size)
        val floor = maxOf(0, from - limit)
        while (index >= floor) {
            if (needle.indices.all { haystack[index + it] == needle[it] }) return index
            index--
        }
        return -1
    }
}
