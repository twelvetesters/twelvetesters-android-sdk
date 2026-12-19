package com.twelvetesters.sdk.tracking

import android.os.SystemClock
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal interface Clock {
    /** Monotonic time, unaffected by wall-clock changes. Used for every duration. */
    fun elapsedRealtimeMillis(): Long

    /** Wall-clock time. Used only for day keys and informational timestamps. */
    fun currentTimeMillis(): Long

    fun timeZone(): TimeZone
}

internal object SystemClockSource : Clock {
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()

    override fun currentTimeMillis(): Long = System.currentTimeMillis()

    override fun timeZone(): TimeZone = TimeZone.getDefault()
}

internal object DayKeys {
    fun format(epochMillis: Long, timeZone: TimeZone): String {
        val calendar = Calendar.getInstance(timeZone, Locale.US)
        calendar.timeInMillis = epochMillis
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH),
        )
    }
}
