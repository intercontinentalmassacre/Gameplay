package app.gamenative.localgames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuranSteamAuthTest {
    @Test
    fun reusesTheGameplayTokenWithoutChangingTheAccountWorkspaceOnRefresh() {
        val login = checkNotNull(BuranSteamAuth.fromGameplay(1, "first-token"))
        val refreshed = checkNotNull(BuranSteamAuth.fromGameplay(1, "refreshed-token"))
        val otherAccount = checkNotNull(BuranSteamAuth.fromGameplay(2, "first-token"))
        assertEquals("first-token", login.refreshToken)
        assertEquals("refreshed-token", refreshed.refreshToken)
        assertEquals(login.generation, refreshed.generation)
        assertNotEquals(login.generation, otherAccount.generation)
        assertNull(BuranSteamAuth.fromGameplay(1, " "))
    }
}
