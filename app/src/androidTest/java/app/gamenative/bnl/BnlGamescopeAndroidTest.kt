package app.gamenative.bnl

import android.content.Context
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
class BnlGamescopeAndroidTest {
    @Test
    fun loadsPackagedGamescopeWithoutProot() = withGamescope { session, command ->
        val output = run(session, command + "--version")
        println("BNL gamescope argv=$command --version\n$output")
        assertTrue(output, output.contains("gamescope", ignoreCase = true))
    }

    @Test
    fun listsPackagedGamescopeBackends() = withGamescope { session, command ->
        val output = run(session, command + "--help")
        println("BNL gamescope help\n$output")
        assertTrue(output, output.contains("gamescope", ignoreCase = true))
    }

    private fun run(session: File, command: List<String>): String {
        val output = session.resolve("gamescope.txt")
        val child = ProcessBuilder(command).directory(session).apply {
            environment().clear()
            environment()["LANG"] = "C"
            environment()["HOME"] = session.path
            environment()["TMPDIR"] = session.path
            environment()["XDG_RUNTIME_DIR"] = session.path
            redirectErrorStream(true)
            redirectOutput(output)
        }.start()
        try {
            assertTrue("gamescope timed out: $command", child.waitFor(20, TimeUnit.SECONDS))
            assertEquals(output.readText(), 0, child.exitValue())
            return output.readText()
        } finally {
            if (child.isAlive) child.destroyForcibly()
        }
    }

    private fun withGamescope(block: (File, List<String>) -> Unit) {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installer = Class.forName("org.buran.runtime.display.GamescopeGuestInstall")
        val root = installer.getMethod("rootfs", Context::class.java)
            .invoke(installer.getField("INSTANCE").get(null), context) as File
        val native = File(context.applicationInfo.nativeLibraryDir)
        val loader = native.resolve("libbnl_ld.so")
        val binary = root.resolve("usr/local/bin/gamescope")
        val libs = root.resolve("usr/lib")
        check(loader.isFile && binary.isFile && libs.isDirectory)

        val session = Files.createTempDirectory(context.cacheDir.toPath(), "bnl-gamescope-").toFile()
        try {
            val command = listOf(loader.path, "--library-path", "${session.path}:${libs.path}",
                "--inhibit-cache", binary.path)
            block(session, command)
        } finally {
            session.deleteRecursively()
        }
    }
}
