package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor

/** What the SDK tells TwelveTesters when the host app starts. No tester or device data. */
internal data class ConnectionSignal(
    val sdkVersion: String,
    val packageName: String,
    val appVersionName: String,
    val appVersionCode: Int?,
    val debuggable: Boolean,
) {
    fun toJson(): String = JSONObject()
        .put("schemaVersion", SCHEMA_VERSION)
        .put("sdkVersion", sdkVersion)
        .put("packageName", packageName)
        .put("appVersionName", appVersionName)
        .putOpt("appVersionCode", appVersionCode)
        .put("buildType", if (debuggable) "debug" else "release")
        .toString()

    private companion object {
        const val SCHEMA_VERSION = 1
    }
}

/** Sends the connection signal once per process start. [endpoint] null means nothing is sent. */
internal class ConnectionReporter(
    private val endpoint: URL?,
    private val appKey: String,
    private val executor: Executor = networkExecutor(),
) {
    fun send(signal: ConnectionSignal) {
        if (endpoint == null) {
            SdkLog.e("Not connecting to TwelveTesters: apiBaseUrl must use HTTPS.")
            return
        }
        executor.execute {
            try {
                post(endpoint, signal.toJson().toByteArray(Charsets.UTF_8))
            } catch (error: IOException) {
                SdkLog.w(
                    "Couldn't reach TwelveTesters to connect: ${error.message}." +
                        ApiEndpoint.localNetworkHint(endpoint)
                )
            } catch (error: RuntimeException) {
                SdkLog.e("Connecting to TwelveTesters failed", error)
            }
        }
    }

    private fun post(endpoint: URL, body: ByteArray) {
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
            connection.setRequestProperty("X-TwelveTesters-App-Key", appKey)
            connection.outputStream.use { it.write(body) }

            val code = connection.responseCode
            if (code in 200..299) {
                SdkLog.i("Connected to TwelveTesters.")
            } else {
                SdkLog.w("TwelveTesters rejected the connection ($code): ${errorMessage(connection)}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun errorMessage(connection: HttpURLConnection): String {
        val body = connection.errorStream?.use { stream ->
            stream.readBytes().take(MAX_ERROR_BYTES).toByteArray().toString(Charsets.UTF_8)
        } ?: return "no details"
        return try {
            JSONObject(body).optString("error").ifBlank { "no details" }
        } catch (error: org.json.JSONException) {
            "no details"
        }
    }

    internal companion object {
        const val CONNECT_PATH = "/api/sdk/v1/connect"
        private const val TIMEOUT_MILLIS = 15_000
        private const val MAX_ERROR_BYTES = 2_048
    }
}
