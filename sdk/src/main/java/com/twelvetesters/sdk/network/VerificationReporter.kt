package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.ReportStatus
import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Why a submission did not go through, which decides what the tester is told. */
internal enum class ReportIssue {
    NONE,

    /** Offline, timeout, rate limit or server error. Retried automatically. */
    RETRYING,

    /** The app key or this device's link no longer works. Only a screenshot can count the day. */
    DISCONNECTED,

    /** The testing session is no longer active. Nothing to upload. */
    SESSION_ENDED,

    /** The phone's date or time is off, so the day can't be matched. */
    WRONG_DATE,
}

internal data class SubmitOutcome(val status: ReportStatus, val issue: ReportIssue)

/** Delivers a completed day. [callback] runs on a background thread. */
internal interface VerificationReporter {
    fun submit(
        payload: DailyCheckInPayload,
        assignmentToken: String?,
        callback: (SubmitOutcome) -> Unit,
    )
}

internal fun networkExecutor(): Executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "TwelveTesters-Network").apply { isDaemon = true }
}

/** Development mode: logs the payload that would be sent and keeps the result on the device. */
internal class DevelopmentVerificationReporter(
    private val executor: Executor = networkExecutor(),
) : VerificationReporter {
    override fun submit(
        payload: DailyCheckInPayload,
        assignmentToken: String?,
        callback: (SubmitOutcome) -> Unit,
    ) {
        executor.execute {
            SdkLog.d("Development mode, check-in not sent: ${payload.toJson()}")
            callback(SubmitOutcome(ReportStatus.RECORDED_LOCALLY, ReportIssue.NONE))
        }
    }
}

/** [endpoint] is null when the configured URL may not be used by this build; nothing is sent. */
internal class HttpsVerificationReporter(
    private val endpoint: URL?,
    private val appKey: String,
    private val executor: Executor = networkExecutor(),
) : VerificationReporter {

    override fun submit(
        payload: DailyCheckInPayload,
        assignmentToken: String?,
        callback: (SubmitOutcome) -> Unit,
    ) {
        executor.execute {
            val outcome = try {
                post(payload.toJson().toByteArray(Charsets.UTF_8), assignmentToken)
            } catch (error: IOException) {
                SdkLog.w("Check-in submission failed: ${error.message}")
                SubmitOutcome(ReportStatus.FAILED, ReportIssue.RETRYING)
            } catch (error: RuntimeException) {
                SdkLog.e("Check-in submission failed", error)
                SubmitOutcome(ReportStatus.FAILED, ReportIssue.RETRYING)
            }
            callback(outcome)
        }
    }

    private fun post(body: ByteArray, assignmentToken: String?): SubmitOutcome {
        if (assignmentToken.isNullOrBlank()) return SubmitOutcome(ReportStatus.REJECTED, ReportIssue.DISCONNECTED)
        if (endpoint == null) {
            SdkLog.e("Check-ins must be sent over HTTPS.")
            return SubmitOutcome(ReportStatus.REJECTED, ReportIssue.DISCONNECTED)
        }
        val connection = endpoint.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $assignmentToken")
            connection.setRequestProperty("X-TwelveTesters-App-Key", appKey)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val reason = if (code == 422) errorReason(connection) else null
            if (code !in 200..299 && code != HttpURLConnection.HTTP_CONFLICT) {
                SdkLog.w("Check-in not accepted ($code${reason?.let { ", $it" } ?: ""}).")
            }
            return SubmitOutcome(statusForResponse(code), issueForResponse(code, reason))
        } finally {
            connection.disconnect()
        }
    }

    private fun errorReason(connection: HttpURLConnection): String? = try {
        val body = connection.errorStream?.use { it.readBytes().take(MAX_ERROR_BYTES).toByteArray() }
            ?.toString(Charsets.UTF_8)
        body?.let { JSONObject(it).optString("reason").ifBlank { null } }
    } catch (error: IOException) {
        null
    } catch (error: JSONException) {
        null
    }

    internal companion object {
        const val CHECK_IN_PATH = "/api/sdk/v1/check-ins"
        private const val TIMEOUT_MILLIS = 15_000
        private const val MAX_ERROR_BYTES = 2_048

        fun statusForResponse(code: Int): ReportStatus = when {
            code in 200..299 -> ReportStatus.ACCEPTED
            // The server already holds this day's check-in.
            code == HttpURLConnection.HTTP_CONFLICT -> ReportStatus.ACCEPTED
            // 403 means the developer revoked the app key; a restore should still deliver the day.
            code == 403 || code == 408 || code == 429 || code >= 500 -> ReportStatus.FAILED
            else -> ReportStatus.REJECTED
        }

        fun issueForResponse(code: Int, reason: String?): ReportIssue = when {
            code in 200..299 || code == HttpURLConnection.HTTP_CONFLICT -> ReportIssue.NONE
            code == 408 || code == 429 || code >= 500 -> ReportIssue.RETRYING
            code == 410 -> ReportIssue.SESSION_ENDED
            code == 422 && reason == "after_session" -> ReportIssue.SESSION_ENDED
            code == 422 && (reason == "outside_window" || reason == "before_session") -> ReportIssue.WRONG_DATE
            else -> ReportIssue.DISCONNECTED
        }
    }
}
