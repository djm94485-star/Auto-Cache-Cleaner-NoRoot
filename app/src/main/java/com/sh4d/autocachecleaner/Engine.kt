package com.sh4d.autocachecleaner

import android.content.Context
import android.os.Environment

data class ScanItem(val category: String, val bytes: Long, val path: String)

/** The Rust engine (libengine.so), run with whatever rights the mode gives. */
class Engine(private val context: Context, val mode: Mode) {
    private val binary = context.applicationInfo.nativeLibraryDir + "/libengine.so"
    private val storage = if (mode == Mode.ROOT) "/data/media/0" else Environment.getExternalStorageDirectory().absolutePath

    private fun call(vararg args: String, input: String = ""): String {
        if (mode == Mode.NORMAL && !Environment.isExternalStorageManager()) error("Allow \"All files access\" first")
        val r = Access.run(context, mode, listOf(binary) + args, input)
        if (r.code != 0) error(r.out.trim().ifEmpty { "Engine failed (code ${r.code})" })
        return r.out
    }

    private fun pair(out: String): Pair<Int, Long> {
        val f = out.trim().split('\t')
        return (f[0].toIntOrNull() ?: error(out.trim())) to (f.getOrNull(1)?.toLongOrNull() ?: 0)
    }

    fun scan(): List<ScanItem> = call("scan", storage).lineSequence().mapNotNull {
        val f = it.split('\t', limit = 3)
        if (f.size == 3) ScanItem(f[0], f[1].toLongOrNull() ?: 0, f[2]) else null
    }.toList()

    /** Returns (items deleted, bytes freed). */
    fun delete(items: List<ScanItem>) =
        pair(call("delete", storage, input = items.joinToString("") { "${it.category}\t${it.path}\n" }))

    /** Root only. Returns (apps, bytes freed). */
    fun cleanCaches(kinds: String, keep: Set<String>) =
        pair(call("cache", "/data", kinds, input = keep.joinToString("\n")))
}

fun human(kb: Long): String = when {
    kb >= 1048576 -> "%.1f GB".format(kb / 1048576.0)
    kb >= 1024 -> "%.1f MB".format(kb / 1024.0)
    else -> "$kb KB"
}
