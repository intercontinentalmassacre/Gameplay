package app.gamenative.localgames

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import app.gamenative.shadercache.FossilizeManager
import app.gamenative.utils.ManifestComponentHelper
import app.gamenative.utils.ManifestContentTypes
import app.gamenative.utils.ManifestRepository
import app.gamenative.utils.downloader.DXWrapperDownloader
import com.winlator.container.Container
import com.winlator.contents.AdrenotoolsManager
import com.winlator.contents.ContentProfile
import com.winlator.contents.ContentsManager
import com.winlator.core.DXVKHelper
import com.winlator.core.DefaultVersion
import com.winlator.core.GPUInformation
import com.winlator.core.KeyValueSet
import com.winlator.core.TarCompressorUtils
import com.winlator.core.envvars.EnvVars
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Shares selected installed packages with the embedded runtime without modifying them. */
internal object BuranGraphicsPackages {
    const val EXTRA = "buranGraphics"

    suspend fun attach(context: Context, container: Container?, intent: Intent) = withContext(Dispatchers.IO) {
        if (container == null) return@withContext
        val graphics = Bundle()
        if (container.getExtra("hybridX64").toBoolean()) graphics.putBoolean("hybridX64", true)
        val backend = app.gamenative.neuralscale.NeuralscaleSettings.backend(container)
        if (backend != "off" || context.filesDir.resolve("neuralscale/dll").isDirectory) {
            graphics.putString("neuralscaleBackend", backend)
        }
        if (container.getExtra(FossilizeManager.EXTRA_ENABLED).toBoolean()) {
            graphics.putBoolean(FossilizeManager.EXTRA_ENABLED, true)
        }
        val wrapper = container.dxWrapper.orEmpty()
        val rawDriverConfig = container.graphicsDriverConfig.orEmpty()
        val blacklist = extensionBlacklist.find(rawDriverConfig)?.groupValues?.get(1).orEmpty()
        // KeyValueSet uses commas between fields, including inside the legacy extension list.
        val driverConfig = KeyValueSet(rawDriverConfig.replace("blacklistedExtensions=$blacklist",
            "blacklistedExtensions=${blacklist.replace(',', '|')}"))
        val driver = driverConfig.get("version", DefaultVersion.WRAPPER).trim().ifEmpty { DefaultVersion.WRAPPER }
        BuranVulkanWrapper.prepare(context, container.graphicsDriver)?.let {
            graphics.putString("vulkanWrapperDirectory", it.path)
        }
        if (wrapper.equals("dxvk", ignoreCase = true) || wrapper.startsWith("dxvk-", ignoreCase = true)) {
            val dxvkConfig = DXVKHelper.parseConfig(container.dxWrapperConfig)
            val version = dxvkConfig.get("version").orEmpty()
            val contents = ContentsManager(context).apply { syncContents() }
            val selectedVersion = ManifestComponentHelper.selectedDxvkVersion(wrapper, version).orEmpty()
            val selected = contents.getProfileByEntryName("DXVK-$selectedVersion")
                ?: contents.getProfiles(ContentProfile.ContentType.CONTENT_TYPE_DXVK).orEmpty().firstOrNull {
                    it.verName.equals(selectedVersion, ignoreCase = true)
                }
            fun packageFiles(profile: ContentProfile, libraries: Set<String>): List<String> {
                val install = ContentsManager.getInstallDir(context, profile).canonicalFile
                val root = ContentsManager.getContentTypeDir(context, profile.type).canonicalFile
                if (install.parentFile == root) {
                    val files = profile.fileList.orEmpty().mapNotNull { file ->
                        val target = file.target.orEmpty()
                        val folder = when (target.substringBefore('/')) {
                            "\${system32}" -> "system32"
                            "\${syswow64}" -> "syswow64"
                            else -> return@mapNotNull null
                        }
                        val name = target.substringAfter('/')
                        if (name !in libraries) return@mapNotNull null
                        val source = install.resolve(file.source.orEmpty()).canonicalFile
                        if (!source.isFile || !source.toPath().startsWith(install.toPath())) return@mapNotNull null
                        "$folder/$name=${source.path}"
                    }
                    return files
                }
                return emptyList()
            }
            if (selected?.type == ContentProfile.ContentType.CONTENT_TYPE_DXVK) {
                val files = packageFiles(selected, dxvkLibraries)
                if (files.isNotEmpty()) graphics.putStringArrayList("dxvkFiles", ArrayList(files))
            }
            if (!graphics.containsKey("dxvkFiles")) {
                val files = if (selectedVersion.matches(componentVersion)) {
                    wrapperDlls(context, "dxvk-$selectedVersion", dxvkLibraries)
                } else emptyList()
                if (files.isNotEmpty()) graphics.putStringArrayList("dxvkFiles", ArrayList(files))
            }
            check(selectedVersion.isBlank() || graphics.containsKey("dxvkFiles")) {
                context.getString(app.gamenative.R.string.buran_dxvk_unavailable, selectedVersion)
            }
            if (graphics.containsKey("dxvkFiles")) {
                val dxvk = graphics.getStringArrayList("dxvkFiles").orEmpty()
                val targets = dxvk.mapTo(hashSetOf()) { it.substringBefore('=') }
                if (listOf("system32", "syswow64").any { "$it/d3d11.dll" in targets && "$it/dxgi.dll" in targets }) {
                    val d8vk = wrapperDlls(context, "d8vk-${DefaultVersion.D8VK}", setOf("d3d8.dll"))
                    val files = (dxvk + d8vk).associateBy { it.substringBefore('=') }.values
                    graphics.putStringArrayList("dxvkFiles", ArrayList(files))
                }
                val vkd3d = dxvkConfig.get("vkd3dVersion").orEmpty()
                if (vkd3d.isNotBlank()) {
                    val profile = contents.getProfileByEntryName("VKD3D-$vkd3d")
                        ?: contents.getProfiles(ContentProfile.ContentType.CONTENT_TYPE_VKD3D).orEmpty()
                            .firstOrNull { it.verName == vkd3d }
                    if (profile?.type == ContentProfile.ContentType.CONTENT_TYPE_VKD3D) {
                        val files = packageFiles(profile, setOf("d3d12.dll", "d3d12core.dll"))
                        graphics.getStringArrayList("dxvkFiles")?.addAll(files)
                    }
                }
                graphics.putString("dxvkVersion", selectedVersion)
                val env = dxvkEnvironment(dxvkConfig, container.envVars)
                graphics.putBundle("dxvkEnvironment", Bundle().apply {
                    env.forEach { name -> putString(name, env.get(name)) }
                })
                if (driver.contains("turnip", ignoreCase = true) && driverConfig.get("adrenotoolsTurnip", "1") == "0") {
                    graphics.putBoolean("directFreedreno", true)
                }
            }
        }

        val mode = driverConfig.get("presentMode").trim().lowercase(Locale.ROOT)
        if (mode in setOf("immediate", "mailbox", "fifo", "relaxed")) graphics.putString("presentMode", mode)
        graphics.putBoolean("useDRI3", container.isUseDRI3)
        val env = EnvVars(container.envVars)
        val disablePresentWait = env.get("WRAPPER_DISABLE_PRESENT_WAIT").ifEmpty {
            driverConfig.get("disablePresentWait").takeIf { it == "1" }.orEmpty()
        }
        val configuredBlacklist = if (env.has("WRAPPER_EXTENSION_BLACKLIST")) env.get("WRAPPER_EXTENSION_BLACKLIST") else blacklist
        val wsiDebug = env.get("MESA_VK_WSI_DEBUG").ifEmpty {
            if (driverConfig.get("syncFrame").ifEmpty { driverConfig.get("frameSync") } == "1") "forcesync" else ""
        }
        if (configuredBlacklist.isNotBlank()) graphics.putString("wrapperExtensionBlacklist", configuredBlacklist)
        if (disablePresentWait.isNotBlank()) graphics.putString("wrapperDisablePresentWait", disablePresentWait)
        if (env.has("NO_PRESENT_WAIT")) graphics.putString("wrapperNoPresentWait", env.get("NO_PRESENT_WAIT"))
        if (wsiDebug.isNotBlank()) graphics.putString("wsiDebug", wsiDebug)
        if (driver.equals(AdrenotoolsManager.SYSTEM_DRIVER_ID, ignoreCase = true)) {
            graphics.putBoolean("systemDriver", true)
        } else {
            val manager = AdrenotoolsManager(context)
            val directory = manager.prepareDriverDirectory(driver) ?: run {
                val entries = ManifestRepository.loadCachedOrBundledManifest(context)
                    .items[ManifestContentTypes.DRIVER].orEmpty()
                ManifestComponentHelper.findManifestEntryForVersion(driver, entries)?.id?.takeUnless { it == driver }?.let(manager::prepareDriverDirectory)
            }
            directory?.let { graphics.putString("turnipDirectory", it.path) }
        }
        if (!graphics.isEmpty) intent.putExtra(EXTRA, graphics)
    }

    internal fun dxvkEnvironment(config: KeyValueSet, containerEnv: String?): EnvVars {
        val result = EnvVars()
        DXVKHelper.setConfiguredEnvVars(config, result)
        val overrides = EnvVars(containerEnv)
        for (name in listOf("DXVK_ASYNC", "DXVK_GPLASYNCCACHE", "DXVK_STATE_CACHE",
            "DXVK_CONFIG", "DXVK_FEATURE_LEVEL", "DXVK_FRAME_RATE")) {
            if (overrides.has(name)) result.put(name, overrides.get(name))
        }
        return result
    }

    private suspend fun wrapperDlls(context: Context, componentId: String, libraries: Set<String>): List<String> {
        val archive = DXWrapperDownloader.ensureDXWrapperAvailable(context, componentId)
        val name = "$componentId.tzst"
        if (archive == null && !context.assets.list("dxwrapper").orEmpty().contains(name)) return emptyList()
        return extractWrapperDlls(context, name, archive, libraries)
    }

    @Synchronized
    private fun extractWrapperDlls(context: Context, name: String, archive: File?, libraries: Set<String>): List<String> {
        val revision = if (archive == null) "apk-${File(context.applicationInfo.sourceDir).lastModified()}"
            else "cache-${archive.lastModified()}-${archive.length()}"
        val root = context.filesDir.resolve("buran/dxvk-selected").apply { mkdirs() }.canonicalFile
        val target = root.resolve("$name-$revision")
        val paths = listOf("system32", "syswow64").flatMap { folder -> libraries.map { "$folder/$it" } }
        fun mappings(directory: File) = paths.mapNotNull { path ->
            val file = directory.resolve(path)
            if (Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) "$path=${file.path}" else null
        }
        if (target.isDirectory) return mappings(target)
        val staging = Files.createTempDirectory(root.toPath(), ".dxvk-").toFile()
        try {
            staging.resolve("system32").mkdir()
            staging.resolve("syswow64").mkdir()
            val input = archive?.inputStream()?.buffered() ?: context.assets.open("dxwrapper/$name")
            val ok = input.use {
                TarCompressorUtils.extractWithoutLinks(TarCompressorUtils.Type.ZSTD, it, staging) { file, size ->
                    val relative = file.toPath().normalize().takeIf { path -> path.startsWith(staging.toPath()) }
                        ?.let { path -> staging.toPath().relativize(path).toString() }
                    relative?.takeIf { path -> path in paths && size in 1..32L * 1024 * 1024 }?.let(staging::resolve)
                }
            }
            if (!ok || mappings(staging).isEmpty()) return emptyList()
            Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE)
            return mappings(target)
        } finally {
            staging.deleteTreeNoFollow()
        }
    }

    /** A local default for Android Proton when the container has no usable selected driver. */
    fun attachInstalledProtonFallback(context: Context, intent: Intent) {
        val graphics = intent.getBundleExtra(EXTRA) ?: Bundle()
        if (graphics.containsKey("turnipDirectory") || graphics.getBoolean("systemDriver")) return
        val renderer = GPUInformation.getRenderer(context).orEmpty().lowercase(Locale.ROOT)
        val gpu = Regex("""adreno[^0-9]*([67][0-9]{2})\b""").find(renderer)?.groupValues?.get(1) ?: return
        val root = context.filesDir.resolve("contents/adrenotools").canonicalFile
        val manager = AdrenotoolsManager(context)
        val familyHint = if (gpu == "740") "sd8gen2" else null
        val candidates = manager.enumarateInstalledDrivers().mapNotNull { id ->
            val directory = root.resolve(id).canonicalFile
            val library = manager.getLibraryName(id)
            val metadata = directory.resolve("meta.json")
            if (directory.parentFile != root || !directory.isDirectory || library.isBlank() ||
                directory.resolve(library).canonicalFile.parentFile != directory || !directory.resolve(library).isFile ||
                !metadata.isFile || metadata.length() !in 1..65536
            ) return@mapNotNull null
            val data = runCatching { JSONObject(metadata.readText()) }.getOrNull() ?: return@mapNotNull null
            val minApi = data.optInt("minApi", -1)
            if (minApi !in 1..Build.VERSION.SDK_INT) return@mapNotNull null
            val label = "$id ${data.optString("name")} ${data.optString("description")}".lowercase(Locale.ROOT)
            if (!label.contains("turnip") && library != "vulkan.freedreno.so") return@mapNotNull null
            val compact = label.filter(Char::isLetterOrDigit)
            val namedGpu = Regex("""\b(?:adreno\s*|a)([678][0-9]{2})\b""").find(label)?.groupValues?.get(1)
            val rank = when {
                namedGpu != null && namedGpu != gpu -> return@mapNotNull null
                "sd8gen2" in compact && gpu != "740" -> return@mapNotNull null
                "sd8gen3" in compact && gpu != "750" -> return@mapNotNull null
                "gen8" in compact || "a8xx" in compact || "8elite" in compact -> return@mapNotNull null
                namedGpu == gpu || (familyHint != null && familyHint in compact) -> 0
                else -> 1
            }
            rank to directory
        }
        val chosen = candidates.sortedWith(compareBy<Pair<Int, File>> { it.first }.thenBy { it.second.name }).firstOrNull()
        if (chosen != null) {
            graphics.putString("turnipDirectory", chosen.second.path)
            intent.putExtra(EXTRA, graphics)
        }
    }

    private val componentVersion = Regex("(?:async-)?[0-9][A-Za-z0-9._+-]{0,79}")
    private val extensionBlacklist = Regex("(?:^|,)blacklistedExtensions=(VK_[A-Za-z0-9_]+(?:,VK_[A-Za-z0-9_]+)*)")
    private val dxvkLibraries = setOf("d3d8.dll", "d3d9.dll", "d3d10core.dll", "d3d11.dll", "dxgi.dll")
}
