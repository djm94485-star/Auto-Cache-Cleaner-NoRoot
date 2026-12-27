package com.sh4d.autocachecleaner

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

enum class Phase { IDLE, RUNNING, SUCCESS, FAILED }
data class JobState(val phase: Phase = Phase.IDLE, val title: String = "Ready", val detail: String = "No task is running")

/** One job at a time. The UI shows exactly what happens here, nothing else. */
object Jobs {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(JobState) -> Unit>()
    var state = JobState()
        private set
    val busy get() = state.phase == Phase.RUNNING

    fun observe(l: (JobState) -> Unit) { listeners += l; l(state) }
    fun remove(l: (JobState) -> Unit) { listeners -= l }

    private fun publish(s: JobState) { state = s; listeners.toList().forEach { it(s) } }

    fun dismiss() { if (!busy) publish(JobState()) }

    /** Call from the main thread. [work] returns the success message. */
    fun start(store: Store, name: String, work: () -> String, done: (Boolean) -> Unit = {}): Boolean {
        if (busy) return false
        publish(JobState(Phase.RUNNING, name, "You can switch tabs while it works"))
        worker.execute {
            val result = runCatching(work)
            result.fold({ store.log("$name: $it") }, { store.log("$name failed: ${it.message}") })
            main.post {
                val ok = result.isSuccess
                val s = if (ok) JobState(Phase.SUCCESS, "$name finished", result.getOrThrow())
                else JobState(Phase.FAILED, "$name failed", result.exceptionOrNull()?.message ?: "Unknown error")
                publish(s)
                if (ok) main.postDelayed({ if (state === s) publish(JobState()) }, 3500)
                done(ok)
            }
        }
        return true
    }
}
