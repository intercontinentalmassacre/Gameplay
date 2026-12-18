package app.gamenative.service.epic

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.gamenative.R
import app.gamenative.utils.BrightnessManager
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun confirmEpicAgreements(context: Context, id: Int): Boolean {
    val manager = EpicService.getInstance()?.epicManager ?: return true
    val game = manager.getGameById(id) ?: return true
    val account = EpicAuthManager.getStoredCredentials(context).getOrNull()?.accountId ?: return true
    for (agreement in manager.pendingEulas(context, game, Locale.getDefault().toLanguageTag())) {
        val accepted = withContext(Dispatchers.Main) {
            val activity = BrightnessManager.findActivity(context) as? ComponentActivity ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            val result = CompletableDeferred<Boolean>()
            val observer = object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) { result.complete(false) }
            }
            activity.lifecycle.addObserver(observer)
            val dialog = AlertDialog.Builder(activity)
                .setTitle(agreement.title.ifBlank { game.title })
                .setMessage(R.string.epic_terms_eula_message)
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(false) }
                .setPositiveButton(R.string.epic_terms_accept) { _, _ -> result.complete(true) }
                .setNeutralButton(R.string.epic_terms_read, null)
                .setOnCancelListener { result.complete(false) }.show()
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val url = Uri.parse(agreement.url).takeIf { it.scheme == "https" } ?: Uri.parse(EpicConstants.EPIC_EULA_URL)
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, url)) }
            }
            try { result.await() } finally {
                activity.lifecycle.removeObserver(observer)
                dialog.dismiss()
            }
        }
        if (!accepted) return false
        val credentials = EpicAuthManager.getStoredCredentials(context).getOrNull() ?: return false
        if (credentials.accountId != account ||
            EpicAuthClient.acceptEula(credentials.accessToken, account, agreement).isFailure) return false
    }
    return true
}
