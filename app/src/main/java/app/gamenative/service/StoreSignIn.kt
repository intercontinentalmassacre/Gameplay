package app.gamenative.service

import android.content.Context
import android.content.Intent
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex

/** Serialize store dialogs sharing Steam keepAlive and ignore callbacks from a cancelled activity. */
internal class StoreSignIn<T : Any> {
    private class Request<T>(val id: String, val result: CompletableDeferred<T?>)
    @Volatile private var pending: Request<T>? = null

    suspend fun show(context: Context, intent: Intent, keepSteam: Boolean): T? {
        val request = Request<T>(UUID.randomUUID().toString(), CompletableDeferred())
        pending = request
        val before = SteamService.keepAlive
        try {
            if (keepSteam) SteamService.keepAlive = true
            context.startActivity(intent.putExtra(REQUEST_ID, request.id))
            return request.result.await()
        } finally {
            pending = null
            if (keepSteam) SteamService.keepAlive = before
        }
    }

    fun deliver(intent: Intent, value: T?) {
        val request = pending ?: return
        if (intent.getStringExtra(REQUEST_ID) == request.id) request.result.complete(value)
    }

    companion object {
        val mutex = Mutex()
        private const val REQUEST_ID = "gameplay.storeLoginRequest"
    }
}
