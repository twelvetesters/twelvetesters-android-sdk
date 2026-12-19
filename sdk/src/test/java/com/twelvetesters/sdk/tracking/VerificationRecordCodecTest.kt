package com.twelvetesters.sdk.tracking

import com.twelvetesters.sdk.ActivityEvent
import com.twelvetesters.sdk.ActivityEventType
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerificationRecordCodecTest {

    @Test
    fun roundTripsARecord() {
        val record = DailyVerification(
            dayKey = "2026-06-09",
            timeZoneId = "Europe/London",
            requiredSeconds = 30,
            qualifyingMillis = 31_250,
            activePeriods = 2,
            firstActiveAtMillis = 1_781_006_400_000L,
            lastActiveAtMillis = 1_781_006_460_000L,
            completedAtMillis = 1_781_006_450_000L,
            reportStatus = ReportStatus.FAILED,
            events = listOf(
                ActivityEvent(ActivityEventType.FOREGROUND, 1_781_006_400_000L),
                ActivityEvent(ActivityEventType.PROCESS_TERMINATED, 1_781_006_470_000L),
            ),
        )

        assertEquals(record, VerificationRecordCodec.decode(VerificationRecordCodec.encode(record)))
    }

    @Test
    fun keepsNullTimestamps() {
        val record = DailyVerification(
            dayKey = "2026-06-09",
            timeZoneId = "UTC",
            requiredSeconds = 30,
            qualifyingMillis = 0,
            activePeriods = 0,
            firstActiveAtMillis = null,
            lastActiveAtMillis = null,
            completedAtMillis = null,
            reportStatus = ReportStatus.NOT_SUBMITTED,
            events = emptyList(),
        )

        assertEquals(record, VerificationRecordCodec.decode(VerificationRecordCodec.encode(record)))
    }

    @Test
    fun rejectsCorruptOrUnknownData() {
        assertNull(VerificationRecordCodec.decode("not json"))
        assertNull(VerificationRecordCodec.decode("""{"version":99}"""))
    }
}
