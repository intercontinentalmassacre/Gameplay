package app.gamenative.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitCloudSyncQueueTest {
    @Test
    fun sameGameRelaunchWaitsForTheInFlightExitSync() = runBlocking {
        val queue = ExitCloudSyncQueue(this)
        val release = CompletableDeferred<Unit>()
        val sync = queue.start("STEAM_123") { release.await() }
        assertSame(sync, queue.start("STEAM_123") { error("Duplicate sync") })
        val sameGame = async(start = CoroutineStart.UNDISPATCHED) { queue.await("STEAM_123") }
        val otherGame = async(start = CoroutineStart.UNDISPATCHED) { queue.await("STEAM_456") }

        assertFalse(sameGame.isCompleted)
        assertTrue(otherGame.isCompleted)
        release.complete(Unit)
        sameGame.await()
        assertTrue(sync.isCompleted)
    }

    @Test
    fun offlineExitResumesOnConnectionUnlessTheGameWasRelaunched() = runBlocking {
        val queue = ExitCloudSyncQueue(this)
        val online = kotlinx.coroutines.flow.MutableStateFlow(false)
        var uploaded = false
        val job = queue.start("A") { uploaded = queue.waitForConnection("A", online) }
        kotlinx.coroutines.yield()
        assertFalse(uploaded)
        online.value = true
        job.join()
        assertTrue(uploaded)
        online.value = false
        queue.start("A") { uploaded = queue.waitForConnection("A", online) }
        queue.await("A")
        assertFalse(uploaded)
    }

    @Test
    fun stoppingSchedulerCancelsItsUploadAndReleasesGame() = runBlocking {
        val queue = ExitCloudSyncQueue(this)
        val running = CompletableDeferred<Unit>()
        var stopped = false
        val scheduled = async {
            queue.runScheduled("STEAM_123") {
                running.complete(Unit)
                try { awaitCancellation() } finally { stopped = true }
            }
        }
        running.await()
        scheduled.cancelAndJoin()
        assertTrue(stopped)
        var retried = false
        queue.runScheduled("STEAM_123") { retried = true }
        assertTrue(retried)
    }

    @Test
    fun stoppingSchedulerLeavesForegroundExitRunning() = runBlocking {
        val queue = ExitCloudSyncQueue(this)
        val release = CompletableDeferred<Unit>()
        val exit = queue.start("STEAM_123") { release.await() }
        val scheduled = async(start = CoroutineStart.UNDISPATCHED) {
            queue.runScheduled("STEAM_123") { error("Duplicate upload") }
        }
        scheduled.cancelAndJoin()
        assertTrue(exit.isActive)
        release.complete(Unit)
        exit.join()
    }
}
