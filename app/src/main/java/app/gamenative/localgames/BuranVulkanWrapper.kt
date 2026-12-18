package app.gamenative.localgames

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
import app.gamenative.utils.downloader.GraphicsDriverDownloader
import com.winlator.core.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.Locale
import java.util.zip.ZipFile
import org.json.JSONObject

/** Installs a complete wrapper package privately so each launch gets its own ICD and hooks. */
internal object BuranVulkanWrapper {
    private val components = setOf("wrapper", "wrapper-v2", "wrapper-gamenative", "wrapper-legacy", "wrapper-leegao")
    private const val library = "libvulkan_wrapper.so"
    private const val manifest = "wrapper_icd.aarch64.json"
    private const val extras = "graphics_driver/extra_libs.tzst"
    // ImageFS only supplies symlinks. Wine looks up these SONAMEs before Winlator has run.
    private val openGl = mapOf(
        "usr/lib/libGL.so.1.5.0" to "libGL.so.1",
        "usr/lib/libglapi.so.0.0.0" to "libglapi.so.0",
    )
    private val libraries = setOf(library, "libadrenotools.so", "libmain_hook.so", "libhook_impl.so",
        "libfile_redirect_hook.so", "libgsl_alloc_hook.so")
    private val paths = libraries.associateBy { "usr/lib/$it" } +
        ("usr/share/vulkan/icd.d/$manifest" to manifest)

    suspend fun prepare(context: Context, configured: String?): File? {
        val component = configured.orEmpty().trim().lowercase(Locale.ROOT)
        if (component !in components) return null
        val asset = "graphics_driver/$component.tzst"
        val archive = GraphicsDriverDownloader.ensureGraphicsDriverAvailable(context, component)
        val revision = ZipFile(context.applicationInfo.sourceDir).use { apk ->
            fun stamp(path: String) = apk.getEntry("assets/$path")?.let { "${it.crc}-${it.size}" }
                ?: File(context.applicationInfo.sourceDir).lastModified().toString()
            val wrapper = if (archive == null) "apk-${stamp(asset)}" else "cache-${archive.lastModified()}-${archive.length()}"
            "$wrapper-gl-${stamp(extras)}"
        }
        return install(context, component, revision, archive, asset)
    }

    @Synchronized
    private fun install(context: Context, component: String, revision: String, archive: File?, asset: String): File {
        val root = context.filesDir.resolve("buran/vulkan-wrappers").apply { mkdirs() }.canonicalFile
        val target = root.resolve("$component-$revision")
        if (ready(target)) return target

        val staging = Files.createTempDirectory(root.toPath(), ".installing-").toFile()
        try {
            fun extract(path: String, entries: Map<String, String>, cached: File? = null) =
                (cached?.inputStream()?.buffered() ?: context.assets.open(path)).use {
                    TarCompressorUtils.extractWithoutLinks(TarCompressorUtils.Type.ZSTD, it, staging) { file, size ->
                        val relative = staging.toPath().relativize(file.toPath().normalize()).toString()
                        entries[relative]?.takeIf { size in 1..64L * 1024 * 1024 }?.let(staging::resolve)
                    }
                }
            check(extract(asset, paths, archive) && extract(extras, openGl) && ready(staging)) {
                "Incomplete Vulkan/OpenGL package '$component'"
            }
            val icd = staging.resolve(manifest)
            val json = JSONObject(icd.readText())
            val config = json.getJSONObject("ICD")
            check(config.getString("library_path") == library) { "Invalid Vulkan wrapper manifest '$component'" }
            config.put("library_path", target.resolve(library).path)
            icd.writeText(json.toString())
            try {
                Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE)
            } catch (error: IOException) {
                if (!ready(target)) throw error
            }
            return target
        } finally {
            staging.deleteTreeNoFollow()
        }
    }

    private fun ready(directory: File): Boolean = (libraries + manifest + openGl.values).all {
        val file = directory.resolve(it)
        Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() > 0
    }
}
