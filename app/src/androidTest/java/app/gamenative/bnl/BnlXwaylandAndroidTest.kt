package app.gamenative.bnl

import android.content.Context
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.BuildConfig
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BnlXwaylandAndroidTest {
    @Test
    fun loadsPackagedXwaylandWithoutProot() {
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
            val output = session.resolve("output.txt")
            val command = listOf(loader.path, "--library-path", "${session.path}:${libs.path}",
                "--inhibit-cache", binary.path, "-version")
            val child = ProcessBuilder(command).directory(session).apply {
                environment().clear()
                environment()["LANG"] = "C"
                redirectErrorStream(true)
                redirectOutput(output)
            }.start()
            try {
                assertTrue("Xwayland loader timed out: $command", child.waitFor(10, TimeUnit.SECONDS))
                val text = output.readText()
                println("BNL Xwayland argv=$command\n$text")
                assertEquals(text, 0, child.exitValue())
                assertTrue(text, text.contains("Xwayland") || text.contains("X.Org X Server"))
            } finally {
                if (child.isAlive) {
                    child.destroyForcibly()
                    child.waitFor(2, TimeUnit.SECONDS)
                }
            }
        } finally {
            session.deleteRecursively()
        }
    }
}
