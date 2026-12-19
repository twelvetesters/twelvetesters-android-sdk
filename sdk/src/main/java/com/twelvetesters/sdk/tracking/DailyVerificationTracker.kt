package com.twelvetesters.sdk.tracking

import com.twelvetesters.sdk.ActivityEvent
import com.twelvetesters.sdk.ActivityEventType
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus

/**
 * Accumulates qualifying foreground time into one record per local calendar day.
 *
 * Time is added only between [startCounting] and [stopCounting], measured with the monotonic
 * clock. The running mark lives in memory only, so time while the process is dead is never
 * counted. Must be used from a single thread.
 */
internal class DailyVerificationTracker(
    private val clock: Clock,
    private val store: VerificationStore,
    private val requiredSeconds: Int,
    private val onCompleted: (DailyVerification) -> Unit,
) {
    private var record: DailyVerification = loadOrCreate(currentDayKey())
    private var countingSinceElapsed: Long? = null
    private var lastPersistedElapsed: Long = clock.elapsedRealtimeMillis()

    val isCounting: Boolean get() = countingSinceElapsed != null

    fun current(): DailyVerification {
        rollOverIfNeeded()
        return record
    }

    /** Recorded time plus the not-yet-accumulated part of the running period. */
    fun liveMillis(): Long {
        val mark = countingSinceElapsed ?: return record.qualifyingMillis
        val pending = (clock.elapsedRealtimeMillis() - mark).coerceIn(0, MAX_ACCOUNTED_GAP_MILLIS)
        return record.qualifyingMillis + pending
    }

    /** Today's record and stored earlier days, newest day first. */
    fun history(): List<DailyVerification> =
        (store.all().filter { it.dayKey != record.dayKey } + record).sortedByDescending { it.dayKey }

    fun startCounting() {
        if (countingSinceElapsed != null) return
        rollOverIfNeeded()
        countingSinceElapsed = clock.elapsedRealtimeMillis()
        beginActivePeriod()
        persist()
    }

    fun stopCounting() {
        if (countingSinceElapsed == null) return
        accumulate()
        countingSinceElapsed = null
        persist()
    }

    /** Called periodically while counting; folds elapsed time into the record. */
    fun checkpoint() {
        if (countingSinceElapsed == null) {
            rollOverIfNeeded()
            return
        }
        accumulate()
        if (clock.elapsedRealtimeMillis() - lastPersistedElapsed >= PERSIST_INTERVAL_MILLIS) {
            persist()
        }
    }

    fun recordEvent(type: ActivityEventType, atMillis: Long = clock.currentTimeMillis()) {
        val dayKey = DayKeys.format(atMillis, clock.timeZone())
        updateRecord(dayKey) { existing ->
            existing.copy(events = (existing.events + ActivityEvent(type, atMillis)).takeLast(MAX_EVENTS))
        }
    }

    fun updateReportStatus(dayKey: String, status: ReportStatus) {
        updateRecord(dayKey) { it.copy(reportStatus = status) }
    }

    /** Completed days whose check-in has not been delivered yet. */
    fun pendingSubmissions(): List<DailyVerification> =
        history().filter {
            it.isCompleted &&
                (it.reportStatus == ReportStatus.NOT_SUBMITTED || it.reportStatus == ReportStatus.FAILED)
        }

    /** A submission in flight when the process died must be retried. */
    fun resetInterruptedSubmissions() {
        history().filter { it.reportStatus == ReportStatus.SUBMITTING }
            .forEach { updateReportStatus(it.dayKey, ReportStatus.FAILED) }
    }

    /** Marks today done when the server has already recorded today's check-in. */
    fun markTodayAccepted() {
        rollOverIfNeeded()
        if (record.isCompleted) return
        val nowWall = clock.currentTimeMillis()
        record = record.copy(
            qualifyingMillis = maxOf(record.qualifyingMillis, requiredSeconds * 1000L),
            completedAtMillis = nowWall,
            reportStatus = ReportStatus.ACCEPTED,
        )
        persist()
    }

    fun reset() {
        countingSinceElapsed = null
        store.clear()
        record = createRecord(currentDayKey())
    }

    private fun accumulate() {
        val mark = countingSinceElapsed ?: return
        val nowElapsed = clock.elapsedRealtimeMillis()
        val delta = (nowElapsed - mark).coerceIn(0, MAX_ACCOUNTED_GAP_MILLIS)
        countingSinceElapsed = nowElapsed

        val nowWall = clock.currentTimeMillis()
        val millis = record.qualifyingMillis + delta
        val newlyCompleted = !record.isCompleted && millis >= requiredSeconds * 1000L
        record = record.copy(
            qualifyingMillis = millis,
            lastActiveAtMillis = nowWall,
            completedAtMillis = record.completedAtMillis ?: if (newlyCompleted) nowWall else null,
        )
        if (newlyCompleted) {
            persist()
            onCompleted(record)
        }
        rollOverIfNeeded()
    }

    private fun rollOverIfNeeded() {
        val dayKey = currentDayKey()
        if (dayKey == record.dayKey) return
        persist()
        record = loadOrCreate(dayKey)
        if (countingSinceElapsed != null) beginActivePeriod()
        persist()
    }

    private fun beginActivePeriod() {
        val nowWall = clock.currentTimeMillis()
        record = record.copy(
            activePeriods = record.activePeriods + 1,
            firstActiveAtMillis = record.firstActiveAtMillis ?: nowWall,
            lastActiveAtMillis = nowWall,
        )
    }

    private fun updateRecord(dayKey: String, transform: (DailyVerification) -> DailyVerification) {
        if (dayKey == record.dayKey) {
            record = transform(record)
            persist()
        } else {
            store.load(dayKey)?.let { store.save(transform(it)) }
        }
    }

    private fun persist() {
        store.save(record)
        lastPersistedElapsed = clock.elapsedRealtimeMillis()
    }

    private fun loadOrCreate(dayKey: String): DailyVerification {
        val stored = store.load(dayKey) ?: return createRecord(dayKey)
        return if (stored.isCompleted) stored else stored.copy(requiredSeconds = requiredSeconds)
    }

    private fun createRecord(dayKey: String) = DailyVerification(
        dayKey = dayKey,
        timeZoneId = clock.timeZone().id,
        requiredSeconds = requiredSeconds,
        qualifyingMillis = 0,
        activePeriods = 0,
        firstActiveAtMillis = null,
        lastActiveAtMillis = null,
        completedAtMillis = null,
        reportStatus = ReportStatus.NOT_SUBMITTED,
        events = emptyList(),
    )

    private fun currentDayKey(): String = DayKeys.format(clock.currentTimeMillis(), clock.timeZone())

    companion object {
        /**
         * Longest gap credited between two checkpoints. Checkpoints run every second while
         * counting, so a larger gap means the main thread stalled or a pause was missed.
         */
        const val MAX_ACCOUNTED_GAP_MILLIS = 5_000L
        const val PERSIST_INTERVAL_MILLIS = 1_000L
        const val MAX_EVENTS = 100
    }
}
