package org.buran.runtime

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** One guard per isolated Gamescope process. A compositor timeout never authorizes killing a live game. */
internal class GamescopeSessionGuard(private val graceMillis: Long = 6_000) {
    @Volatile var guestStopped = false
    @Volatile var displayTimedOut = false
        private set

    fun stopDisplay(stop: () -> Unit): Boolean {
        val task = FutureTask<Unit> { stop() }
        thread(name = "Buran compositor stop", isDaemon = true) { task.run() }
        return try {
            task.get(graceMillis, TimeUnit.MILLISECONDS)
            true
        } catch (_: TimeoutException) {
            displayTimedOut = true
            task.cancel(true)
            false
        }
    }

    /** Return false when the worker still owns files. Leave those files for later cleanup. */
    fun awaitShutdown(worker: Thread?): Boolean {
        while (worker != null && worker.isAlive) {
            val safe = guestStopped
            try {
                worker.join(graceMillis)
            } catch (_: InterruptedException) {
                continue
            }
            if (safe && worker.isAlive) return false
        }
        return !displayTimedOut
    }

    companion object {
        fun waitForLease(timeoutMillis: Long, available: () -> Boolean): Boolean {
            val start = System.nanoTime()
            val timeout = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            while (!available()) {
                val remaining = timeout - (System.nanoTime() - start)
                if (remaining <= 0L) return false
                TimeUnit.NANOSECONDS.sleep(minOf(remaining, 100_000_000L))
            }
            return true
        }
    }
}
