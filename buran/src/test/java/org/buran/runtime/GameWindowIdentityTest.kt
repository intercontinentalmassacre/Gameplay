package org.buran.runtime

import org.buran.runtime.display.GameWindowIdentity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameWindowIdentityTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun recognizesLaunchExecutableAndExplicitNestedTargetWithoutProcessLookup() {
        val root = files.newFolder("game")
        val engine = root.resolve("engine").apply { mkdir() }
        engine.resolve("QuestViewer.exe").writeText("engine")
        engine.resolve("Other.exe").writeText("unrelated")
        val identity = GameWindowIdentity("bin/Audiosurf.exe", root, listOf("engine/QuestViewer.exe"))

        assertTrue(identity.matches(listOf("AUDIOSURF.EXE")) { error("Unexpected process lookup") })
        assertTrue(identity.matches(listOf("questviewer.exe")) { error("Unexpected process lookup") })
        assertFalse(identity.matches(listOf("Other.exe")) { null })
    }

    @Test
    fun fallbackRequiresExecutableInTheWindowProcessDirectoryWithinTheGame() {
        val root = files.newFolder("game")
        val engine = root.resolve("engine").apply { mkdir() }
        val unrelated = files.newFolder("game-other")
        engine.resolve("QuestViewer.exe").writeText("engine")
        unrelated.resolve("QuestViewer.exe").writeText("unrelated")
        engine.resolve("setup.exe").writeText("installer")
        val identity = GameWindowIdentity("Audiosurf.exe", root, listOf("../game-other/QuestViewer.exe"))

        assertTrue(identity.matches(listOf("QuestViewer.exe")) { engine })
        assertFalse(identity.matches(listOf("QuestViewer.exe")) { unrelated })
        assertFalse(identity.matches(listOf("QuestViewer.exe")) { root })
        assertFalse(identity.matches(listOf("setup.exe")) { engine })
    }
}
