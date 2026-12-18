package app.gamenative.ui.screen.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class InstallDestinationTest {
    @Test
    fun missingDriveDoesNotSelectAnotherVolume() {
        val sd = File("sd").absoluteFile
        val usb = File("usb").absoluteFile
        assertEquals(0, installDestinationIndex(emptyList(), null))
        assertEquals(2, installDestinationIndex(listOf(sd, usb), usb.path))
        assertEquals(-1, installDestinationIndex(listOf(sd), usb.path))
        assertEquals(1, installDestinationIndex(listOf(usb, sd), usb.path))
    }
}
