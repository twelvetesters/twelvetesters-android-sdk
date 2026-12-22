package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.device.DeviceInfo
import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor

/**
 * What the SDK tells TwelveTesters when the host app starts. No tester data; a debug build
 * also names the developer's test device so the dashboard can show where it's running.
 * [installer] and [emulator] let the server count only Google Play installs on real devices
 * as the developer's closed-testing release.
 */
internal data class ConnectionSignal(
    val sdkVersion: String,
    val packageName: String,
    val appVersionName: String,
    val appVersionCode: Int?,
    val debuggable: Boolean,
    val device: DeviceInfo? = null,
    val installer: String? = null,
    val emulator: Boolean = false,
) {
    fun toJson(): String = JSONObject()
        .put("schemaVersion", SCHEMA_VERSION)
        .put("sdkVersion", sdkVersion)
        .put("packageName", packageName)
        .put("appVersionName", appVersionName)
        .putOpt("appVersionCode", appVersionCode)
        .put("buildType", if (debuggable) "debug" else "release")
        .put("installSource", installer.orEmpty())
        .put("emulator", emulator)
        .apply {
            if (debuggable && device != null) {
                put(
                    "device",
                    JSONObject()
                        .put("manufacturer", device.manufacturer)
                        .put("model", device.model)
                        .put("androidVersion", device.androidVersion),
                )
            }
        }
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
    fun send(signal: ConnectionSignal, onResult: (Boolean) -> Unit = {}) {
        if (endpoint == null) {
            SdkLog.e("Not connecting to TwelveTesters: apiBaseUrl must use HTTPS.")
            onResult(false)
            return
        }
        executor.execute {
            val ok = try {
                post(endpoint, signal.toJson().toByteArray(Charsets.UTF_8))
            } catch (error: IOException) {
                SdkLog.w(
                    "Couldn't reach TwelveTesters to connect: ${error.message}." +
                        ApiEndpoint.localNetworkHint(endpoint)
                )
                false
            } catch (error: RuntimeException) {
                SdkLog.e("Connecting to TwelveTesters failed", error)
                false
            }
            onResult(ok)
        }
    }

    private fun post(endpoint: URL, body: ByteArray): Boolean {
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
                return true
            } else {
                SdkLog.w("TwelveTesters rejected the connection ($code): ${errorMessage(connection)}")
                return false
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
