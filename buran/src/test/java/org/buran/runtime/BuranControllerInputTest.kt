package org.buran.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuranControllerInputTest {
    @Test
    fun directInputMapperSelectsTheGuestDeviceShape() {
        assertEquals("generic", BuranControllerInput.controllerMode("DINPUT", 1))
        assertEquals("xinput", BuranControllerInput.controllerMode("DINPUT", 2))
    }

    @Test
    fun xinputCapableModesKeepTheXboxDevice() {
        for (mode in listOf(null, "AUTO", "XINPUT", "BOTH")) {
            assertNull(BuranControllerInput.controllerMode(mode, 1))
        }
        assertNull(BuranControllerInput.controllerMode("DINPUT", 0))
    }
}
