package com.twelvetesters.sdk.internal

import org.json.JSONException
import org.json.JSONObject

internal enum class UsageReportTrigger {
    PERIODIC,
    FOREGROUND,
    BACKGROUND,
}

/**
 * Remotely configurable usage-synchronisation settings (SDK 0.6.2+).
 *
 * Applies ONLY to post-check-in cumulative usage uploads. It never alters the
 * 15-second daily check-in requirement or initial check-in / connection retries.
 */
internal data class RemoteUsageConfig(
    val configVersion: Int = DEFAULT_CONFIG_VERSION,
    val usageReportingEnabled: Boolean = DEFAULT_USAGE_REPORTING_ENABLED,
    val usageReportIntervalSeconds: Long = DEFAULT_USAGE_REPORT_INTERVAL_SECONDS,
    val usageReportMinDeltaSeconds: Long = DEFAULT_USAGE_REPORT_MIN_DELTA_SECONDS,
    val reportOnBackground: Boolean = DEFAULT_REPORT_ON_BACKGROUND,
    val reportOnForeground: Boolean = DEFAULT_REPORT_ON_FOREGROUND,
    val usageRetryDelaySeconds: Long = DEFAULT_USAGE_RETRY_DELAY_SECONDS,
    val refreshIntervalSeconds: Long = DEFAULT_REFRESH_INTERVAL_SECONDS,
) {
    val usageReportIntervalMillis: Long get() = usageReportIntervalSeconds * 1_000L
    val usageRetryDelayMillis: Long get() = usageRetryDelaySeconds * 1_000L
    val refreshIntervalMillis: Long get() = refreshIntervalSeconds * 1_000L

    fun allowsTrigger(trigger: UsageReportTrigger): Boolean {
        if (!usageReportingEnabled) return false
        return when (trigger) {
            UsageReportTrigger.PERIODIC -> true
            UsageReportTrigger.BACKGROUND -> reportOnBackground
            UsageReportTrigger.FOREGROUND -> reportOnForeground
        }
    }

    fun shouldReportUsage(totalSeconds: Long, reportedSeconds: Long): Boolean =
        totalSeconds - reportedSeconds >= usageReportMinDeltaSeconds

    fun isRetryBlocked(nowElapsedMillis: Long, lastFailureElapsedMillis: Long): Boolean {
        if (lastFailureElapsedMillis == Long.MIN_VALUE) return false
        val elapsed = nowElapsedMillis - lastFailureElapsedMillis
        return elapsed in 0 until usageRetryDelayMillis
    }

    fun shouldRefresh(nowWallMillis: Long, lastFetchedAtWallMillis: Long): Boolean {
        if (lastFetchedAtWallMillis <= 0L) return true
        // If wall clock moved backwards, allow a refresh so stale cache cannot stick forever.
        if (nowWallMillis < lastFetchedAtWallMillis) return true
        return nowWallMillis - lastFetchedAtWallMillis >= refreshIntervalMillis
    }

    fun toCacheJson(): String = JSONObject()
        .put("schemaVersion", SCHEMA_VERSION)
        .put("configVersion", configVersion)
        .put("refreshIntervalSeconds", refreshIntervalSeconds)
        .put(
            "usageReporting",
            JSONObject()
                .put("enabled", usageReportingEnabled)
                .put("intervalSeconds", usageReportIntervalSeconds)
                .put("minDeltaSeconds", usageReportMinDeltaSeconds)
                .put("reportOnBackground", reportOnBackground)
                .put("reportOnForeground", reportOnForeground)
                .put("retryDelaySeconds", usageRetryDelaySeconds),
        )
        .toString()

    internal companion object {
        const val SCHEMA_VERSION = 1
        const val DEFAULT_CONFIG_VERSION = 1
        const val DEFAULT_USAGE_REPORTING_ENABLED = true
        const val DEFAULT_USAGE_REPORT_INTERVAL_SECONDS = 30L
        const val DEFAULT_USAGE_REPORT_MIN_DELTA_SECONDS = 1L
        const val DEFAULT_REPORT_ON_BACKGROUND = true
        const val DEFAULT_REPORT_ON_FOREGROUND = true
        const val DEFAULT_USAGE_RETRY_DELAY_SECONDS = 60L
        const val DEFAULT_REFRESH_INTERVAL_SECONDS = 300L

        const val MIN_INTERVAL_SECONDS = 10L
        const val MAX_INTERVAL_SECONDS = 3_600L
        const val MIN_DELTA_SECONDS = 1L
        const val MAX_DELTA_SECONDS = 1_800L
        const val MIN_RETRY_DELAY_SECONDS = 10L
        const val MAX_RETRY_DELAY_SECONDS = 3_600L
        const val MIN_REFRESH_INTERVAL_SECONDS = 60L
        const val MAX_REFRESH_INTERVAL_SECONDS = 86_400L

        val DEFAULT = RemoteUsageConfig()

        fun fromCacheJson(raw: String?): RemoteUsageConfig? {
            if (raw.isNullOrBlank()) return null
            return try {
                parse(JSONObject(raw))
            } catch (error: JSONException) {
                null
            }
        }

        /**
         * Strictly parses and validates a remote config JSON object.
         * Returns null if any required field is missing, wrongly typed, or out of safe bounds.
         */
        fun parse(json: JSONObject): RemoteUsageConfig? {
            if (json.has("schemaVersion")) {
                val schemaVersion = strictLong(json, "schemaVersion") ?: return null
                if (schemaVersion != SCHEMA_VERSION.toLong()) return null
            }

            val configVersionLong = strictLong(json, "configVersion") ?: return null
            if (configVersionLong < 1L || configVersionLong > Int.MAX_VALUE.toLong()) return null

            val refreshIntervalSeconds = if (json.has("refreshIntervalSeconds")) {
                val parsed = strictLong(json, "refreshIntervalSeconds") ?: return null
                if (parsed !in MIN_REFRESH_INTERVAL_SECONDS..MAX_REFRESH_INTERVAL_SECONDS) return null
                parsed
            } else {
                DEFAULT_REFRESH_INTERVAL_SECONDS
            }

            val usage = json.opt("usageReporting") as? JSONObject ?: return null
            val enabled = strictBoolean(usage, "enabled") ?: return null
            val intervalSeconds = strictLong(usage, "intervalSeconds") ?: return null
            val minDeltaSeconds = strictLong(usage, "minDeltaSeconds") ?: return null
            val reportOnBackground = strictBoolean(usage, "reportOnBackground") ?: return null
            val reportOnForeground = strictBoolean(usage, "reportOnForeground") ?: return null
            val retryDelaySeconds = strictLong(usage, "retryDelaySeconds") ?: return null

            if (intervalSeconds !in MIN_INTERVAL_SECONDS..MAX_INTERVAL_SECONDS) return null
            if (minDeltaSeconds !in MIN_DELTA_SECONDS..MAX_DELTA_SECONDS) return null
            if (retryDelaySeconds !in MIN_RETRY_DELAY_SECONDS..MAX_RETRY_DELAY_SECONDS) return null

            return RemoteUsageConfig(
                configVersion = configVersionLong.toInt(),
                usageReportingEnabled = enabled,
                usageReportIntervalSeconds = intervalSeconds,
                usageReportMinDeltaSeconds = minDeltaSeconds,
                reportOnBackground = reportOnBackground,
                reportOnForeground = reportOnForeground,
                usageRetryDelaySeconds = retryDelaySeconds,
                refreshIntervalSeconds = refreshIntervalSeconds,
            )
        }

        private fun strictBoolean(json: JSONObject, key: String): Boolean? =
            if (json.has(key)) json.opt(key) as? Boolean else null

        private fun strictLong(json: JSONObject, key: String): Long? {
            if (!json.has(key)) return null
            return when (val value = json.opt(key)) {
                is Int -> value.toLong()
                is Long -> value
                is Short -> value.toLong()
                is Byte -> value.toLong()
                else -> null
            }
        }
    }
}
