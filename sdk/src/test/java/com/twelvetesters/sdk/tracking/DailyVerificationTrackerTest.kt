package com.twelvetesters.sdk.tracking

import com.twelvetesters.sdk.ActivityEventType
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DailyVerificationTrackerTest {
    private lateinit var clock: FakeClock
    private lateinit var store: InMemoryVerificationStore
    private val completions = mutableListOf<DailyVerification>()

    @Before
    fun setUp() {
        clock = FakeClock()
        store = InMemoryVerificationStore()
        completions.clear()
    }

    private fun newTracker(requiredSeconds: Int = 30) =
        DailyVerificationTracker(clock, store, requiredSeconds) { completions += it }

    private fun DailyVerificationTracker.runFor(seconds: Int) {
        repeat(seconds) {
            clock.advance(1_000)
            checkpoint()
        }
    }

    @Test
    fun countsOnlyWhileCounting() {
        val tracker = newTracker()
        tracker.startCounting()
        tracker.runFor(10)
        tracker.stopCounting()

        clock.advance(60_000)
        tracker.checkpoint()

        assertEquals(10_000L, tracker.current().qualifyingMillis)
        assertEquals(1, tracker.current().activePeriods)
    }

    @Test
    fun resumesAfterPauseWithoutCountingPausedTime() {
        val tracker = newTracker()
        tracker.startCounting()
        tracker.runFor(5)
        tracker.stopCounting()
        clock.advance(120_000)
        tracker.startCounting()
        tracker.runFor(7)
        tracker.stopCounting()

        assertEquals(12_000L, tracker.current().qualifyingMillis)
        assertEquals(2, tracker.current().activePeriods)
    }

    @Test
    fun completesOnceWhenRequirementReached() {
        val tracker = newTracker(requiredSeconds = 30)
        tracker.startCounting()
        tracker.runFor(29)
        assertFalse(tracker.current().isCompleted)

        tracker.runFor(1)
        assertTrue(tracker.current().isCompleted)

        tracker.runFor(20)
        assertEquals(1, completions.size)
        assertEquals(50L, tracker.current().qualifyingSeconds)
    }

    @Test
    fun repeatedStartDoesNotDoubleCount() {
        val tracker = newTracker()
        tracker.startCounting()
        clock.advance(3_000)
        tracker.startCounting()
        tracker.stopCounting()
        tracker.stopCounting()

        assertEquals(3_000L, tracker.current().qualifyingMillis)
        assertEquals(1, tracker.current().activePeriods)
    }

    @Test
    fun progressSurvivesProcessRestartWithoutCountingDowntime() {
        val first = newTracker()
        first.startCounting()
        first.runFor(12)
        first.stopCounting()

        // Process dies; the device keeps running for ten minutes.
        clock.advance(600_000)

        val second = newTracker()
        assertEquals(12_000L, second.current().qualifyingMillis)
        second.startCounting()
        second.runFor(3)
        second.stopCounting()
        assertEquals(15_000L, second.current().qualifyingMillis)
    }

    @Test
    fun processKilledWhileCountingKeepsLastCheckpoint() {
        val first = newTracker()
        first.startCounting()
        first.runFor(6)
        clock.advance(500) // Killed between checkpoints.
        clock.advance(300_000)

        val second = newTracker()
        assertEquals(6_000L, second.current().qualifyingMillis)
        assertFalse(second.isCounting)
    }

    @Test
    fun largeGapBetweenCheckpointsIsCapped() {
        val tracker = newTracker()
        tracker.startCounting()
        clock.advance(10 * 60_000)
        tracker.checkpoint()

        assertEquals(DailyVerificationTracker.MAX_ACCOUNTED_GAP_MILLIS, tracker.current().qualifyingMillis)
    }

    @Test
    fun wallClockChangeDoesNotAffectDuration() {
        val tracker = newTracker()
        tracker.startCounting()
        clock.elapsed += 1_000
        clock.wall += 3 * 60 * 60_000 // User moves the clock forward three hours.
        tracker.checkpoint()
        tracker.stopCounting()

        assertEquals(1_000L, tracker.current().qualifyingMillis)
    }

    @Test
    fun rollsOverAtMidnight() {
        clock.wall = 1_781_049_590_000L // 2026-06-09T23:59:50Z
        val tracker = newTracker()
        tracker.startCounting()
        tracker.runFor(8)
        assertEquals("2026-06-09", tracker.current().dayKey)

        tracker.runFor(5)
        tracker.stopCounting()

        val today = tracker.current()
        assertEquals("2026-06-10", today.dayKey)
        assertEquals(1, today.activePeriods)
        val yesterday = store.load("2026-06-09")
        assertNotNull(yesterday)
        assertEquals(13_000L, yesterday!!.qualifyingMillis + today.qualifyingMillis)
    }

    @Test
    fun recordsEventsAgainstTheirDay() {
        val tracker = newTracker()
        tracker.recordEvent(ActivityEventType.FOREGROUND)
        tracker.recordEvent(ActivityEventType.RESUMED)

        val events = tracker.current().events.map { it.type }
        assertEquals(listOf(ActivityEventType.FOREGROUND, ActivityEventType.RESUMED), events)
    }

    @Test
    fun eventListIsBounded() {
        val tracker = newTracker()
        repeat(DailyVerificationTracker.MAX_EVENTS + 20) { tracker.recordEvent(ActivityEventType.RESUMED) }

        assertEquals(DailyVerificationTracker.MAX_EVENTS, tracker.current().events.size)
    }

    @Test
    fun pendingSubmissionsIncludeCompletedUnsentDays() {
        val tracker = newTracker(requiredSeconds = 2)
        tracker.startCounting()
        tracker.runFor(2)
        tracker.stopCounting()
        assertEquals(1, tracker.pendingSubmissions().size)

        tracker.updateReportStatus(tracker.current().dayKey, ReportStatus.SUBMITTING)
        assertTrue(tracker.pendingSubmissions().isEmpty())

        tracker.resetInterruptedSubmissions()
        assertEquals(ReportStatus.FAILED, tracker.current().reportStatus)
        assertEquals(1, tracker.pendingSubmissions().size)

        tracker.updateReportStatus(tracker.current().dayKey, ReportStatus.ACCEPTED)
        assertTrue(tracker.pendingSubmissions().isEmpty())
    }

    @Test
    fun resetClearsProgress() {
        val tracker = newTracker()
        tracker.startCounting()
        tracker.runFor(4)
        tracker.reset()

        assertFalse(tracker.isCounting)
        assertEquals(0L, tracker.current().qualifyingMillis)
        assertNull(store.load(tracker.current().dayKey))
    }
}
