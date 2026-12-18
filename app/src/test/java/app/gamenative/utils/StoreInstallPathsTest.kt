package app.gamenative.utils

import org.buran.runtime.files.deleteTreeNoFollow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreInstallPathsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun nonLatinAndEmptyTitlesCannotSelectTheLibrary() {
        val disallowed = Regex("[^a-zA-Z0-9 ]")
        val title = "\u0418\u0433\u0440\u0430"
        val folder = StoreInstallPaths.folderName(title, disallowed)
        assertTrue(folder.isNotBlank())
        assertEquals(folder, StoreInstallPaths.folderName(title, disallowed))
        assertNotEquals(folder, StoreInstallPaths.folderName("", disallowed))
        assertEquals("Portal 2", StoreInstallPaths.folderName("Portal 2!", disallowed))
    }

    @Test fun rejectsRootTraversalAndLookalikePaths() {
        val library = tmp.newFolder("games")
        val roots = listOf(library.path)
        for (dir in listOf(library, tmp.root, tmp.newFolder("games2"), library.resolve("../games"), library.resolve("a/b"))) {
            assertThrows(IllegalArgumentException::class.java) {
                StoreInstallPaths.checkedDirectory(dir.path, roots)
            }
        }
        val nested = library.resolve("publisher/game")
        assertEquals(nested, StoreInstallPaths.checkedDirectory(nested.path, roots, allowNested = true))
    }

    @Test fun removingOneGameKeepsItsSiblingAndIsIdempotent() {
        val library = tmp.newFolder("games")
        val sibling = library.resolve("other").apply { mkdir() }
        val target = library.resolve("game").apply { mkdir() }
        target.resolve("file").writeText("data")
        val checked = StoreInstallPaths.checkedDirectory(target.path, listOf(library.path))
        assertTrue(checked.deleteTreeNoFollow())
        assertTrue(checked.deleteTreeNoFollow())
        assertFalse(target.exists())
        assertTrue(sibling.exists())
    }

    @Test fun cleanupNeverFollowsRedirectsToSaves() {
        val library = tmp.newFolder("library")
        val game = library.resolve("game").apply { mkdir() }
        val saves = tmp.newFolder("saves")
        val save = saves.resolve("progress").apply { writeText("keep") }
        val alias = game.resolve("link").toPath()
        try {
            java.nio.file.Files.createSymbolicLink(alias, saves.toPath())
        } catch (e: java.nio.file.FileSystemException) {
            org.junit.Assume.assumeNoException(e)
        }
        try {
            assertThrows(IllegalArgumentException::class.java) {
                StoreInstallPaths.checkedDirectory(alias.resolve("progress").toString(), listOf(library.path), true)
            }
            assertTrue(game.deleteTreeNoFollow())
            assertEquals("keep", save.readText())
            assertFalse(game.exists())
        } finally {
            java.nio.file.Files.deleteIfExists(alias)
        }
    }
}
