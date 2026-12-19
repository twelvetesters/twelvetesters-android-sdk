package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor

internal sealed class LinkPollResult {
    /** [todayRecorded] is null from servers that predate the field. */
    data class Linked(val todayRecorded: Boolean?) : LinkPollResult()
    data object Pending : LinkPollResult()
    data object Expired : LinkPollResult()
    data object Failed : LinkPollResult()
}

internal class LinkCodeClient(
    private val requestEndpoint: URL?,
    private val statusEndpoint: URL?,
    private val appKey: String,
    private val executor: Executor = networkExecutor(),
) {
    /** Registers [deviceToken] with a new link code and returns the code to show the tester. */
    fun requestCode(
        packageName: String,
        deviceToken: String,
        timeZoneId: String,
        callback: (String?) -> Unit,
    ) {
        executor.execute {
            val result = try {
                val url = requestEndpoint ?: return@execute callback(null)
                val body = JSONObject()
                    .put("packageName", packageName)
                    .put("deviceToken", deviceToken)
                    .put("timeZone", timeZoneId)
                    .toString()
                val (code, text) = post(url, body)
                if (code !in 200..299 || text == null) {
                    SdkLog.w("Link code request failed ($code)")
                    null
                } else {
                    JSONObject(text).optString("code", "").takeIf { it.isNotBlank() }
                }
            } catch (e: IOException) {
                SdkLog.w("Link code request error: ${e.message}." + (requestEndpoint?.let(ApiEndpoint::localNetworkHint) ?: ""))
                null
            } catch (e: Exception) {
                SdkLog.w("Link code request error: ${e.message}")
                null
            }
            callback(result)
        }
    }

    fun pollStatus(deviceToken: String, callback: (LinkPollResult) -> Unit) {
        executor.execute {
            val result = try {
                val url = statusEndpoint ?: return@execute callback(LinkPollResult.Failed)
                val body = JSONObject().put("deviceToken", deviceToken).toString()
                val (code, text) = post(url, body)
                when {
                    code == HttpURLConnection.HTTP_NOT_FOUND -> LinkPollResult.Expired
                    code !in 200..299 || text == null -> LinkPollResult.Failed
                    else -> parsePollResponse(JSONObject(text))
                }
            } catch (e: IOException) {
                LinkPollResult.Failed
            } catch (e: Exception) {
                LinkPollResult.Failed
            }
            callback(result)
        }
    }

    private fun post(url: URL, jsonBody: String): Pair<Int, String?> {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-TwelveTesters-App-Key", appKey)
            connection.outputStream.use { it.write(bytes) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            return code to text
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        fun parsePollResponse(json: JSONObject): LinkPollResult = when (json.optString("status", "")) {
            "linked" -> LinkPollResult.Linked(
                if (json.has("todayRecorded")) json.optBoolean("todayRecorded") else null,
            )
            "pending" -> LinkPollResult.Pending
            "expired", "revoked" -> LinkPollResult.Expired
            else -> LinkPollResult.Failed
        }

        const val LINK_CODE_PATH = "/api/sdk/v1/link-code"
        const val LINK_STATUS_PATH = "/api/sdk/v1/link-status"
        private const val TIMEOUT_MILLIS = 15_000
    }
}
