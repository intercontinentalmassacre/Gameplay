package app.gamenative.neuralscale

import android.content.Context
import app.gamenative.utils.ContainerUtils
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import org.json.JSONArray
import org.json.JSONObject

/** Upscaler rules from GameNative 1c10e136. Results stay in this container. */
internal object UpscalerDetection {
    private val rules = mapOf(
        "AMD_FidelityFX_FSR2" to Regex("""ffx_fsr2_api_x(?:64|86)\.dll$""", RegexOption.IGNORE_CASE),
        "AMD_FidelityFX_SDK" to Regex("""amd_fidelityfx_(?:dx12|vk)\.dll$""", RegexOption.IGNORE_CASE),
        "AMD_FSR_FrameGen" to Regex("""amd_fidelityfx_framegeneration_dx12\.dll$""", RegexOption.IGNORE_CASE),
        "AMD_FSR_RayRegen" to Regex("""amd_fidelityfx_denoiser_dx12\.dll$""", RegexOption.IGNORE_CASE),
        "AMD_FSR_SDK" to Regex("""amd_fidelityfx_loader_dx12\.dll$""", RegexOption.IGNORE_CASE),
        "AMD_FSR_Upscaling" to Regex("""amd_fidelityfx_upscaler_dx12\.dll$""", RegexOption.IGNORE_CASE),
        "Intel_XeSS" to Regex("""(?:ig|lib)xess\.dll$""", RegexOption.IGNORE_CASE),
        "NVIDIA_DLSS" to Regex("""(?:sl\.|nvngx_)dlss\.dll$""", RegexOption.IGNORE_CASE),
        "NVIDIA_DLSS_FrameGen" to Regex("""(?:sl\.dlss_g|nvngx_dlssg)\.dll$""", RegexOption.IGNORE_CASE),
    )

    fun scan(context: Context, id: String) {
        val container = runCatching { ContainerUtils.getContainer(context, id) }.getOrNull() ?: return
        val root = ContainerUtils.getADrivePath(container.drives)?.let(::File) ?: return
        if (!root.isDirectory || root.parentFile == null) return
        val output = File(container.rootDir, "file_detection.json")
        runCatching {
            val matches = mutableSetOf<String>()
            Files.walk(root.toPath(), 12).use { paths ->
                var count = 0
                for (file in paths.iterator()) {
                    if (++count > 200000) return
                    val name = file.fileName.toString()
                    if (!name.endsWith(".dll", true) || !Files.isRegularFile(file, NOFOLLOW_LINKS)) continue
                    rules.forEach { (sdk, regex) -> if (regex.matches(name)) matches.add(sdk) }
                }
            }
            val temp = File.createTempFile("upscaler-", ".tmp", output.parentFile)
            try {
                temp.writeText(JSONObject().put("sdks", JSONArray(matches)).toString())
                Files.move(temp.toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } finally { temp.delete() }
        }.onFailure { timber.log.Timber.w(it, "Could not detect game upscalers") }
    }
}
