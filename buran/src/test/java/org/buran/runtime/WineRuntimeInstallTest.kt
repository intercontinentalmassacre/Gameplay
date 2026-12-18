package org.buran.runtime

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WineRuntimeInstallTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun interruptedSwapRestoresPreviousPayload() {
        val root = tmp.root.resolve("wine-runtime")
        tmp.newFolder("wine-runtime.previous").resolve("wine").writeText("previous")
        val installer = WineRuntimeInstall(root)
        installer.recover()
        installer.recover()
        assertEquals("previous", root.resolve("wine").readText())
    }

    @Test fun publishedRuntimeSurvivesInterruptedCleanup() {
        val root = tmp.newFolder("wine-runtime")
        root.resolve("wine").writeText("new")
        val old = tmp.newFolder("wine-runtime.previous")
        old.resolve("wine").writeText("old")
        WineRuntimeInstall(root).recover()
        assertFalse(old.exists())
        assertEquals("new", root.resolve("wine").readText())
    }

    @Test fun publishOnlyReplacesRuntimeWithAStagedDirectory() {
        val root = tmp.newFolder("wine-runtime")
        root.resolve("wine").writeText("old")
        val stage = tmp.root.resolve("staging")
        val installer = WineRuntimeInstall(root)
        assertThrows(IllegalArgumentException::class.java) { installer.publish(stage) }
        assertEquals("old", root.resolve("wine").readText())
        stage.mkdir()
        stage.resolve("wine").writeText("new")
        installer.publish(stage)
        assertEquals("new", root.resolve("wine").readText())
        assertFalse(tmp.root.resolve("wine-runtime.previous").exists())
    }
}
