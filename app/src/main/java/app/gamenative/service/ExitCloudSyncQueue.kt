package app.gamenative.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine

/** Keeps a post-game sync alive across navigation and lets a relaunch wait for it. */
internal class ExitCloudSyncQueue(private val scope: CoroutineScope) {
    private val jobs = mutableMapOf<String, Job>()

    private val relaunches = mutableMapOf<String, kotlinx.coroutines.flow.MutableStateFlow<Boolean>>()

    // A relaunch takes over a deferred sync, but waits for an upload already in progress.
    suspend fun waitForConnection(appId: String, connected: StateFlow<Boolean>): Boolean {
        val relaunched = synchronized(jobs) { relaunches[appId] } ?: return false
        if (!connected.value) connected.combine(relaunched) { online, launching -> online || launching }.first { it }
        return connected.value && !relaunched.value
    }

    fun start(appId: String, sync: suspend () -> Unit): Job = startIn(scope, appId, sync)

    /** Scheduler cancellation stops only work it created. Never cancel an existing foreground exit. */
    suspend fun runScheduled(appId: String, sync: suspend () -> Unit) = coroutineScope {
        startIn(this, appId, sync).join()
    }

    private fun startIn(owner: CoroutineScope, appId: String, sync: suspend () -> Unit): Job = synchronized(jobs) {
        jobs[appId]?.takeUnless { it.isCompleted }?.let { return@synchronized it }
        val job = owner.launch(start = CoroutineStart.LAZY) { sync() }
        relaunches[appId] = kotlinx.coroutines.flow.MutableStateFlow(false)
        jobs[appId] = job
        job.invokeOnCompletion {
            synchronized(jobs) {
                if (jobs[appId] === job) {
                    jobs.remove(appId)
                    relaunches.remove(appId)
                }
            }
        }
        job.start()
        job
    }

    suspend fun await(appId: String) {
        synchronized(jobs) {
            relaunches[appId]?.value = true
            jobs[appId]
        }?.join()
    }

    companion object {
        val process = ExitCloudSyncQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
