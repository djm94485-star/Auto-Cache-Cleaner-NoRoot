package com.sh4d.autocachecleaner

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Store(context: Context) {
    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val logFile = File(context.filesDir, "log.txt")
    private val scanFile = File(context.filesDir, "scan.txt")

    fun flag(key: String) = prefs.getBoolean(key, key !in OFF_BY_DEFAULT)
    fun setFlag(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    var daily: Boolean
        get() = prefs.getBoolean("daily", true)
        set(v) = prefs.edit().putBoolean("daily", v).apply()
    var hours: Int
        get() = prefs.getInt("hours", 24)
        set(v) = prefs.edit().putInt("hours", v).apply()
    var times: List<String>
        get() = prefs.getString("times", "03:00")!!.split(',').filter { it.isNotEmpty() }
        set(v) = prefs.edit().putString("times", v.sorted().joinToString(",")).apply()
    var protected: Set<String>
        get() = prefs.getStringSet("protected", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("protected", v).apply()

    fun long(key: String) = prefs.getLong(key, 0)
    fun setLong(key: String, v: Long) = prefs.edit().putLong(key, v).apply()

    @Synchronized
    fun log(line: String) {
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val keep = (readLog().split('\n').filter { it.isNotEmpty() } + "$stamp $line").takeLast(300)
        logFile.writeText(keep.joinToString("\n"))
    }

    fun readLog(): String = if (logFile.exists()) logFile.readText() else ""
    fun clearLog() { logFile.delete() }

    fun saveScan(items: List<ScanItem>) =
        scanFile.writeText(items.filter { '\n' !in it.path }.joinToString("\n") { "${it.category}\t${it.bytes}\t${it.path}" })

    fun loadScan(): List<ScanItem> = if (!scanFile.exists()) emptyList() else scanFile.readLines().mapNotNull {
        val f = it.split('\t', limit = 3)
        if (f.size == 3) ScanItem(f[0], f[1].toLongOrNull() ?: 0, f[2]) else null
    }

    companion object {
        private val OFF_BY_DEFAULT = setOf("enabled", "include_system")
    }
}
