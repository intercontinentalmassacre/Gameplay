package app.gamenative.service

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun awaitSteamReconnect(backoffMs: Long, wakeup: Deferred<Unit>) {
    withTimeoutOrNull(backoffMs) { wakeup.await() }
}
