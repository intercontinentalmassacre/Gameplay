package app.gamenative.localgames

import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.gamenative.BuildConfig
import app.gamenative.R
import app.gamenative.utils.downloader.ContainerFilesDownloader
import com.winlator.container.Container
import com.winlator.container.ContainerFiles
import com.winlator.container.ContainerManager
import com.winlator.contents.ContentProfile.ContentType
import com.winlator.contents.ContentsManager
import com.winlator.core.WineInfo
import com.winlator.core.DefaultVersion
import com.winlator.core.TarCompressorUtils
import com.winlator.xenvironment.ImageFs
import timber.log.Timber
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

internal object BuranInstalledProton {
    const val STEAM_CLIENT_PROTON = "proton-10.0-arm64ec-2"
    private val sharedVersion = Regex("proton-[0-9.]+(?:-[0-9]+)?-arm64ec(?:-[0-9]+)?")
    data class Selection(val version: String, val wine: File)

    fun configuredVersion(container: Container?): String? =
        container?.takeIf { it.containerVariant.equals(Container.BIONIC, true) }
            ?.wineVersion?.takeIf { it.startsWith("proton-", true) && "arm64ec" in it.lowercase() }

    fun resolve(context: Context, version: String, contents: ContentsManager = ContentsManager(context).also { it.syncContents() }): File? {
        val info = WineInfo.fromIdentifier(context, contents, version)
        if (!info.isArm64EC) return null
        val configured = info.path?.takeIf { it.isNotBlank() }?.let(::File)
        val shared = ImageFs.getSharedProtonDir(context)
        val knownShared = version.takeIf(sharedVersion::matches)?.let(shared::resolve)
        val files = context.filesDir.canonicalFile.toPath()
        val revisionless = version.substringBeforeLast("-").takeIf {
            version.matches(Regex("proton-[0-9.]+(?:-[0-9]+)?-arm64ec-[0-9]+"))
        }?.takeIf {
            // A registered pack in a revisionless directory must match the requested revision.
            contents.getProfileByEntryName(it) == null
        }?.let(shared::resolve)
        return listOfNotNull(configured, knownShared, revisionless).asSequence().map { it.canonicalFile }.firstOrNull { wine ->
            wine.toPath().startsWith(files) &&
                isAndroidArm64Executable(wine.resolve("bin/wine")) &&
                isAndroidArm64Executable(wine.resolve("bin/wineserver")) &&
                wine.resolve("lib/wine/aarch64-windows").isDirectory &&
                wine.resolve("lib/wine/i386-windows").isDirectory
        }
    }

    fun installedFallback(context: Context): Selection? {
        val contents = ContentsManager(context).also { it.syncContents() }
        // Winlator stores the revision in profile.json, outside the shared directory name.
        // Keep it in the identifier used for prefix keys and compatible Steam bridges.
        val registered = contents.getProfiles(ContentType.CONTENT_TYPE_PROTON).orEmpty()
            .filter { it.remoteUrl == null }
            .map { ContentsManager.getEntryName(it).substringAfter('-').lowercase() }
            .filter(sharedVersion::matches)
        val directories = ImageFs.getSharedProtonDir(context).list().orEmpty()
            .filter { sharedVersion.matches(it) && contents.getProfileByEntryName(it) == null }
        return (listOf(DefaultVersion.BIONIC_WINE_VERSION) + registered.sortedDescending() +
            STEAM_CLIENT_PROTON + directories.sortedDescending()).distinct().firstNotNullOfOrNull { version ->
            resolve(context, version, contents)?.let { Selection(version, it) }
        }
    }

    fun requireSelection(context: Context, version: String): Selection =
        Selection(version, resolve(context, version)
            ?: error(context.getString(R.string.buran_proton_not_installed, version)))

    fun attach(context: Context, appId: String, container: Container?, intent: Intent, proton: Selection) {
        val version = proton.version
        val key = MessageDigest.getInstance("SHA-256").digest("$appId\u0000$version".toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }
        val prefix = context.filesDir.resolve("buran-installed-proton/$key/.wine")
        val runtime = prepareRuntime(context, container, intent, proton, prefix)
        runtime.putBoolean("steamClient", false)
        intent.putExtra("steamBionicRuntime", runtime)
    }

    /** Steam stages its own Wine tree, but uses the same prefix and CPU/graphics setup. */
    fun prepareRuntime(
        context: Context, container: Container?, intent: Intent, proton: Selection, prefix: File,
    ): Bundle {
        val fex = BuranCpuPackages.fexSystem32(context, container)
            ?: error(context.getString(R.string.buran_proton_fex_unavailable))
        val wow = wowBox64(context, container)
        preparePrefix(context, proton.wine, proton.version, prefix, intent)
        configureBuranWineDesktop(prefix, intent.getBooleanExtra("wineDesktop", false), intent.getStringExtra(BURAN_SCREEN_SIZE))
        linkSteamSaves(prefix, intent)
        if (container?.rootDir != null) {
            BuranPhysXDependencies.reuse(container, prefix)
            reuseVc80(container, prefix)
        }
        BuranGraphicsPackages.attachInstalledProtonFallback(context, intent)
        return Bundle().apply {
            putString("wineRoot", proton.wine.path)
            putString("prefix", prefix.path)
            ImageFs.find(context).libDir.resolve(BuildConfig.PRELOAD_BIONIC_SO).takeIf { it.isFile }?.let {
                putString("wineWxLibrary", it.path)
            }
            putString("fexSystem32", fex.path)
            putStringArrayList("cpuEnvironment", BuranCpuPackages.cpuEnvironment(context, container, wow != null))
            wow?.let { putString("wowBox64", it.path) }
            intent.getBundleExtra(BuranGraphicsPackages.EXTRA)?.let { putBundle(BuranGraphicsPackages.EXTRA, it) }
        }
    }

    private fun reuseVc80(container: Container, prefix: File) {
        val roots = listOfNotNull(ContainerFiles.upperDir(container), ContainerFiles.lowerDir(container))
        for (relative in listOf("drive_c/windows/winsxs", "drive_c/windows/winsxs/manifests")) {
            val destination = prefix.resolve(relative)
            check(destination.canonicalFile.toPath().startsWith(prefix.canonicalFile.toPath()))
            for (root in roots) {
                val source = root.resolve(relative)
                if (!source.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())) continue
                for (entry in source.listFiles().orEmpty()) {
                    if (!entry.name.startsWith("x86_microsoft.vc80.crt_", true)) continue
                    if (ContainerFiles.resolve(container, "$relative/${entry.name}") != entry) continue
                    if (Files.isSymbolicLink(entry.toPath())) continue
                    Files.createDirectories(destination.toPath())
                    BuranPrivatePrefixFiles.copySeed(entry.toPath(), destination.resolve(entry.name).toPath())
                }
            }
        }
    }

    fun attachCasefoldProjection(context: Context, intent: Intent): Closeable? {
        if (intent.getIntExtra("steamAppId", 0) != 335320) return null
        val runtime = intent.getBundleExtra("steamBionicRuntime") ?: return null
        val root = intent.getStringExtra("gameDirectory")?.let(::File)?.toPath() ?: return null
        val gui = root.resolve("Mods/Bos/Gui")
        if (!Files.isDirectory(gui, NOFOLLOW_LINKS)) return null
        var staging: Path? = null
        try {
            val workspace = Files.createTempDirectory(context.cacheDir.toPath(), "buran-bos-")
            staging = workspace
            val process = ProcessBuilder("/system/bin/chattr", "+F", workspace.toString())
                .redirectOutput(File("/dev/null")).redirectError(File("/dev/null")).start()
            if (process.waitFor() != 0) throw IOException("Could not enable casefolding")

            fun project(source: Path, target: Path) {
                Files.newDirectoryStream(source).use { entries ->
                    for (entry in entries) {
                        val output = target.resolve(entry.fileName)
                        val guiAsset = entry.startsWith(gui)
                        val launcher = source == root && entry.fileName.toString().equals("BoS.exe", true)
                        // Keep writable folders such as Saves and Settings in the installed game.
                        when {
                            Files.isDirectory(entry, NOFOLLOW_LINKS) && (gui.startsWith(entry) || guiAsset) -> {
                                Files.createDirectory(output)
                                project(entry, output)
                            }
                            Files.isRegularFile(entry, NOFOLLOW_LINKS) && (guiAsset || launcher) ->
                                try {
                                    Files.createLink(output, entry)
                                } catch (_: IOException) {
                                    // Removable storage can be on a different filesystem from the casefold workspace.
                                    Files.copy(entry, output, NOFOLLOW_LINKS)
                                }
                            else -> Files.createSymbolicLink(output, entry)
                        }
                    }
                }
            }
            project(root, workspace)
            runtime.putString("gameProjection", workspace.toString())
            intent.putExtra("steamBionicRuntime", runtime)
            staging = null
            return Closeable { runCatching { deleteTree(workspace) } }
        } catch (error: IOException) {
            Timber.w(error, "Could not prepare Bet On Soldier casefold projection")
            return null
        } finally {
            staging?.let { runCatching { deleteTree(it) } }
        }
    }

    internal fun usesWowBox64(emulator: String?): Boolean =
        !emulator.isNullOrBlank() && !emulator.trim().equals(Container.DEFAULT_EMULATOR, ignoreCase = true)

    private fun wowBox64(context: Context, container: Container?): File? {
        if (container == null || !usesWowBox64(container.emulator)) return null
        return BuranCpuPackages.wowBox64(context, container)
            ?: error(context.getString(R.string.buran_proton_wowbox_unavailable))
    }

    @Synchronized
    internal fun preparePrefix(context: Context, wine: File, version: String, prefix: File, intent: Intent) {
        val failure = context.getString(R.string.buran_proton_prefix_seed_unavailable, version)
        val completionMarker = ".buran-offline-seed-v2"
        check(!Files.isSymbolicLink(prefix.toPath())) { failure }
        if (prefix.resolve(completionMarker).isFile && hasBootFiles(prefix)) {
            BuranPrivatePrefixFiles.setPrivateDrives(prefix)
            return
        }
        val owner = checkNotNull(prefix.parentFile)
        check(owner.isDirectory || owner.mkdirs()) { failure }
        val staging = Files.createTempDirectory(owner.toPath(), ".prefix-seed-").toFile()
        try {
            val seeded = staging.resolve(".wine")
            val base = sequenceOf(wine.resolve("base_prefix/.wine"), wine.resolve("base_prefix"))
                .map { it.canonicalFile }
                .firstOrNull { it.toPath().startsWith(wine.toPath()) && hasBootFiles(it) }
            if (base != null) {
                BuranPrivatePrefixFiles.copySeed(base.toPath(), seeded.toPath())
            } else {
                val cache = context.filesDir.resolve(ContainerFilesDownloader.CONTAINER_FILES_CACHE_DIR)
                val cached = cache.resolve("${version}_container_pattern.tzst")
                var extracted = ContainerManager.stageInstalledArm64EcPrefix(wine, staging)
                if (!extracted && cached.isFile && cached.length() > 0) {
                    deleteTree(staging.toPath())
                    check(staging.mkdir()) { failure }
                    extracted = ContainerManager.extractPrivatePrefixFiles(TarCompressorUtils.Type.ZSTD, cached, staging) &&
                        ContainerManager.expandInstalledArm64EcPrefix(wine, staging)
                }
                if (!extracted && hasBootFiles(prefix)) {
                    BuranPrivatePrefixFiles.setPrivateDrives(prefix)
                    return
                }
                check(extracted) { failure }
            }
            check(seeded.canonicalFile.parentFile == staging.canonicalFile && hasBootFiles(seeded)) { failure }

            if (!Files.exists(prefix.toPath(), NOFOLLOW_LINKS)) {
                linkSteamSaves(seeded, intent, template = true)
                BuranPrivatePrefixFiles.setPrivateDrives(seeded)
                check(seeded.resolve(completionMarker).createNewFile()) { failure }
                Files.move(seeded.toPath(), prefix.toPath(), ATOMIC_MOVE)
            } else {
                // An earlier Wineboot may have written user files or registry state before failing.
                // Fill gaps from the template without replacing any existing save or following its links.
                BuranPrivatePrefixFiles.copySeed(seeded.toPath(), prefix.toPath())
                BuranPrivatePrefixFiles.setPrivateDrives(prefix)
            }
            check(hasBootFiles(prefix)) { failure }
            val marker = prefix.resolve(completionMarker)
            check(marker.isFile || marker.createNewFile()) { failure }
        } finally {
            deleteTree(staging.toPath())
        }
    }

    private fun hasBootFiles(prefix: File): Boolean =
        listOf("system.reg", "user.reg", "drive_c/windows/system32/kernelbase.dll", "drive_c/windows/syswow64/kernelbase.dll")
            .all { name -> prefix.resolve(name).let { it.isFile && it.length() > 0 } }

    private fun deleteTree(root: Path) {
        Files.walk(root).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    internal fun linkSteamSaves(prefix: File, intent: Intent, template: Boolean = false) {
        fun link(relative: String, source: File) {
            if (!source.isDirectory) return
            val target = prefix.resolve(relative)
            check(target.parentFile.canonicalFile.toPath().startsWith(prefix.canonicalFile.toPath()))
            if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(target.toPath()) && target.canonicalFile == source.canonicalFile) return
                // An existing local save should never disappear when a profile is linked.
                if (template) deleteTree(target.toPath()) else {
                    check(target.isDirectory && !Files.isSymbolicLink(target.toPath()) && target.list().orEmpty().isEmpty())
                    Files.delete(target.toPath())
                }
            }
            target.parentFile.mkdirs()
            Files.createSymbolicLink(target.toPath(), source.canonicalFile.toPath())
        }
        intent.getStringExtra("steamUserDirectory")?.let { path ->
            for (folder in listOf("AppData/Local", "AppData/LocalLow", "AppData/Roaming", "Documents", "Saved Games")) {
                link("drive_c/users/${ImageFs.USER}/$folder", File(path, folder))
            }
        }
        intent.getStringExtra("steamRemoteDirectory")?.let { path ->
            val remote = File(path)
            val app = remote.parentFile?.name ?: return@let
            val account = remote.parentFile?.parentFile?.name ?: return@let
            if (app.toIntOrNull() == intent.getIntExtra("steamAppId", 0) &&
                (account.toLongOrNull() ?: 0) > 0
            ) {
                link("drive_c/Program Files (x86)/Steam/userdata/$account/$app/remote", remote)
            }
        }
    }

    /** Check the loader rather than trusting a file extension or a pack's display name. */
    private fun isAndroidArm64Executable(file: File): Boolean {
        if (!file.isFile || !file.canExecute()) return false
        return runCatching {
            RandomAccessFile(file, "r").use { executable ->
                fun read(offset: Long, size: Int): ByteBuffer {
                    executable.seek(offset)
                    val bytes = ByteArray(size)
                    executable.readFully(bytes)
                    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                }
                val elf = read(0, 64)
                if (elf.getInt(0) != 0x464c457f || elf.get(4).toInt() != 2 ||
                    elf.get(5).toInt() != 1 || elf.getShort(18).toInt() != 183
                ) return false
                val programHeaderOffset = elf.getLong(32)
                val entrySize = elf.getShort(54).toInt() and 0xffff
                val entryCount = elf.getShort(56).toInt() and 0xffff
                if (programHeaderOffset < 64 || entrySize < 56 || entryCount !in 1..512 ||
                    programHeaderOffset > executable.length() - entrySize.toLong() * entryCount
                ) return false
                for (index in 0 until entryCount) {
                    val header = read(programHeaderOffset + entrySize.toLong() * index, 56)
                    if (header.getInt(0) != 3) continue
                    val size = header.getLong(32)
                    if (size !in 1..256) return false
                    val interpreter = String(read(header.getLong(8), size.toInt()).array()).trimEnd('\u0000')
                    return interpreter == "/system/bin/linker64" || interpreter == "/apex/com.android.runtime/bin/linker64"
                }
                false
            }
        }.getOrDefault(false)
    }
}
