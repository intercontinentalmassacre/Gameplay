package app.gamenative.launch

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.gamenative.R
import app.gamenative.service.SteamService
import app.gamenative.utils.ContainerUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Asks before launching a Steam add-on whose base game is not installed. "Launch anyway" is
 * remembered per add-on and base, so it asks once.
 */
object BaseGameGate {

    enum class State { READY, NOT_INSTALLED, NOT_OWNED }

    enum class Choice { INSTALL, LAUNCH_ANYWAY, CANCEL }

    /** Container extra holding the base app id the user chose to launch without. */
    private const val LAUNCH_ANYWAY_EXTRA = "baseGameLaunchAnyway"

    private class Request(
        val baseId: Int,
        val addOnName: String,
        val baseName: String,
        val state: State,
        val canInstall: Boolean,
        val result: CompletableDeferred<Choice>,
    )

    private val lock = Mutex()

    private var request by mutableStateOf<Request?>(null)

    /** Offline, a base app with a row counts as owned: licenses may be out of date. */
    internal fun state(baseInstalled: Boolean, inLibrary: Boolean, hasBaseRow: Boolean, isOffline: Boolean): State = when {
        baseInstalled -> State.READY
        inLibrary || (isOffline && hasBaseRow) -> State.NOT_INSTALLED
        else -> State.NOT_OWNED
    }

    /** False when the launch should stop: the user cancelled or chose to install the base game. */
    suspend fun confirm(
        context: Context,
        appId: String,
        isOffline: Boolean,
        setLoadingDialogVisible: (Boolean) -> Unit,
    ): Boolean = lock.withLock {
        val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
        val app = SteamService.getAppInfoOf(gameId) ?: return@withLock true
        val baseId = BaseAppResolver.declaredBaseAppId(app) { SteamService.getAppInfoOf(it) } ?: return@withLock true
        val base = SteamService.getAppInfoOf(baseId)
        val state = state(
            baseInstalled = base != null && SteamService.isAppInstalled(baseId),
            inLibrary = SteamService.getPkgInfoOf(baseId) != null,
            hasBaseRow = base != null,
            isOffline = isOffline,
        )
        if (state == State.READY) return@withLock true
        val prefs = context.getSharedPreferences(LAUNCH_ANYWAY_EXTRA, Context.MODE_PRIVATE)
        val stored = prefs.getString(appId, null)
        if (stored == baseId.toString()) return@withLock true

        setLoadingDialogVisible(false)
        val baseName = base?.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.base_game_unknown_name, baseId)
        val choice = ask(baseId, app.name, baseName, state, canInstall = state == State.NOT_INSTALLED && base != null)
        when (choice) {
            Choice.CANCEL -> false
            Choice.INSTALL -> false
            Choice.LAUNCH_ANYWAY -> {
                prefs.edit().putString(appId, baseId.toString()).apply()
                setLoadingDialogVisible(true)
                true
            }
        }
    }

    private suspend fun ask(baseId: Int, addOnName: String, baseName: String, state: State, canInstall: Boolean): Choice {
        val result = CompletableDeferred<Choice>()
        request = Request(baseId, addOnName, baseName, state, canInstall, result)
        return try {
            result.await()
        } finally {
            request = null
        }
    }

    @Composable
    fun Prompt(openGame: (Int) -> Unit) {
        val current = request ?: return
        key(current) {
            val cancel = { current.result.complete(Choice.CANCEL); Unit }
            AlertDialog(
                onDismissRequest = cancel,
                title = { Text(stringResource(R.string.base_game_title)) },
                text = {
                    Text(stringResource(
                        if (current.state == State.NOT_INSTALLED) R.string.base_game_not_installed_message
                        else R.string.base_game_not_owned_message, current.addOnName, current.baseName,
                    ))
                },
                confirmButton = {
                    if (current.canInstall) TextButton(onClick = {
                        if (current.result.complete(Choice.INSTALL)) openGame(current.baseId)
                    }) { Text(stringResource(R.string.base_game_install, current.baseName)) }
                    TextButton(onClick = { current.result.complete(Choice.LAUNCH_ANYWAY) }) {
                        Text(stringResource(R.string.base_game_launch_anyway))
                    }
                },
                dismissButton = { TextButton(onClick = cancel) { Text(stringResource(android.R.string.cancel)) } },
            )
        }
    }
}
