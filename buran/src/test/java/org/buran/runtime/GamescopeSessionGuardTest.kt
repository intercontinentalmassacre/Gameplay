package org.buran.runtime

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class GamescopeSessionGuardTest {
    @Test(timeout = 3000) fun blockedDisplayDoesNotHoldNextLaunch() {
        val guard = GamescopeSessionGuard(30)
        val stop = CountDownLatch(1)
        try {
            assertFalse(guard.stopDisplay { stop.await() })
            assertFalse(guard.awaitShutdown(null))
        } finally { stop.countDown() }
        var probes = 0
        assertTrue(GamescopeSessionGuard.waitForLease(1000) { ++probes == 2 })
        assertFalse(GamescopeSessionGuard.waitForLease(0) { false })
    }

    @Test(timeout = 3000) fun stuckWorkerIsOnlyAbandonedAfterGuestExit() {
        val guard = GamescopeSessionGuard(20)
        val stop = CountDownLatch(1)
        val worker = thread(isDaemon = true) { stop.await() }
        val finished = CountDownLatch(1)
        val watcher = thread(isDaemon = true) {
            if (!guard.awaitShutdown(worker)) finished.countDown()
        }
        try {
            assertFalse(finished.await(100, TimeUnit.MILLISECONDS))
            guard.guestStopped = true
            assertTrue(finished.await(1, TimeUnit.SECONDS))
        } finally { stop.countDown(); worker.join(); watcher.join() }
    }

    @Test fun normalStopCleansFiles() {
        val guard = GamescopeSessionGuard()
        assertTrue(guard.stopDisplay {})
        assertTrue(guard.awaitShutdown(null))
    }
}
