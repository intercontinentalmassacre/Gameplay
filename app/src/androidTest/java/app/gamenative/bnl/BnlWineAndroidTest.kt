package app.gamenative.bnl

import android.content.Context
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
 * Wine/Box64 on the BNL loader: first prove the loader runs a packaged glibc
 * binary, then try Box64 itself without the dynarec.
 */
@RunWith(AndroidJUnit4::class)
class BnlWineAndroidTest {
    @Test
    fun compositorChildStaysAliveWithTheHostPreload() {
        assumeTrue(BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = File(context.applicationInfo.nativeLibraryDir)
        val child = ProcessBuilder(native.resolve("libbnl_launcher.so").path, "--keep-alive").apply {
            environment()["LD_PRELOAD"] = native.resolve("libbnl_gamescope.so").path
        }.start()
        try {
            assertTrue("BNL placeholder exited at startup", !child.waitFor(1, TimeUnit.SECONDS))
        } finally {
            child.destroyForcibly()
            assertTrue(child.waitFor(3, TimeUnit.SECONDS))
        }
    }

    @Test
    fun startsPackagedBox64OnTheLoader() {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = File(context.applicationInfo.nativeLibraryDir)
        val loader = native.resolve("libbnl_ld.so")
        assumeTrue("BNL loader is missing", loader.isFile)

        val root = install(context, "box", "box/rootfs.tar.zst",
            context.filesDir.resolve("buran/box-runtime/rootfs"),
            arrayOf("${android.os.Process.myUid()}", "${android.system.Os.getgid()}"))
        val busybox = root.resolve("bin/busybox")
        val box64 = root.resolve("usr/local/bin/box64")
        assumeTrue("busybox is not packaged: $busybox", busybox.isFile)
        assumeTrue("box64 is not packaged: $box64", box64.isFile)

        val libraries = listOf(
            "${root.path}/lib",
            "${root.path}/lib/aarch64-linux-gnu",
            "${root.path}/usr/lib",
            "${root.path}/usr/lib/aarch64-linux-gnu",
        ).joinToString(":")

        run(loader, libraries, busybox, listOf("--help"), "busybox").let { (exit, output) ->
            println("BNL busybox exit=$exit\n$output")
            assertTrue("busybox did not start: exit=$exit\n$output", exit == 0)
        }

        val shim = native.resolve("libbnl_gamescope.so")
        run(loader, libraries, box64, listOf("--version"), "box64",
            mapOf(
                "BOX64_NOBANNER" to "1",
                "BOX64_DYNAREC" to "0",
                "BOX64_LOG" to "1",
                "LD_PRELOAD" to shim.path,
                "BNL_TRACE" to "1",
                "BNL_TRACE_ONLY" to "1",
            ))
            .let { (exit, output) -> println("BNL box64 exit=$exit\n$output") }
    }

    private fun run(
        loader: File,
        libraries: String,
        binary: File,
        arguments: List<String>,
        name: String,
        extra: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val session = Files.createTempDirectory(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.toPath(),
            "bnl-$name-",
        ).toFile()
        android.system.Os.chmod(session.path, 448)
        try {
            val log = session.resolve("$name.log")
            val command = listOf(loader.path, "--library-path", libraries, "--inhibit-cache", binary.path) +
                arguments
            val process = ProcessBuilder(command).directory(session).apply {
                environment().clear()
                environment()["HOME"] = session.path
                environment()["PATH"] = "/system/bin:/usr/bin"
                environment()["TMPDIR"] = session.path
                environment()["LANG"] = "C.UTF-8"
                environment()["LD_LIBRARY_PATH"] = libraries
                environment()["BNL_SHM_DIR"] = session.path
                environment().putAll(extra)
                redirectErrorStream(true)
                redirectOutput(log)
            }.start()
            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            val trace = session.resolve("trace.log").takeIf { it.isFile }
                ?.readLines()?.takeLast(40)?.joinToString("\n").orEmpty()
            return (if (finished) process.exitValue() else -1) to (log.readText() + "\nTRACE:\n" + trace)
        } finally {
            session.deleteRecursively()
        }
    }

    private fun install(context: Context, id: String, asset: String, destination: File, extra: Array<String>): File {
        val installer = Class.forName("org.buran.runtime.NativeRuntimeInstaller")
        val instance = installer.getField("INSTANCE").get(null)
        val stamp = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val method = installer.declaredMethods.first { it.name == "install" && it.parameterCount == 6 }
        method.isAccessible = true
        method.invoke(instance, context, id, asset, destination, stamp, extra)
        return destination
    }
}
