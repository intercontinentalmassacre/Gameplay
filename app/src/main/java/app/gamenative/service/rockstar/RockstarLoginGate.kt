package app.gamenative.service.rockstar

import android.app.Activity
import android.content.Context
import android.content.Intent
import app.gamenative.service.StoreSignIn
import app.gamenative.ui.screen.auth.RockstarOAuthActivity
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Prompts for the Rockstar account only when a launch needs it, the same way the EA gate does:
 * opens the sign-in activity and suspends the launch until a token comes back, or the user
 * dismisses it.
 *
 * For a Steam copy the Steam service is held alive while the window is open: once the sign-in window is in
 * front, MainActivity stops it as idle, and the activity mints the ticket for the account link
 * after the login.
 */
object RockstarLoginGate {
    private val dialog = StoreSignIn<RockstarCredentials>()

    /** Set by the sign-in activity when the page's title validation answered 200. */
    @Volatile var titleValidated = false

    suspend fun ensureSignedIn(context: Context, activeTitle: String, store: RockstarStore? = null, activateTitle: Boolean = false): Result<Unit> = StoreSignIn.mutex.withLock {
        require(activeTitle.matches(Regex("[a-z0-9_]{1,127}")))
        if (RockstarAuthManager.isLoggedIn(context) && !activateTitle) return Result.success(Unit)
        val version = RockstarAuthManager.version()
        titleValidated = false
        val intent = Intent(context, RockstarOAuthActivity::class.java)
            .putExtra(RockstarConstants.ACTIVE_TITLE_EXTRA, activeTitle)
            .putExtra(RockstarConstants.ACTIVATE_TITLE_EXTRA, activateTitle)
            .let { store?.putInto(it) ?: it }
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val creds = dialog.show(context, intent, keepSteam = store is RockstarStore.Steam)
            ?: return Result.failure(IllegalStateException("Rockstar sign-in cancelled"))
        RockstarAuthManager.store(context, creds, version).onSuccess { Timber.i("Rockstar signed in") }
    }

    fun deliver(intent: Intent, value: RockstarCredentials?) = dialog.deliver(intent, value)
}
