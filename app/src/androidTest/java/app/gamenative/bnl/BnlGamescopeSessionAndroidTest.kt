package app.gamenative.bnl

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.BuildConfig
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Experimental: start Gamescope on the packaged glibc loader with no PRoot.
 * Prints the startup log so a failing run still identifies the next blocker.
 */
@RunWith(AndroidJUnit4::class)
class BnlGamescopeSessionAndroidTest {
    @Test
    fun startsPackagedGamescopeOnAPrivateDroidDeckSocket() {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        assumeTrue(
            "Native Gamescope session is opt-in until the DRM device alias is solved",
            InstrumentationRegistry.getArguments().getString("bnlGamescopeSession") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val installer = Class.forName("org.buran.runtime.display.GamescopeGuestInstall")
        val root = installer.getMethod("rootfs", Context::class.java)
            .invoke(installer.getField("INSTANCE").get(null), context) as File
        val native = File(context.applicationInfo.nativeLibraryDir)
        val loader = native.resolve("libbnl_ld.so")
        // A debugging build with BNL logging wins over the packaged one.
        val custom = native.resolve("libgamescope-bnl.so")
        val gamescope = if (custom.isFile) custom else root.resolve("usr/local/bin/gamescope")
        check(loader.isFile && gamescope.isFile)

        val session = Files.createTempDirectory(context.cacheDir.toPath(), "bnl-gamescope-").toFile()
        android.system.Os.chmod(session.path, 448)
        try {
            stageXwayland(session, loader, root, native)
            val icd = session.resolve("freedreno_icd.json")
            icd.writeText(
                "{\"ICD\":{\"api_version\":\"1.4.0\",\"library_path\":\"" +
                    root.resolve("usr/lib/libvulkan_freedreno.so").path +
                    "\"},\"file_format_version\":\"1.0.0\"}"
            )

            val compositor = Class.forName("com.droiddeck.launcher.wayland.WaylandCompositor")
            val texture = SurfaceTexture(false)
            val surface = Surface(texture)
            try {
                texture.setDefaultBufferSize(640, 480)
                instrumentation.runOnMainSync {
                    compositor.getMethod("nativeSetOutputSize", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                        .invoke(null, 640, 480)
                    compositor.getMethod("nativeStartWithSurface", Surface::class.java, String::class.java,
                        String::class.java, String::class.java, String::class.java, Boolean::class.javaPrimitiveType)
                        .invoke(null, surface, session.path, root.path + "/",
                            "libvulkan_freedreno.so", native.path, false)
                }
                val wayland = session.resolve("wayland-0")
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (!wayland.exists() && System.nanoTime() < deadline) Thread.sleep(25)
                assertTrue("DroidDeck did not create its private Wayland socket", wayland.exists())

                val log = session.resolve("gamescope.log")
                val command = listOf(loader.path, "--library-path", "${session.path}:${root.path}/usr/lib",
                    "--inhibit-cache", gamescope.path, "--backend", "wayland", "--expose-wayland",
                    "-f", "-W", "1280", "-H", "720", "-w", "640", "-h", "480", "--",
                    loader.path, "--library-path", "${session.path}:${root.path}/usr/lib",
                    "--inhibit-cache", root.resolve("usr/bin/sleep").path, "120")
                val child = ProcessBuilder(command).directory(session).apply {
                    environment().clear()
                    environment()["HOME"] = session.path
                    environment()["PATH"] = "/system/bin:/usr/bin"
                    environment()["TMPDIR"] = session.path
                    environment()["XDG_RUNTIME_DIR"] = session.path
                    environment()["WAYLAND_DISPLAY"] = "wayland-0"
                    environment()["DISPLAY"] = ":0"
                    environment()["WLR_XWAYLAND"] = session.resolve("xwayland").path
                    environment()["XKB_CONFIG_ROOT"] = root.resolve("usr/share/X11/xkb").path
                    environment()["VK_ICD_FILENAMES"] = icd.path
                    environment()["WLR_RENDERER"] = "pixman"
                    environment()["WLR_RENDER_DRM_DEVICE"] = "/dev/dri/renderD128"
                    environment()["LANG"] = "C"
                    environment()["LD_PRELOAD"] = native.resolve("libbnl_gamescope.so").path
                    environment()["BNL_SHM_DIR"] = session.path
                    environment()["BNL_SESSION"] = session.path
                    environment()["BNL_TRACE"] = "1"
                    environment()["BNL_NO_REAPER"] = "1"
                    environment()["BNL_LAUNCH_LOADER"] = loader.path
                    environment()["BNL_LAUNCH_LIBS"] = "${session.path}:${root.path}/usr/lib"
                    environment()["BNL_LAUNCH_PRELOAD"] = native.resolve("libbnl_gamescope.so").path
                    environment()["BNL_XWAYLAND_BIN"] = session.resolve("Xwayland").path
                    environment()["BNL_XKBCOMP_BIN"] = root.resolve("usr/bin/xkbcomp").path
                    environment()["BNL_XWAYLAND_XKBDIR"] = root.resolve("usr/share/X11/xkb").path
                    environment()["BNL_XWAYLAND_WAYLAND"] = "wayland-0"
                    redirectErrorStream(true)
                    redirectOutput(log)
                }.start()
                try {
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                    var output = log.readText()
                    while (!output.contains("xkbcomp") && System.nanoTime() < deadline) {
                        SystemClock.sleep(100)
                        output = log.readText()
                    }
                    SystemClock.sleep(30_000)
                    output = log.readText()
                    println("BNL gamescope session argv=$command\n$output")
                    // Gamescope starts the packaged Xwayland, compiles its keymap,
                    // and its steamcompmgr opens the display: the XOpenDisplay shim
                    // waits out Xwayland's listen-before-accept window, so the
                    // "Can't open display" exit no longer happens.
                    assertTrue(output, output.contains("Starting Xwayland"))
                    assertTrue(output, child.isAlive)

                    dumpProcesses()

                    val clientLog = session.resolve("x11-client.log")
                    val clientBinary = File(java.io.File(InstrumentationRegistry.getInstrumentation()
                        .targetContext.applicationInfo.nativeLibraryDir), "libbnl_x11_client.so")
                    if (clientBinary.isFile) {
                        val client = ProcessBuilder(clientBinary.path, "0", "",
                            "40000")
                            .redirectErrorStream(true).redirectOutput(clientLog).start()
                        val finished = client.waitFor(60, TimeUnit.SECONDS)
                        val clientOutput = clientLog.readText().trim()
                        println("BNL X11 client finished=$finished output=$clientOutput")
                        // Xwayland does not accept X11 clients yet, so this is a
                        // diagnostic: a hung client means the setup reply never came.
                        if (InstrumentationRegistry.getArguments()
                                .getString("bnlX11Client") == "true") {
                            assertTrue(clientOutput, clientOutput.contains("client setup ok"))
                        }
                    } else {
                        println("BNL X11 client missing: $clientBinary")
                    }
                } finally {
                    child.destroy()
                    if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroyForcibly()
                }
            } finally {
                instrumentation.runOnMainSync {
                    compositor.getMethod("nativeSetSurface", Surface::class.java).invoke(null, null)
                }
                surface.release()
                texture.release()
            }
        } finally {
            session.resolve("trace.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLTRACE $it") }
            session.resolve("launcher.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLLAUNCHER $it") }
            session.resolve("xwayland-exit.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLEXIT $it") }
            session.resolve("xwayland-stderr.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLERR $it") }
            session.resolve("abort.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLABORT $it") }
            session.resolve("xwayland-env.log").takeIf { it.isFile }?.readLines()?.forEach { println("BNLENV $it") }
            session.deleteRecursively()
        }
    }

    /**
     * Gamescope's steamcompmgr exits when XOpenDisplay(":0") returns null, so a
     * second client is exactly what fails there. This probe connects to the
     * session copy of the X11 socket and reports whether the setup reply arrives.
     */
    private fun probeX11(session: File) {
        val socket = session.resolve("tmp/.X11-unix/X0")
        val listing = session.resolve("tmp").walkTopDown().map { it.name }.joinToString(",")
        val connectionType = Class.forName("org.buran.runtime.display.X11Connection")
        val connection = connectionType.getField("INSTANCE").get(null)
        var setup = -1
        val failure = try {
            val onSetup: (java.nio.ByteBuffer) -> Unit = { info -> setup = info.remaining() }
            (connectionType.getMethod("connect", File::class.java, ByteArray::class.java,
                Function1::class.java)
                .invoke(connection, socket, ByteArray(16), onSetup) as AutoCloseable).close()
            null
        } catch (error: Throwable) {
            error
        }
        println("BNL X11 probe socket=${socket.path} exists=${socket.exists()} tmp=[$listing] " +
            "setup=$setup failure=$failure")
        val probe = session.resolve("x11-probe.log")
        val probeBinary = File(java.io.File(InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationInfo.nativeLibraryDir), "libbnl_x11_probe.so")
        if (probeBinary.isFile) {
            ProcessBuilder(probeBinary.path, "0").redirectErrorStream(true)
                .redirectOutput(probe).start().waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            println("BNL X11 abstract probe: ${probe.readText().trim()}")
        } else {
            println("BNL X11 abstract probe: missing $probeBinary")
        }
    }
    /** Reports the state of Xwayland while the session is up. */
    private fun dumpProcesses() {
        val ps = ProcessBuilder("/system/bin/ps", "-A", "-o", "PID,STAT,WCHAN,NAME")
            .redirectErrorStream(true).start()
        val text = ps.inputStream.bufferedReader().readText()
        ps.waitFor()
        println("BNLPS raw lines=${text.lines().size} head=${text.lines().take(6).joinToString(" | ")}")
        text.lineSequence()
            .filter { it.contains("Xwayland", ignoreCase = true) || it.contains("gamescope") || it.contains("libbnl") || it.contains("buran") }
            .forEach { line ->
                println("BNLPS $line")
                val pid = line.trim().split(Regex("\\s+")).firstOrNull()
                val status = pid?.let { runCatching { File("/proc/$it/status").readText() }.getOrNull() }
                status?.lineSequence()
                    ?.filter { it.startsWith("State:") || it.startsWith("Threads:") }
                    ?.forEach { println("BNLPS   $pid $it") }
                val wchan = pid?.let { runCatching { File("/proc/$it/wchan").readText() }.getOrNull() }
                if (wchan != null) println("BNLPS   $pid wchan=$wchan")
                pid?.let { directory ->
                    val environment = runCatching {
                        File("/proc/$directory/environ").readBytes()
                    }.getOrNull()
                    if (environment != null) {
                        environment.toString(Charsets.UTF_8).split("\u0000")
                            .filter { entry -> listOf("WAYLAND_SOCKET", "WAYLAND_DISPLAY", "XDG_RUNTIME_DIR", "DISPLAY", "BNL_").any { entry.startsWith(it) } }
                            .forEach { println("BNLPS   env $it") }
                    }
                    File("/proc/$directory/fd").listFiles()?.sortedBy { it.name }?.forEach { entry ->
                        val target = runCatching { java.nio.file.Files.readSymbolicLink(entry.toPath()) }.getOrNull()
                        if (target != null && (target.toString().contains("socket") ||
                                target.toString().contains("bnl") || target.toString().contains("tmp"))) {
                            println("BNLPS   fd ${entry.name} -> $target")
                        }
                    }
                    runCatching { File("/proc/$directory/net/unix").readLines() }
                        .getOrNull()?.filter { it.contains("X11") }?.forEach { println("BNLPS   unix $it") }
                }
            }
    }
    private fun stageXwayland(session: File, loader: File, root: File, native: File) {
        val source = root.resolve("usr/bin/Xwayland").readBytes()
        val data = indexOf(source, "/usr/share/X11/xkb".toByteArray())
        check(data > 0) { "Xwayland does not expose the XKB data string" }
        val bin = indexOfBackwards(source, "/usr/bin".toByteArray(), data, 256)
        check(bin >= 0) { "Xwayland does not expose XKB_BINDIR" }
        "./bnlbin".toByteArray().copyInto(source, bin)
        session.resolve("Xwayland").writeBytes(source)
        android.system.Os.chmod(session.resolve("Xwayland").path, 448)
        // wlroots starts Xwayland and Xwayland starts xkbcomp, both with the
        // glibc LD_PRELOAD in the environment. Shell wrappers cannot survive
        // that, so both entry points are the static bionic launcher.
        val launcher = native.resolve("libbnl_launcher.so")
        check(launcher.isFile) { "Launcher is missing from the APK" }
        val binDir = session.resolve("bnlbin").apply { mkdirs() }
        binDir.resolve("xkbcomp").writeBytes(launcher.readBytes())
        android.system.Os.chmod(binDir.resolve("xkbcomp").path, 448)
        session.resolve("xwayland").writeBytes(launcher.readBytes())
        android.system.Os.chmod(session.resolve("xwayland").path, 448)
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
