package app.gamenative.localgames

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BuranGraphicsAndroidTest {
    @Test
    fun wrapperProvidesWineOpenGlBeforeAnyWinlatorLaunch() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val empty = Files.createTempDirectory(app.cacheDir.toPath(), "buran-gl-").toFile()
        val context = object : ContextWrapper(app) {
            override fun getFilesDir(): File = empty
        }
        try {
            val driver = checkNotNull(BuranVulkanWrapper.prepare(context, "wrapper"))
            val icd = JSONObject(driver.resolve("wrapper_icd.aarch64.json").readText()).getJSONObject("ICD")
            assertEquals(driver.resolve("libvulkan_wrapper.so").path, icd.getString("library_path"))
            for (name in listOf("libGL.so.1", "libglapi.so.0", "libvulkan_wrapper.so")) {
                val file = driver.resolve(name)
                assertTrue(name, file.isFile && file.length() > 0)
            }
            assertFalse(empty.resolve("imagefs").exists())
            assertEquals(driver, BuranVulkanWrapper.prepare(context, "wrapper"))
        } finally {
            empty.deleteRecursively()
        }
    }
}
