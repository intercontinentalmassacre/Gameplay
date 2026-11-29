package app.gamenative.bnl

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the same BNL entry point as the System → Debug tile, but from an
 * instrumentation process. This is the device-side acceptance check; it does
 * not add a user-visible shortcut and it is skipped in legacy variants that do
 * not link the Buran module.
 */
@RunWith(AndroidJUnit4::class)
class BnlStage1AndroidTest {
    @Test
    fun runsBionicControlAndGlibcProbe() {
        val available = runCatching { Class.forName("org.buran.runtime.BnlProbe") }.isSuccess
        assumeTrue("BNL is available in modern builds only", available)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val type = Class.forName("org.buran.runtime.BnlProbe")
        val instance = type.getField("INSTANCE").get(null)
        val result = type.getMethod("run", Context::class.java).invoke(instance, context)
        val success = result.javaClass.getMethod("getSuccess").invoke(result) as Boolean
        val summary = result.javaClass.getMethod("getSummary").invoke(result) as String
        assertTrue(summary, success)
    }
}
