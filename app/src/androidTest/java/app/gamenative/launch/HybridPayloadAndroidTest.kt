package app.gamenative.launch

import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.service.HeadlessSteam
import app.gamenative.service.rockstar.RockstarHelperArchive
import app.gamenative.service.ubisoft.UbisoftHelperArchive
import com.winlator.core.TarCompressorUtils
import com.winlator.xenvironment.components.LinuxFexHybrid
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Stage release archives in cache/gncheck1c10 and pass -e hybridPayload true. */
class HybridPayloadAndroidTest {
    @Test fun verifyReleasePayloads() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("hybridPayload") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archives = context.cacheDir.resolve("gncheck1c10")
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "hybrid-test").toFile()
        fun unpack(name: String, dest: File) {
            dest.mkdirs()
            assertTrue(name, TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archives.resolve(name), dest))
        }
        try {
            RockstarHelperArchive.ensureExtracted(root) { archives.resolve(RockstarHelperArchive.ARCHIVE).inputStream() }
            UbisoftHelperArchive.ensureExtracted(root) { archives.resolve(UbisoftHelperArchive.ARCHIVE).inputStream() }
            unpack(HeadlessSteam.ARCHIVE, root.resolve("steam"))
            assertTrue(root.resolve("steam/home/xuser/.wine/drive_c/Program Files (x86)/Steam/steam.exe").isFile)
            val proton = root.resolve("proton")
            unpack("proton-11.0-3-arm64ec-3.wcp", proton)
            assertEquals("56dbfe5263", LinuxFexHybrid.wineCommit(proton))
            assertTrue(LinuxFexHybrid.isSupportedProton(proton))
            val layout = LinuxFexHybrid.layout(root, File(context.applicationInfo.nativeLibraryDir), "56dbfe5263")
            unpack("x64-guest-runtime-20261209.tzst", layout.root)
            unpack("x64-guest-wine-56dbfe5263.tzst", layout.wine)
            assertEquals(emptyList<String>(), LinuxFexHybrid.missing(layout, proton, false))
        } finally {
            Files.walk(root.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
