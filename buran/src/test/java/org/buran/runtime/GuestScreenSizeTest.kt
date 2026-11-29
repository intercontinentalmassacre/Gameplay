package org.buran.runtime

import org.buran.runtime.display.GuestScreenSize
import org.junit.Assert.assertEquals
import org.junit.Test

class GuestScreenSizeTest {
    @Test
    fun wineDesktopUsesTheConfiguredGuestSize() {
        assertEquals(listOf("explorer.exe", "/desktop=shell,1920x1080", "game.exe", "-windowed"),
            wineDesktopCommand("game.exe", listOf("-windowed"), guestSize = "1920x1080"))
    }

    @Test
    fun invalidOrMissingSizeKeepsTheOriginalDefault() {
        for (value in listOf(null, "", "1920x0", "1920x1080x1", "99999x720")) {
            assertEquals(GuestScreenSize.DEFAULT, GuestScreenSize.parse(value))
        }
    }
}
