package com.sh4d.autocachecleaner

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Environment

/** Packages whose cache must stay: protected, system (unless included) and the app on screen. */
private fun keepList(context: Context, store: Store): Set<String> {
    val keep = store.protected.toMutableSet()
    if (!store.flag("include_system")) {
        val system = context.packageManager.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }.map { it.packageName }
        if (system.isEmpty()) error("Cannot list system apps, nothing was cleaned")
        keep += system
    }
    if (store.flag("skip_fg")) {
        val top = Access.run(context, Mode.ROOT, listOf("sh", "-c", "dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -n 1")).out
        Regex("([A-Za-z0-9_.]+)/").find(top)?.let { keep += it.groupValues[1] }
    }
    return keep
}

/** The one clean used by the button and the timer. */
fun startClean(context: Context, store: Store, scheduled: Boolean, done: (String?) -> Unit = {}): Boolean {
    val app = context.applicationContext
    var message: String? = null
    return Jobs.start(store, "Clean", {
        // the Shizuku binder can arrive a moment after a cold start
        var tries = 0
        while (scheduled && !Access.shizukuRunning() && tries++ < 10) Thread.sleep(300)
        val mode = Access.detect()
        val engine = Engine(app, mode)
        var bytes = 0L
        val parts = mutableListOf<String>()
        when (mode) {
            Mode.ROOT -> {
                val kinds = listOf("app_cache" to "a", "code_cache" to "c", "external_cache" to "e")
                    .filter { store.flag(it.first) }.joinToString("") { it.second }
                val (apps, freed) = engine.cleanCaches(kinds.ifEmpty { "-" }, keepList(app, store))
                bytes += freed
                parts += "$apps apps"
            }
            Mode.SHIZUKU -> if (store.flag("app_cache")) {
                val before = Environment.getDataDirectory().usableSpace
                val r = Access.run(app, mode, listOf("pm", "trim-caches", "999999999999"))
                if (r.code != 0) error(r.out.trim().ifEmpty { "Could not clear app caches" })
                bytes += maxOf(0, Environment.getDataDirectory().usableSpace - before)
                parts += "all app caches"
            }
            Mode.NORMAL -> Unit
        }
        val wanted = listOf("thumbs" to "thumb", "tmp" to "tmp", "trash" to "trash", "empty_dirs" to "emptydir")
            .filter { store.flag(it.first) }.map { it.second }.toSet()
        if (wanted.isNotEmpty()) {
            val (count, freed) = engine.delete(engine.scan().filter { it.category in wanted })
            bytes += freed
            parts += "$count junk items"
        }
        val kb = bytes / 1024
        store.setLong("runs", store.long("runs") + 1)
        store.setLong("total_kb", store.long("total_kb") + kb)
        store.setLong("last_kb", kb)
        store.setLong("last_time", System.currentTimeMillis())
        "${human(kb)} freed, ${parts.joinToString(", ")} (${mode.label}${if (scheduled) ", scheduled" else ""})".also { message = it }
    }, { done(message) })
}
