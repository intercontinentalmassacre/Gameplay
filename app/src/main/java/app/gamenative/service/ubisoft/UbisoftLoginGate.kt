package app.gamenative.service.ubisoft

import android.app.Activity
import android.content.Context
import android.content.Intent
import app.gamenative.service.StoreSignIn
import app.gamenative.ui.screen.auth.UbisoftOAuthActivity
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Prompts for the Ubisoft account only when a launch needs it, as the Rockstar gate does: a stored
 * session is refreshed when it is close to expiry, and the sign-in window opens only when there is
 * none or the server has explicitly refused it.
 */
object UbisoftLoginGate {
    private val dialog = StoreSignIn<UbisoftWebLogin>()

    suspend fun ensureSignedIn(context: Context): Result<Unit> = StoreSignIn.mutex.withLock {
        when (val fresh = UbisoftAuthManager.ensureFresh(context)) {
            is UbisoftAuthManager.Freshness.Ready -> return Result.success(Unit)
            is UbisoftAuthManager.Freshness.Unavailable -> return Result.failure(IllegalStateException(fresh.reason))
            UbisoftAuthManager.Freshness.NeedsSignIn -> Unit
        }
        val version = UbisoftAuthManager.version()
        val intent = Intent(context, UbisoftOAuthActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val login = dialog.show(context, intent, keepSteam = true)
        if (login == null) return Result.failure(IllegalStateException("Ubisoft sign-in canceled"))
        return UbisoftAuthManager.signIn(context, login, version).map { Timber.i("Ubisoft signed in") }
    }

    fun deliver(intent: Intent, value: UbisoftWebLogin?) = dialog.deliver(intent, value)
}
