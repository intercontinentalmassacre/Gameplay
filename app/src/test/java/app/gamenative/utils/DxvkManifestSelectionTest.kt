package app.gamenative.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DxvkManifestSelectionTest {
    private val version = "3.0.2-1-binsem-gplasync"
    private val entry = ManifestEntry("$version-0", "DXVK BinSem GPLAsync", "https://example.invalid/dxvk.wcp")

    @Test
    fun resolvesProfileNameAndExplicitWrapperVersionToTheSameRelease() {
        for (selected in listOf(
            ManifestComponentHelper.selectedDxvkVersion("dxvk", version),
            ManifestComponentHelper.selectedDxvkVersion("DXVK-$version", "2.7.1"),
        )) {
            assertEquals(version, selected)
            assertEquals(entry, ManifestComponentHelper.findDxvkManifestEntry(checkNotNull(selected), listOf(entry)))
        }
    }

    @Test
    fun exactIdWinsAndAliasesDoNotGuessBetweenRevisionsOrRawArchives() {
        val otherRevision = entry.copy(id = "$version-1")
        assertEquals(entry, ManifestComponentHelper.findDxvkManifestEntry(entry.id, listOf(otherRevision, entry)))
        assertNull(ManifestComponentHelper.findDxvkManifestEntry(version, listOf(entry, otherRevision)))
        assertNull(ManifestComponentHelper.findDxvkManifestEntry(version, listOf(entry.copy(url = "https://example.invalid/dxvk.tzst"))))
    }
}
