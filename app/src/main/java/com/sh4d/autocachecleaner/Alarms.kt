package com.sh4d.autocachecleaner

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Alarms {
    private const val DEFER_MS = 15 * 60_000L

    private fun intent(c: Context) = PendingIntent.getForegroundService(
        c, 1, Intent(c, CleanService::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun set(c: Context, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c))
        }
    }

    /** Sets the next alarm, or cancels it when auto clean is off. */
    fun arm(c: Context) {
        val s = Store(c)
        if (!s.flag("enabled")) {
            c.getSystemService(AlarmManager::class.java).cancel(intent(c))
            s.setLong("next", 0)
            return
        }
        val now = System.currentTimeMillis()
        val at = Schedule.next(now, s.daily, s.times, s.hours, s.long("last_time"))
        s.setLong("next", at)
        set(c, at)
    }

    fun retry(c: Context) {
        val at = System.currentTimeMillis() + DEFER_MS
        Store(c).setLong("next", at)
        set(c, at)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = Store(context)
        val next = s.long("next")
        // the phone was off at the scheduled time: run shortly after boot
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && s.flag("enabled") && next in 1 until System.currentTimeMillis()) {
            Alarms.retry(context)
        } else Alarms.arm(context)
    }
}
