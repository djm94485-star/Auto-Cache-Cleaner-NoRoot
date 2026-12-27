package com.sh4d.autocachecleaner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager

/** Runs a scheduled clean, started by the alarm. */
class CleanService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private fun note(text: String): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_leaf).setContentTitle("Auto Cache Cleaner").setContentText(text).build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Cleaning", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, note("Cleaning caches..."))
        val store = Store(this)
        val power = getSystemService(PowerManager::class.java)

        if (!store.flag("enabled")) return stop(startId)
        val since = store.long("defer_since")
        val waitedLong = since > 0 && System.currentTimeMillis() - since > 3 * 3_600_000L
        if (Jobs.busy || (store.flag("only_idle") && power.isInteractive && !waitedLong)) {
            if (since == 0L) store.setLong("defer_since", System.currentTimeMillis())
            Alarms.retry(this)
            return stop(startId)
        }
        store.setLong("defer_since", 0)
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cleaner:run").apply { acquire(10 * 60_000L) }
        startClean(this, store, true) { message ->
            if (store.flag("notify")) manager.notify(2, note(message ?: "Scheduled clean failed. See the Log tab."))
            Alarms.arm(this)
            if (lock.isHeld) lock.release()
            stop(startId)
        }
        return START_NOT_STICKY
    }

    private fun stop(startId: Int): Int {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        return START_NOT_STICKY
    }

    private companion object { const val CHANNEL = "clean" }
}
