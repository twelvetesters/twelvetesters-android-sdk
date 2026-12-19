package com.twelvetesters.sdk.tracking

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class DayKeysTest {
    private val instant = 1_781_049_590_000L // 2026-06-09T23:59:50Z

    @Test
    fun usesTheGivenTimeZone() {
        assertEquals("2026-06-09", DayKeys.format(instant, TimeZone.getTimeZone("UTC")))
        assertEquals("2026-06-10", DayKeys.format(instant, TimeZone.getTimeZone("Asia/Karachi")))
        assertEquals("2026-06-09", DayKeys.format(instant, TimeZone.getTimeZone("America/New_York")))
    }

    @Test
    fun padsMonthAndDay() {
        assertEquals("2026-01-05", DayKeys.format(1_767_571_200_000L, TimeZone.getTimeZone("UTC")))
    }
}
