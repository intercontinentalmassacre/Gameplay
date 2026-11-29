package app.gamenative.bnl

import android.content.Context
import android.graphics.SurfaceTexture
import android.system.Os
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BnlXwaylandAndroidTest {
    @Test
    fun loadsPackagedXwaylandWithoutProot() = withXwayland { session, command ->
        val output = session.resolve("output.txt")
        val child = ProcessBuilder(command + "-version").directory(session).apply {
            environment().clear()
            environment()["LANG"] = "C"
            redirectErrorStream(true)
            redirectOutput(output)
        }.start()
        try {
            assertTrue("Xwayland loader timed out: $command", child.waitFor(10, TimeUnit.SECONDS))
            val text = output.readText()
            println("BNL Xwayland argv=$command -version\n$text")
            assertEquals(text, 0, child.exitValue())
            assertTrue(text, text.contains("Xwayland") || text.contains("X.Org X Server"))
        } finally {
            stop(child)
        }
    }

    @Test
    fun reachesXwaylandDisplayReadyOnDroidDeck() = withXwayland { session, command ->
        assumeTrue("Native Xwayland startup probe is opt-in until xkbcomp is relocatable",
            InstrumentationRegistry.getArguments().getString("bnlXwaylandReady") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val compositor = Class.forName("com.droiddeck.launcher.wayland.WaylandCompositor")
        val drivers = Class.forName("org.buran.runtime.TurnipDrivers")
        val driver = drivers.getMethod("selected", Context::class.java)
            .invoke(drivers.getField("INSTANCE").get(null), context)
        val directory = driver.javaClass.getMethod("getDirectory").invoke(driver) as File
        val libraryName = driver.javaClass.getMethod("getLibraryName").invoke(driver) as String
        Os.chmod(session.path, 448)
        context.assets.open("gamescope-host/keymap.xkb").use { input ->
            session.resolve("keymap.xkb").outputStream().use(input::copyTo)
        }
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        try {
            texture.setDefaultBufferSize(640, 480)
            instrumentation.runOnMainSync {
                compositor.getMethod("nativeSetOutputSize", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(null, 640, 480)
                compositor.getMethod("nativeStartWithSurface", Surface::class.java, String::class.java,
                    String::class.java, String::class.java, String::class.java, Boolean::class.javaPrimitiveType)
                    .invoke(null, surface, session.path, directory.path + "/", libraryName,
                        context.applicationInfo.nativeLibraryDir, false)
            }
            val wayland = session.resolve("wayland-0")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (!wayland.exists() && System.nanoTime() < deadline) Thread.sleep(25)
            assertTrue("DroidDeck did not create its private Wayland socket", wayland.exists())

            val stdout = session.resolve("display.txt")
            val stderr = session.resolve("xwayland.txt")
            val connectionType = Class.forName("org.buran.runtime.display.X11Connection")
            val connection = connectionType.getField("INSTANCE").get(null)
            val cookie = ByteArray(16).also(SecureRandom()::nextBytes)
            connectionType.getMethod("writeAuthority", File::class.java, ByteArray::class.java, String::class.java)
                .invoke(connection, session.resolve("Xauthority"), cookie, "99")
            val runner = File(context.applicationInfo.nativeLibraryDir, "libburan.so")
            val root = File(command.last()).parentFile!!.parentFile!!.parentFile!!
            val argv = listOf(runner.path, "bnl-xwayland", session.path, command.first(), root.path)
            val arguments = InstrumentationRegistry.getArguments()
            val extra = arguments.getString("bnlXwaylandExtra")
            val second = arguments.getString("bnlXwaylandSecond")
            val child = ProcessBuilder(argv).directory(session).apply {
                environment().clear()
                if (extra != null) environment()["BNL_XWAYLAND_EXTRA"] = extra
                if (second == "true") environment()["BNL_XWAYLAND_SECOND"] = "1"
                redirectOutput(stdout)
                redirectError(stderr)
            }.start()
            try {
                val readyDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (child.isAlive && stdout.length() == 0L && System.nanoTime() < readyDeadline) Thread.sleep(25)
                println("BNL Xwayland argv=$argv\n${stderr.readText()}")
                assertEquals(stderr.readText(), "99", stdout.readText().trim())
                assertTrue("Xwayland exited after display readiness", child.isAlive)
                val onSetup: (ByteBuffer) -> Unit = { info ->
                    assertTrue("Incomplete X11 setup reply", info.remaining() >= 32)
                }
                (connectionType.getMethod("connect", File::class.java, ByteArray::class.java, Function1::class.java)
                    .invoke(connection, session.resolve("x11.sock"), cookie, onSetup) as AutoCloseable).close()
            } finally {
                stop(child)
            }
        } finally {
            instrumentation.runOnMainSync {
                compositor.getMethod("nativeSetSurface", Surface::class.java).invoke(null, null)
            }
            surface.release()
            texture.release()
        }
    }

    private fun withXwayland(block: (File, List<String>) -> Unit) {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installer = Class.forName("org.buran.runtime.display.GamescopeGuestInstall")
        val root = installer.getMethod("rootfs", Context::class.java)
            .invoke(installer.getField("INSTANCE").get(null), context) as File
        val native = File(context.applicationInfo.nativeLibraryDir)
        val loader = native.resolve("libbnl_ld.so")
        val binary = root.resolve("usr/bin/Xwayland")
        val libs = root.resolve("usr/lib")
        check(loader.isFile && binary.isFile && libs.isDirectory)

        val session = Files.createTempDirectory(context.cacheDir.toPath(), "bnl-xwayland-").toFile()
        try {
            Os.symlink(loader.path, session.resolve("ld-linux-aarch64.so.1").path)
            val command = listOf(loader.path, "--library-path", "${session.path}:${libs.path}",
                "--inhibit-cache", binary.path)
            block(session, command)
        } finally {
            session.deleteRecursively()
        }
    }

    private fun stop(child: Process) {
        child.destroy()
        if (!child.waitFor(2, TimeUnit.SECONDS)) {
            child.destroyForcibly()
            assertTrue("Xwayland did not stop", child.waitFor(2, TimeUnit.SECONDS))
        }
    }
}
