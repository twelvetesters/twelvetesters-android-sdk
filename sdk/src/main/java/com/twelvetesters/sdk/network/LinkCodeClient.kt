package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor

internal data class LinkCodeResponse(
    val code: String,
    val deviceSecret: String,
)

internal sealed class LinkPollResult {
    data class Linked(val assignmentToken: String) : LinkPollResult()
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
    fun requestCode(packageName: String, callback: (LinkCodeResponse?) -> Unit) {
        executor.execute {
            val result = try {
                val url = requestEndpoint ?: return@execute callback(null)
                val body = JSONObject().put("packageName", packageName).toString()
                val (code, text) = post(url, body)
                if (code !in 200..299 || text == null) {
                    SdkLog.w("Link code request failed ($code)")
                    null
                } else {
                    val json = JSONObject(text)
                    val display = json.optString("code", "")
                    val secret = json.optString("deviceSecret", "")
                    if (display.isNotBlank() && secret.isNotBlank()) {
                        LinkCodeResponse(display, secret)
                    } else null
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

    fun pollStatus(deviceSecret: String, callback: (LinkPollResult) -> Unit) {
        executor.execute {
            val result = try {
                val url = statusEndpoint ?: return@execute callback(LinkPollResult.Failed)
                val body = JSONObject().put("deviceSecret", deviceSecret).toString()
                val (code, text) = post(url, body)
                if (code !in 200..299 || text == null) {
                    LinkPollResult.Failed
                } else {
                    val json = JSONObject(text)
                    when (json.optString("status", "")) {
                        "linked" -> {
                            val token = json.optString("assignmentToken", "")
                            if (token.isNotBlank()) LinkPollResult.Linked(token) else LinkPollResult.Failed
                        }
                        "pending" -> LinkPollResult.Pending
                        "expired", "revoked", "already_linked" -> LinkPollResult.Expired
                        else -> LinkPollResult.Failed
                    }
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
        const val LINK_CODE_PATH = "/api/sdk/v1/link-code"
        const val LINK_STATUS_PATH = "/api/sdk/v1/link-status"
        private const val TIMEOUT_MILLIS = 15_000
    }
}
