package app.gamenative.localgames

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.service.SaveUploadJob
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class BuranSavePathsAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun isolated(test: (File) -> Unit) {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "prefix-test").toFile().canonicalFile
        try {
            test(root)
        } finally {
            // Do not traverse any Wine drive symlinks.
            Files.walk(root.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    @Test fun pendingSaveStaysWithTheOriginalPrefixAndAccount() = isolated { root ->
        val prefs = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(root.name + name, mode)
        }
        val game = root.resolve("game").apply { mkdir() }
        fun resolver(path: String) = checkNotNull(BuranCloudPaths.resolver(
            game, root.resolve(path).apply { mkdir() }, null, emptyList(),
        ))
        val first = resolver("first")
        val second = resolver("second")
        val id = "STEAM_123"
        BuranCloudPaths.recordPendingExit(prefs, id, 42L, first)
        assertFalse(BuranCloudPaths.pendingExitMatches(prefs, id, 42L, second))
        BuranCloudPaths.clearPendingExit(prefs, id, 42L, second)
        assertFalse(BuranCloudPaths.pendingExitMatches(prefs, id, 42L, second))
        BuranCloudPaths.clearPendingExit(prefs, id, 42L, first)
        assertTrue(BuranCloudPaths.pendingExitMatches(prefs, id, 42L, second))
        val pending = prefs.getSharedPreferences("pending_exit_uploads", Context.MODE_PRIVATE)
        val current = "43:" + second.identity
        pending.edit().putString(id, current).commit()
        SaveUploadJob.clear(prefs, id, "42:" + first.identity)
        assertEquals(current, pending.getString(id, null))
        SaveUploadJob.clear(prefs, id, current)
        assertFalse(pending.contains(id))
    }

    @Test fun cleanupKeepsAReplacementLinkAndConflictingSaves() = isolated { root ->
        val steam = root.resolve("Steam").apply { mkdir() }
        val link = steam.resolve("common")
        val old = root.resolve("old").apply { mkdir() }
        val current = root.resolve("current").apply { mkdir() }
        BuranPrivatePrefixFiles.replaceManagedLink(link, old)
        BuranPrivatePrefixFiles.replaceManagedLink(link, current)
        BuranPrivatePrefixFiles.removeManagedLink(link, old)
        assertEquals(current.canonicalFile, link.canonicalFile)
        val local = steam.resolve("userdata/42/123/remote").apply { mkdirs() }
        local.resolve("save").writeText("local")
        val shared = root.resolve("shared/42/123/remote").apply { mkdirs() }
        shared.resolve("save").writeText("shared")
        BuranPrivatePrefixFiles.linkSteamHostUserdata(steam, 42, 123, shared)
        assertEquals("shared", local.resolve("save").readText())
        val backup = steam.resolve("userdata/42").listFiles()!!.single { it.name.startsWith(".buran-legacy-123-") }
        assertEquals("local", backup.resolve("123/remote/save").readText())
    }
}
