package app.gamenative.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.gamenative.PrefManager
import app.gamenative.data.GameSource
import app.gamenative.enums.PathType
import app.gamenative.localgames.BuranCloudPaths
import app.gamenative.service.epic.EpicAuthManager
import app.gamenative.service.epic.EpicCloudSavesManager
import app.gamenative.service.gog.GOGAuthManager
import app.gamenative.service.gog.GOGService
import app.gamenative.utils.ContainerUtils
import kotlinx.coroutines.*
import timber.log.Timber

/** Reopen only the account and prefix that produced an interrupted exit. */
class SaveUploadJob : JobService() {
    private var worker: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = CoroutineScope(Dispatchers.IO).launch {
            var retry = false
            for ((id, raw) in pending(this@SaveUploadJob).all) {
                val entry = raw as? String ?: continue
                ExitCloudSyncQueue.process.runScheduled(id) {
                    try {
                        if (pending(this@SaveUploadJob).getString(id, null) != entry) return@runScheduled
                        if (upload(this@SaveUploadJob, id, entry)) clear(this@SaveUploadJob, id, entry)
                        else retry = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w("Deferred save sync unavailable for %s (%s)", id, e.javaClass.simpleName)
                        retry = true
                    }
                }
                // The queue may have joined an exit already running for this game.
                if (pending(this@SaveUploadJob).getString(id, null) == entry) retry = true
            }
            if (isActive) jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 0x475053
        private fun pending(context: Context) = context.getSharedPreferences("pending_exit_uploads", Context.MODE_PRIVATE)

        suspend fun owner(context: Context, source: GameSource): String? = when (source) {
            GameSource.STEAM -> PrefManager.steamUserAccountId.takeIf { it != 0 }?.toUInt()?.toString()
            GameSource.GOG -> GOGAuthManager.storedAccountId(context)
            GameSource.EPIC -> EpicAuthManager.storedAccountId(context)
            else -> null
        }

        @Synchronized
        fun remember(context: Context, id: String, account: String, prefix: String = ""): String {
            val entry = "$account:$prefix"
            pending(context).edit().putString(id, entry).commit()
            schedule(context)
            return entry
        }

        fun schedule(context: Context) {
            if (pending(context).all.isEmpty()) return
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, SaveUploadJob::class.java))
                .setMinimumLatency(15_000)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            runCatching { scheduler.schedule(job) }.onFailure { Timber.w(it, "Save upload scheduling failed") }
        }

        @Synchronized
        fun clear(context: Context, id: String, entry: String? = null) {
            val prefs = pending(context)
            if (entry == null || prefs.getString(id, null) == entry) prefs.edit().remove(id).commit()
        }

        private suspend fun upload(context: Context, id: String, entry: String): Boolean {
            val source = ContainerUtils.extractGameSourceFromContainerId(id)
            val game = ContainerUtils.extractGameIdFromContainerId(id)
            val account = entry.substringBefore(':')
            if (ContainerUtils.isLocalSavesOnly(context, id)) return true
            if (owner(context, source) != account || ActiveGameRegistry.get()?.appId == game) return false
            return when (source) {
                GameSource.GOG -> GOGService.syncCloudSaves(context, id, preferredAction = "upload")
                GameSource.EPIC -> EpicCloudSavesManager.syncCloudSaves(context, game, preferredAction = "upload-if-changed")
                GameSource.STEAM -> {
                    val user = account.toLongOrNull() ?: return false
                    if (!SteamService.isConnected || !SteamService.isLoggedIn ||
                        SteamService.userSteamId?.accountID != user || !SteamService.isAppInstalled(game)) return false
                    val container = ContainerUtils.getContainer(context, id)
                    val identity = entry.substringAfter(':')
                    if (identity.isEmpty()) {
                        SteamService.closeApp(context, game, false, user) { prefix ->
                            PathType.from(prefix).toAbsPath(container, game, user)
                        }.await()
                    } else {
                        val intent = Intent().putExtra("steamAppId", game)
                            .putExtra("gameDirectory", SteamService.getAppDirPath(game))
                        val resolver = BuranCloudPaths.prefixToPath(context, id, user, intent) ?: return false
                        if (resolver.identity != identity || !BuranCloudPaths.pendingExitMatches(context, id, user, resolver)) return false
                        SteamService.closeApp(context, game, false, user, resolver).await().also {
                            if (it) BuranCloudPaths.clearPendingExit(context, id, user, resolver)
                        }
                    }
                }
                else -> true
            }
        }
    }
}
