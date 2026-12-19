package com.twelvetesters.sdk.tracking

import com.twelvetesters.sdk.DailyVerification
import java.util.TimeZone

internal class FakeClock(
    var elapsed: Long = 1_000_000L,
    var wall: Long = 1_781_006_400_000L, // 2026-06-09T12:00:00Z
    var zone: TimeZone = TimeZone.getTimeZone("UTC"),
) : Clock {
    override fun elapsedRealtimeMillis(): Long = elapsed

    override fun currentTimeMillis(): Long = wall

    override fun timeZone(): TimeZone = zone

    fun advance(millis: Long) {
        elapsed += millis
        wall += millis
    }
}

internal class InMemoryVerificationStore : VerificationStore {
    private val records = mutableMapOf<String, DailyVerification>()

    override fun load(dayKey: String): DailyVerification? = records[dayKey]

    override fun save(record: DailyVerification) {
        records[record.dayKey] = record
    }

    override fun all(): List<DailyVerification> = records.values.sortedByDescending { it.dayKey }

    override fun clear() {
        records.clear()
    }
}
