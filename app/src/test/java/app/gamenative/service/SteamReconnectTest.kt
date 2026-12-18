package app.gamenative.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SteamReconnectTest {
    @Test
    fun launchRequestWakesAPendingReconnectBeforeItsBackoffExpires() = runTest {
        val wakeup = CompletableDeferred<Unit>()
        val retry = async { awaitSteamReconnect(60_000, wakeup) }

        advanceTimeBy(1_000)
        assertFalse(retry.isCompleted)

        wakeup.complete(Unit)
        runCurrent()
        assertTrue(retry.isCompleted)
    }

    @Test
    fun reconnectStillRunsAfterBackoffWithoutALaunchRequest() = runTest {
        val retry = async { awaitSteamReconnect(1_000, CompletableDeferred()) }

        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(retry.isCompleted)
    }
}
