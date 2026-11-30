package app.gamenative.bnl

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.BuildConfig
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Component supervision: BNL verifies an external artifact (path, ELF ABI,
 * optional digest), runs it in a scrubbed environment and reports the result.
 * This is the layer that login and the prebuilt ports will use instead of
 * ad-hoc process plumbing.
 */
@RunWith(AndroidJUnit4::class)
class BnlComponentAndroidTest {
    @Test
    fun supervisesABionicComponent() {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = File(context.applicationInfo.nativeLibraryDir)
        val report = run(context, native, emptyMap(),
            listOf(native.resolve("libbnl_bionic_child.so").path))
        println("BNL component report:\n$report")
        assertTrue(report, report.contains("abi=bionic"))
        // The bionic control probe exits with its own code; the loader only reports it.\n        assertTrue(report, report.contains("exit="))
    }

    @Test
    fun supervisesTheSteamBootstrapPrebuilt() {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = File(context.applicationInfo.nativeLibraryDir)
        val artifact = native.resolve("libburan_steambootstrap.so")
        assumeTrue("Steam bootstrap prebuilt is not staged", artifact.isFile)
        val report = run(context, native, mapOf(
            "BNL_COMPONENT_TIMEOUT_MS" to "15000",
            "HOME" to context.filesDir.path,
            "Steam3Master" to context.filesDir.resolve("Steam3Master").path,
            "SteamClientService" to context.filesDir.resolve("SteamClientService").path,
        ), listOf(artifact.path, "100", "/nonexistent/libsteamclient.so", ""))
        println("BNL steam bootstrap report:\n$report")
        assertTrue(report, report.contains("abi=bionic"))
        assertTrue(report, report.contains("exit="))
        assertTrue(report, !report.contains("required in env"))
    }

    @Test
    fun refusesAnAbiMismatch() {
        assumeTrue("Embedded Buran requires a modern build", BuildConfig.MODERN_ANDROID)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = File(context.applicationInfo.nativeLibraryDir)
        val report = run(context, native, mapOf("BNL_COMPONENT_ABI" to "glibc"),
            listOf(native.resolve("libbnl_bionic_child.so").path))
        println("BNL component mismatch report:\n$report")
        assertTrue(report, report.contains("ABI does not match"))
    }

    private fun run(
        context: Context,
        native: File,
        extra: Map<String, String>,
        arguments: List<String>,
    ): String {
        val output = File.createTempFile("bnl-component-", ".txt", context.cacheDir)
        try {
            val process = ProcessBuilder(
                listOf(native.resolve("libburan.so").path, "bnl-component") + arguments,
            )
                .redirectErrorStream(true)
                .redirectOutput(output)
                .apply {
                    environment().clear()
                    environment()["PATH"] = "/system/bin"
                    environment()["LANG"] = "C"
                    environment().putAll(extra)
                }
                .start()
            process.waitFor(20, TimeUnit.SECONDS)
            return output.readText().trim()
        } finally {
            output.delete()
        }
    }
}
