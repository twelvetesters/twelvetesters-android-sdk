package com.twelvetesters.sdk

/**
 * Usage recorded for one local calendar day.
 *
 * Durations come from the monotonic clock. Timestamps (`...AtMillis`) are wall-clock epoch
 * milliseconds and are informational only; the server decides whether a check-in is accepted.
 */
public data class DailyVerification(
    /** Local calendar day, `YYYY-MM-DD`. */
    public val dayKey: String,
    /** IANA time zone used to compute [dayKey]. */
    public val timeZoneId: String,
    public val requiredSeconds: Int,
    public val qualifyingMillis: Long,
    /** Number of separate periods in which usage was counted. */
    public val activePeriods: Int,
    public val firstActiveAtMillis: Long?,
    public val lastActiveAtMillis: Long?,
    public val completedAtMillis: Long?,
    public val reportStatus: ReportStatus,
    public val events: List<ActivityEvent>,
) {
    public val qualifyingSeconds: Long get() = qualifyingMillis / 1000

    public val isCompleted: Boolean get() = completedAtMillis != null
}

public data class ActivityEvent(
    public val type: ActivityEventType,
    public val atMillis: Long,
)

public enum class ActivityEventType {
    /** The first Activity of the app became visible. */
    FOREGROUND,

    /** No Activity of the app is visible any more. */
    BACKGROUND,
    RESUMED,
    PAUSED,

    /** The last Activity finished. */
    CLOSED,

    /** Detected on the next launch: the process ended while the app was in the foreground. */
    PROCESS_TERMINATED,
}

public enum class ReportStatus {
    NOT_SUBMITTED,
    SUBMITTING,
    ACCEPTED,
    REJECTED,

    /** Submission failed and will be retried the next time the app comes to the foreground. */
    FAILED,

    /** Development mode: kept on the device, never sent. */
    RECORDED_LOCALLY,
}

public fun interface VerificationListener {
    /** Called on the main thread when the daily verification changes. */
    public fun onVerificationChanged(verification: DailyVerification)
}
