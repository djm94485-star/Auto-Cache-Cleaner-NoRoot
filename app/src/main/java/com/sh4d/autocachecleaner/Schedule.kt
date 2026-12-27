package com.sh4d.autocachecleaner

import java.util.Calendar

/** Pure time maths for the scheduler. */
object Schedule {
    /** Next run after [now]. [times] are "HH:mm"; used when [daily] is true. */
    fun next(now: Long, daily: Boolean, times: List<String>, hours: Int, last: Long): Long {
        if (!daily) return maxOf(now + 60_000, last + hours * 3_600_000L)
        return times.ifEmpty { listOf("03:00") }.minOf { t ->
            val c = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, t.substringBefore(':').toInt())
                set(Calendar.MINUTE, t.substringAfter(':').toInt())
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
            c.timeInMillis
        }
    }
}
