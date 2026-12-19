package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.ReportStatus
import com.twelvetesters.sdk.internal.SdkLog
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Delivers a completed day. [callback] runs on a background thread. */
internal interface VerificationReporter {
    fun submit(
        payload: DailyCheckInPayload,
        assignmentToken: String?,
        callback: (ReportStatus) -> Unit,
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
        callback: (ReportStatus) -> Unit,
    ) {
        executor.execute {
            SdkLog.d("Development mode, check-in not sent: ${payload.toJson()}")
            callback(ReportStatus.RECORDED_LOCALLY)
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
        callback: (ReportStatus) -> Unit,
    ) {
        executor.execute {
            val status = try {
                post(payload.toJson().toByteArray(Charsets.UTF_8), assignmentToken)
            } catch (error: IOException) {
                SdkLog.w("Check-in submission failed: ${error.message}")
                ReportStatus.FAILED
            } catch (error: RuntimeException) {
                SdkLog.e("Check-in submission failed", error)
                ReportStatus.FAILED
            }
            callback(status)
        }
    }

    private fun post(body: ByteArray, assignmentToken: String?): ReportStatus {
        if (assignmentToken.isNullOrBlank()) return ReportStatus.REJECTED
        if (endpoint == null) {
            SdkLog.e("Check-ins must be sent over HTTPS.")
            return ReportStatus.REJECTED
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
            return statusForResponse(connection.responseCode)
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        const val CHECK_IN_PATH = "/api/sdk/v1/check-ins"
        private const val TIMEOUT_MILLIS = 15_000

        fun statusForResponse(code: Int): ReportStatus = when {
            code in 200..299 -> ReportStatus.ACCEPTED
            // The server already holds this day's check-in.
            code == HttpURLConnection.HTTP_CONFLICT -> ReportStatus.ACCEPTED
            // 403 means the developer revoked the app key; a restore should still deliver the day.
            code == 403 || code == 408 || code == 429 || code >= 500 -> ReportStatus.FAILED
            else -> ReportStatus.REJECTED
        }
    }
}
