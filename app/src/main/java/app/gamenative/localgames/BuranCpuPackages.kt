package app.gamenative.localgames

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.winlator.box86_64.Box86_64PresetManager
import com.winlator.container.Container
import com.winlator.container.ContainerFiles
import com.winlator.contents.ContentProfile
import com.winlator.contents.ContentProfile.ContentType
import com.winlator.contents.ContentsManager
import com.winlator.core.DefaultVersion
import com.winlator.core.GPUInformation
import com.winlator.core.TarCompressorUtils
import com.winlator.core.envvars.EnvVars
import com.winlator.fexcore.FEXCorePreset
import com.winlator.fexcore.FEXCorePresetManager
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

internal object BuranCpuPackages {
    const val EXTRA = "buranCpuPackages"
    private val boxOption = Regex("BOX64_(DYNAREC(_[A-Z0-9_]+)?|NOBANNER|X11GLX|AVX|UNITYPLAYER|MMAP32)")
    private val fexOption = Regex("FEX_[A-Z0-9_]+")
    private val cpuVersion = Regex("[A-Za-z0-9][A-Za-z0-9._+~-]{0,79}")
    private val fexNames = setOf("libwow64fex.dll", "libarm64ecfex.dll")
    private const val WOWBOX_DLL = "wowbox64.dll"

    fun cpuEnvironment(context: Context, container: Container?, wowBox: Boolean): ArrayList<String> {
        val options = if (wowBox) EnvVars().apply {
            put("BOX64_NOBANNER", "1")
            put("BOX64_DYNAREC", "1")
            Box86_64PresetManager.applyBox64Preset(this, context, requireNotNull(container).box64Preset)
            if (GPUInformation.getRenderer(context).contains("Mali")) put("BOX64_MMAP32", "0")
        } else {
            val preset = container?.getFEXCorePreset().orEmpty().ifBlank { FEXCorePreset.INTERMEDIATE }
            FEXCorePresetManager.getEnvVars(context, preset)
        }
        options.putAll(EnvVars(container?.envVars.orEmpty()))
        val allowed = if (wowBox) boxOption else fexOption
        return options.filter { allowed.matches(it) }.mapNotNullTo(ArrayList()) { name ->
            options.get(name).takeUnless { it.any(Char::isISOControl) }?.let { "$name=$it" }
        }
    }

    fun attach(context: Context, container: Container?, intent: Intent) {
        if (container == null) return
        val contents = ContentsManager(context).apply { syncContents() }
        val fex = if (container.emulator.equals("FEXCore", ignoreCase = true)) {
            fexSystem32(context, container, contents)
        } else null
        val box = sources(context, contents, ContentType.CONTENT_TYPE_BOX64, container.box64Version,
            "box64", setOf("box64"))["box64"]
        if (fex != null || box != null) intent.putExtra(EXTRA, Bundle().apply {
            fex?.let { putString("fexSystem32", it.path) }
            box?.let { putString("box64", it.path) }
        })
    }

    fun fexSystem32(context: Context, container: Container?): File? =
        fexSystem32(context, container, ContentsManager(context).apply { syncContents() })

    private fun fexSystem32(context: Context, container: Container?, contents: ContentsManager): File? {
        val version = container?.getFEXCoreVersion().orEmpty().ifBlank { DefaultVersion.FEXCORE }
        if (!cpuVersion.matches(version)) return null
        val profile = profile(contents, ContentType.CONTENT_TYPE_FEXCORE, version)
            ?: return bundledCpu(context, "fexcore", version, fexNames)
        val files = sources(context, profile, "fexcore", fexNames)
        return fexDirectory { files[it] }
            ?: container?.takeIf { it.getExtra("fexcoreVersion") == version }?.let {
                fexDirectory { name -> prefixCpuFile(it, name) }
            }
    }

    private fun fexDirectory(find: (String) -> File?): File? {
        val wow64 = find("libwow64fex.dll") ?: return null
        val arm64ec = find("libarm64ecfex.dll") ?: return null
        return wow64.parentFile.takeIf {
            it == arm64ec.parentFile && wow64.name == "libwow64fex.dll" && arm64ec.name == "libarm64ecfex.dll"
        }
    }

    fun wowBox64(context: Context, container: Container): File? {
        val version = container.box64Version
        if (!cpuVersion.matches(version)) return null
        val contents = ContentsManager(context).apply { syncContents() }
        val profile = profile(contents, ContentType.CONTENT_TYPE_WOWBOX64, version)
            ?: return bundledCpu(context, "wowbox64", version, setOf(WOWBOX_DLL))?.resolve(WOWBOX_DLL)
        return sources(context, profile, "wowbox64", setOf(WOWBOX_DLL))[WOWBOX_DLL]
    }

    private fun prefixCpuFile(container: Container, name: String): File? {
        val file = ContainerFiles.resolve(container, "drive_c/windows/system32/$name") ?: return null
        val roots = listOfNotNull(ContainerFiles.upperDir(container), ContainerFiles.lowerDir(container))
        val canonical = file.canonicalFile
        return canonical.takeIf { usable(it) && roots.any { root -> it.toPath().startsWith(root.canonicalFile.toPath()) } }
    }

    @Synchronized
    private fun bundledCpu(context: Context, component: String, version: String, names: Set<String>): File? {
        val asset = "$component-$version.tzst"
        if (asset !in context.assets.list(component).orEmpty()) return null
        val parent = context.filesDir.resolve("buran/$component-selected").apply { mkdirs() }
        val output = parent.resolve("$version-${File(context.applicationInfo.sourceDir).lastModified()}")
        if (Files.exists(output.toPath(), NOFOLLOW_LINKS)) {
            return output.takeIf { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) && names.all { name -> usable(it.resolve(name)) } }
        }
        val staging = Files.createTempDirectory(parent.toPath(), ".$component-").toFile()
        try {
            val ok = context.assets.open("$component/$asset").use {
                TarCompressorUtils.extractWithoutLinks(TarCompressorUtils.Type.ZSTD, it, staging) { file, size ->
                    staging.resolve(file.name).takeIf { dest -> file.name in names && size in 1..64L * 1024 * 1024 &&
                        file.toPath().normalize() == dest.toPath() }
                }
            }
            if (!ok || !names.all { usable(staging.resolve(it)) }) return null
            Files.move(staging.toPath(), output.toPath(), ATOMIC_MOVE)
            return output
        } finally {
            staging.deleteTreeNoFollow()
        }
    }

    private fun sources(
        context: Context,
        contents: ContentsManager,
        type: ContentType,
        version: String,
        alternate: String,
        required: Set<String>,
    ): Map<String, File> {
        return profile(contents, type, version)?.let { sources(context, it, alternate, required) }.orEmpty()
    }

    private fun profile(contents: ContentsManager, type: ContentType, version: String): ContentProfile? =
        contents.getProfileByEntryName("$type-$version")?.takeIf { it.type == type }

    private fun sources(
        context: Context, profile: ContentProfile, alternate: String, required: Set<String>,
    ): Map<String, File> {
        val installed = ContentsManager.getInstallDir(context, profile)
        val alternateRoot = ContentsManager.getContentDir(context).resolve(alternate).resolve(profile.verName)
        return sequenceOf(installed, alternateRoot).filter { it.isDirectory }.map { root ->
            filesIn(profile, root.canonicalFile)
        }.firstOrNull { it.keys.containsAll(required) }.orEmpty()
    }

    private fun filesIn(profile: ContentProfile, root: File): Map<String, File> = buildMap {
        for (file in profile.fileList.orEmpty()) {
            val source = root.resolve(file.source).canonicalFile
            if (usable(source) && source.toPath().startsWith(root.toPath())) {
                put(file.target.replace('\\', '/').substringAfterLast('/').lowercase(), source)
            }
        }
    }

    private fun usable(file: File): Boolean =
        Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.canRead() && file.length() > 0
}
