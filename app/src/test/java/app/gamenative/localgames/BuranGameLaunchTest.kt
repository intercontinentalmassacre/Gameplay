package app.gamenative.localgames

import app.gamenative.utils.launchdependencies.BionicSteamAssetsDependency
import com.winlator.core.KeyValueSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BuranGameLaunchTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun borrowsSteamKitsOnlyBetweenProtonBuildsWithTheSameExplicitArchive() {
        assertEquals(
            listOf("proton-10.0-4-arm64ec-1"),
            BionicSteamAssetsDependency.compatibleSteamKitVersions(BuranInstalledProton.STEAM_CLIENT_PROTON),
        )
        assertEquals(emptyList<String>(), BionicSteamAssetsDependency.compatibleSteamKitVersions("proton-10.0-9-arm64ec-1"))
    }

    @Test
    fun steamAssetSelectionUsesTheGuestProtonVersion() {
        assertEquals("steam.exe", BionicSteamAssetsDependency.steamExeAssetFor("proton-10.0-arm64ec-2"))
        assertEquals("steam-proton11.exe", BionicSteamAssetsDependency.steamExeAssetFor("proton-11.0-1-arm64ec-1"))
        assertEquals("lsteamclient-arm64ec-proton11.tzst",
            BionicSteamAssetsDependency.exactBridgeArchiveFor("proton-11.0-1-arm64ec-1"))
        assertNull(BionicSteamAssetsDependency.exactBridgeArchiveFor("proton-10.0-9-arm64ec-1"))
    }

    @Test
    fun forwardsDxvkSettingsAndPreservesThePocketProfileConfig() {
        val env = BuranGraphicsPackages.dxvkEnvironment(
            KeyValueSet("async=1,asyncCache=1,framerate=30"),
            "DXVK_ASYNC=0 DXVK_CONFIG=dxvk.maxMemoryBudget=256;d3d9.maxFrameRate=30 DXVK_STATE_CACHE=disable",
        )
        assertEquals("0", env.get("DXVK_ASYNC"))
        assertEquals("1", env.get("DXVK_GPLASYNCCACHE"))
        assertEquals("30", env.get("DXVK_FRAME_RATE"))
        assertEquals("dxvk.maxMemoryBudget=256;d3d9.maxFrameRate=30", env.get("DXVK_CONFIG"))
        assertEquals("disable", env.get("DXVK_STATE_CACHE"))

        val defaults = BuranGraphicsPackages.dxvkEnvironment(KeyValueSet("async=0,asyncCache=0"), "")
        assertFalse(defaults.has("DXVK_ASYNC"))
        assertFalse(defaults.has("DXVK_GPLASYNCCACHE"))
    }

    @Test
    fun resolvesTheSelectedNestedExecutableOnlyInsideTheGameRoot() {
        val root = files.newFolder("game").canonicalFile
        val executable = File(root, "bin/RallyHeads.EXE").apply {
            parentFile.mkdirs()
            writeText("test")
        }
        files.newFolder("game-other").resolve("Other.exe").writeText("test")
        File(root, "README.txt").writeText("test")

        assertEquals(executable.canonicalFile, resolveGameExecutable(root, "bin/RallyHeads.EXE"))
        assertEquals(executable.canonicalFile, resolveGameExecutable(root, "BIN/rallyheads.exe", ignoreCase = true))
        assertNull(resolveGameExecutable(root, "../game-other/Other.exe"))
        assertNull(resolveGameExecutable(root, "/bin/RallyHeads.EXE"))
        assertNull(resolveGameExecutable(root, "C:/bin/RallyHeads.EXE"))
        assertNull(resolveGameExecutable(root, "README.txt"))
    }
}
