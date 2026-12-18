package app.gamenative.ui.screen.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun installLocationRemainsSearchableByFolderAndStorage() {
        for (query in listOf("папка", "карта памяти", "storage")) {
            val matches = filterSettings(settingsSearchEntries, query) { "" }
            assertEquals(true, matches.any { it.titleRes == app.gamenative.R.string.game_install_destination })
        }
    }

    @Test
    fun `matches titles and keywords case insensitively`() {
        val entries = listOf(
            SettingsSearchEntry(SettingsCategory.RUNTIME, 1, listOf("wine", "proton")),
            SettingsSearchEntry(SettingsCategory.INTERFACE, 2, listOf("appearance")),
        )
        val titles = mapOf(1 to "Runtime", 2 to "Interface")

        assertEquals(
            listOf(entries[0]),
            filterSettings(entries, "PROTON") { titles.getValue(it) },
        )
        assertEquals(
            listOf(entries[1]),
            filterSettings(entries, "interface") { titles.getValue(it) },
        )
    }
    @Test
    fun `finds touchpad vibration across title and Russian aliases`() {
        val matches = filterSettings(settingsSearchEntries, "  ВИБРАЦ  тачпад  ") { "" }
        assertEquals(listOf(app.gamenative.R.string.settings_touchpad_scroll_haptics), matches.map { it.titleRes })
        assertEquals(emptyList<SettingsSearchEntry>(), filterSettings(settingsSearchEntries, "  ") { "" })
    }
}
