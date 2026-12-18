package app.gamenative.neuralscale

import android.content.Context
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import app.gamenative.service.SteamService
import app.gamenative.utils.AssetUtils
import com.winlator.container.Container
import com.winlator.core.FileUtils
import com.winlator.core.TarCompressorUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

private const val MODE_0755 = 493

object NeuralScalePayload {
    const val VERSION = "20261214.1"
    const val ARCHIVE = "neuralscale-$VERSION.tzst"

    private const val STAMP = ".payload.version"
    private const val DIR = "neuralscale"

    private val readyState = mutableStateOf(false)
    val ready: State<Boolean> get() = readyState

    fun directory(filesDir: File): File = File(filesDir, DIR)

    fun isReady(filesDir: File): Boolean {
        val dir = directory(filesDir)
        return File(dir, "dll").isDirectory &&
            runCatching { File(dir, STAMP).readText().trim() }.getOrNull() == VERSION
    }

    private val lock = kotlinx.coroutines.sync.Mutex()

    suspend fun ensure(context: Context, onProgress: (Float) -> Unit = {}): File {
        lock.lock()
        try {
            return prepare(context, onProgress)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun prepare(context: Context, onProgress: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        val filesDir = context.filesDir
        if (isReady(filesDir)) {
            readyState.value = true
            return@withContext directory(filesDir)
        }
        val archive = File(filesDir, ARCHIVE)
        if (!archive.isFile || archive.length() == 0L) {
            archive.delete()
            if (copyFromAssets(context, archive)) {
                onProgress(1.0f)
            } else {
                try {
                    SteamService.fetchFileWithFallback(ARCHIVE, archive, context, onProgress)
                } catch (e: Exception) {
                    archive.delete()
                    throw e
                }
            }
        }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        archive.inputStream().use { input ->
            java.security.DigestInputStream(input, digest).use { stream ->
                val buffer = ByteArray(65536)
                while (stream.read(buffer) != -1) Unit
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != "46f749b8d15c26611c8cc14d45c2c6ea83ed201b536ffe57ae7f25bdf2f3cb3a") {
            archive.delete()
            error("Invalid NeuralScale archive")
        }
        install(archive, filesDir)
    }

    private fun copyFromAssets(context: Context, dest: File): Boolean {
        val assets = context.assets
        val present = runCatching { assets.open(ARCHIVE).close() }.isSuccess
        if (!present) return false
        return runCatching {
            assets.open(ARCHIVE).use { input -> dest.outputStream().use { output -> input.copyTo(output) } }
        }
            .onFailure {
                Timber.w(it, "Failed to copy $ARCHIVE from assets")
                dest.delete()
            }
            .isSuccess
    }

    @Synchronized
    internal fun install(archive: File, filesDir: File): File {
        val target = directory(filesDir)
        if (isReady(filesDir)) return target
        val tempDir = File(target.parentFile, "${target.name}.tmp")
        AssetUtils.deleteTree(tempDir)
        tempDir.mkdirs()
        val extracted = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, tempDir)
        if (!extracted || !File(tempDir, "dll").isDirectory) {
            AssetUtils.deleteTree(tempDir)
            archive.delete()
            error("Failed to extract $ARCHIVE")
        }
        tempDir.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach {
            runCatching { FileUtils.chmod(it, MODE_0755) }
        }
        File(tempDir, STAMP).writeText(VERSION)
        AssetUtils.deleteTree(target)
        if (!tempDir.renameTo(target)) {
            AssetUtils.deleteTree(tempDir)
            error("Failed to promote $ARCHIVE")
        }
        archive.delete()
        Timber.i("NeuralScale payload $VERSION ready at ${target.absolutePath}")
        readyState.value = true
        return target
    }

    fun ensureForContainer(context: Context, container: Container) {
        if (!NeuralscaleSettings.supportsUpscaling(container)) return
        val appContext = context.applicationContext
        if (isReady(appContext.filesDir)) return
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { ensure(appContext) }
                .onFailure { Timber.w(it, "NeuralScale payload prefetch failed") }
        }
    }
}
