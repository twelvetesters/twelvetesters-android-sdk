package com.twelvetesters.sdk.internal

import android.content.Context

/** Small SDK state that is not part of a daily record. */
internal class SdkPreferences(context: Context) {
    private val preferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    var verificationActive: Boolean
        get() = preferences.getBoolean(KEY_VERIFICATION_ACTIVE, false)
        set(value) = preferences.edit().putBoolean(KEY_VERIFICATION_ACTIVE, value).apply()

    var assignmentToken: String?
        get() = preferences.getString(KEY_ASSIGNMENT_TOKEN, null)
        set(value) = preferences.edit().putString(KEY_ASSIGNMENT_TOKEN, value).apply()

    /** Token registered with a link code that the tester has not entered yet. */
    var pendingLinkToken: String?
        get() = preferences.getString(KEY_PENDING_LINK_TOKEN, null)
        set(value) = preferences.edit().putString(KEY_PENDING_LINK_TOKEN, value).apply()

    /** True while the app is in the foreground; still true on launch means the process was killed. */
    var inForeground: Boolean
        get() = preferences.getBoolean(KEY_IN_FOREGROUND, false)
        set(value) = preferences.edit().putBoolean(KEY_IN_FOREGROUND, value).apply()

    var lastSeenAtMillis: Long
        get() = preferences.getLong(KEY_LAST_SEEN_AT, 0)
        set(value) = preferences.edit().putLong(KEY_LAST_SEEN_AT, value).apply()

    /** Day and foreground total last accepted by the server, so usage is only resent when it grows. */
    var reportedUsageDayKey: String?
        get() = preferences.getString(KEY_REPORTED_USAGE_DAY, null)
        set(value) = preferences.edit().putString(KEY_REPORTED_USAGE_DAY, value).apply()

    var reportedUsageSeconds: Long
        get() = preferences.getLong(KEY_REPORTED_USAGE_SECONDS, 0)
        set(value) = preferences.edit().putLong(KEY_REPORTED_USAGE_SECONDS, value).apply()

    /** Why the last submission for [reportIssueDayKey] failed, so the overlay survives a restart. */
    var reportIssueDayKey: String?
        get() = preferences.getString(KEY_REPORT_ISSUE_DAY, null)
        set(value) = preferences.edit().putString(KEY_REPORT_ISSUE_DAY, value).apply()

    var reportIssue: String?
        get() = preferences.getString(KEY_REPORT_ISSUE, null)
        set(value) = preferences.edit().putString(KEY_REPORT_ISSUE, value).apply()

    var overlayXFraction: Float
        get() = preferences.getFloat(KEY_OVERLAY_X, 1f)
        set(value) = preferences.edit().putFloat(KEY_OVERLAY_X, value).apply()

    var overlayYFraction: Float
        get() = preferences.getFloat(KEY_OVERLAY_Y, 0.2f)
        set(value) = preferences.edit().putFloat(KEY_OVERLAY_Y, value).apply()

    /** Last valid remote usage-sync config JSON downloaded from the server. */
    var cachedRemoteConfigJson: String?
        get() = preferences.getString(KEY_REMOTE_CONFIG_JSON, null)
        set(value) = preferences.edit().putString(KEY_REMOTE_CONFIG_JSON, value).apply()

    /** ETag returned alongside [cachedRemoteConfigJson] for lightweight 304 checks. */
    var cachedRemoteConfigEtag: String?
        get() = preferences.getString(KEY_REMOTE_CONFIG_ETAG, null)
        set(value) = preferences.edit().putString(KEY_REMOTE_CONFIG_ETAG, value).apply()

    /** Wall-clock timestamp of the last successful config fetch or 304 confirmation. */
    var cachedRemoteConfigFetchedAtMillis: Long
        get() = preferences.getLong(KEY_REMOTE_CONFIG_FETCHED_AT, 0L)
        set(value) = preferences.edit().putLong(KEY_REMOTE_CONFIG_FETCHED_AT, value).apply()

    fun clear() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "com.twelvetesters.sdk.state"
        const val KEY_VERIFICATION_ACTIVE = "verification_active"
        const val KEY_ASSIGNMENT_TOKEN = "assignment_token"
        const val KEY_PENDING_LINK_TOKEN = "pending_link_token"
        const val KEY_IN_FOREGROUND = "in_foreground"
        const val KEY_LAST_SEEN_AT = "last_seen_at"
        const val KEY_REPORTED_USAGE_DAY = "reported_usage_day"
        const val KEY_REPORTED_USAGE_SECONDS = "reported_usage_seconds"
        const val KEY_REPORT_ISSUE_DAY = "report_issue_day"
        const val KEY_REPORT_ISSUE = "report_issue"
        const val KEY_OVERLAY_X = "overlay_x"
        const val KEY_OVERLAY_Y = "overlay_y"
        const val KEY_REMOTE_CONFIG_JSON = "remote_config_json"
        const val KEY_REMOTE_CONFIG_ETAG = "remote_config_etag"
        const val KEY_REMOTE_CONFIG_FETCHED_AT = "remote_config_fetched_at"
    }
}
