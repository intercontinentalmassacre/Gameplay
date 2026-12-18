package app.gamenative.neuralscale

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class BuranNeuralScaleAndroidTest {
    @Test
    fun stagesAndRestoresPrivatePrefixWithoutReplacingExistingLayers() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("neuralScale") == "true")
        val context = instrumentation.targetContext
        val root = Files.createTempDirectory(context.filesDir.toPath(), "neural-test-").toFile()
        try {
            val prefix = root.resolve(".wine")
            val dll = prefix.resolve("drive_c/windows/system32/nvngx.dll")
            dll.parentFile!!.mkdirs()
            dll.writeText("previous")
            val env = mutableMapOf("VK_INSTANCE_LAYERS" to "PREVIOUS_LAYER")
            BuranNeuralScale.prepare(context, prefix, "fsr3_gpu", env)
            assertEquals("VK_LAYER_GAMESCOPE_npu:PREVIOUS_LAYER", env["VK_INSTANCE_LAYERS"])
            assertTrue(dll.length() > 8)
            BuranNeuralScale.prepare(context, prefix, "off", mutableMapOf())
            assertEquals("previous", dll.readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
