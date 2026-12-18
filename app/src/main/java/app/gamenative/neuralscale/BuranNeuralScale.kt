package app.gamenative.neuralscale

import android.content.Context
import androidx.annotation.Keep
import com.winlator.container.Container
import com.winlator.core.envvars.EnvVars
import java.io.File
import kotlinx.coroutines.runBlocking

/** Called by Buran after Wine prefix initialization and before the game process starts. */
@Keep
object BuranNeuralScale {
    @JvmStatic
    fun prepare(context: Context, prefix: File, backend: String, environment: MutableMap<String, String>) {
        require(prefix.name == ".wine" && prefix.canonicalFile.toPath().startsWith(context.filesDir.canonicalFile.toPath()))
        val target = Container("buran").apply {
            rootDir = requireNotNull(prefix.parentFile)
            containerVariant = Container.BIONIC
            putExtra(NeuralscaleSettings.EXTRA_BACKEND, backend)
        }
        if (NeuralscaleSettings.enabled(target)) {
            val payload = runBlocking { NeuralScalePayload.ensure(context) }
            if (NeuralscaleSettings.isNpu(NeuralscaleSettings.effectiveBackend(target, context.filesDir))) {
                NeuralScaleNpu.enable(payload)
            }
        }
        val env = EnvVars()
        environment.forEach { (key, value) -> env.put(key, value) }
        NeuralscaleSettings.apply(target, context.filesDir, env, context.applicationInfo.nativeLibraryDir, context)
        env.forEach { key -> environment[key] = env.get(key) }
    }

    @JvmStatic
    fun stop() = NeuralScaleNpu.endSession()
}
