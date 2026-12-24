package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.TwelveTesters
import com.twelvetesters.sdk.internal.RemoteUsageConfig
import com.twelvetesters.sdk.internal.SdkLog
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor

internal sealed class RemoteConfigFetchResult {
    data class Updated(val config: RemoteUsageConfig, val etag: String?) : RemoteConfigFetchResult()
    data class NotModified(val etag: String?) : RemoteConfigFetchResult()
    data object Failed : RemoteConfigFetchResult()
}

/**
 * Fetches remotely configurable usage-synchronisation settings from TwelveTesters.
 * Never throws; callers keep using cached or built-in defaults on [RemoteConfigFetchResult.Failed].
 */
internal class RemoteConfigClient(
    private val endpoint: URL?,
    private val appKey: String,
    private val sdkVersion: String = TwelveTesters.SDK_VERSION,
    private val executor: Executor = networkExecutor(),
) {
    fun fetch(cachedEtag: String?, callback: (RemoteConfigFetchResult) -> Unit) {
        if (endpoint == null) {
            callback(RemoteConfigFetchResult.Failed)
            return
        }
        executor.execute {
            val result = try {
                get(endpoint, cachedEtag)
            } catch (error: IOException) {
                SdkLog.w(
                    "Couldn't fetch TwelveTesters remote config: ${error.message}." +
                        ApiEndpoint.localNetworkHint(endpoint),
                )
                RemoteConfigFetchResult.Failed
            } catch (error: RuntimeException) {
                SdkLog.e("Fetching TwelveTesters remote config failed", error)
                RemoteConfigFetchResult.Failed
            }
            callback(result)
        }
    }

    private fun get(endpoint: URL, cachedEtag: String?): RemoteConfigFetchResult {
        val connection = endpoint.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-TwelveTesters-App-Key", appKey)
            connection.setRequestProperty("X-TwelveTesters-Sdk-Version", sdkVersion)
            if (!cachedEtag.isNullOrBlank()) {
                connection.setRequestProperty("If-None-Match", cachedEtag)
            }

            val code = connection.responseCode
            val responseEtag = connection.getHeaderField("ETag")?.trim()?.ifBlank { null }
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return RemoteConfigFetchResult.NotModified(responseEtag ?: cachedEtag)
            }
            if (code !in 200..299) {
                SdkLog.w("TwelveTesters remote config unavailable ($code).")
                return RemoteConfigFetchResult.Failed
            }

            val body = connection.inputStream?.use { stream ->
                stream.readBytes().take(MAX_BODY_BYTES).toByteArray().toString(Charsets.UTF_8)
            } ?: return RemoteConfigFetchResult.Failed

            val parsed = parseResponse(body)
            if (parsed == null) {
                SdkLog.w("TwelveTesters remote config response was invalid; keeping existing settings.")
                return RemoteConfigFetchResult.Failed
            }
            return RemoteConfigFetchResult.Updated(parsed, responseEtag)
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        const val CONFIG_PATH = "/api/sdk/v1/config"
        private const val TIMEOUT_MILLIS = 15_000
        private const val MAX_BODY_BYTES = 16_384

        fun parseResponse(body: String): RemoteUsageConfig? = try {
            RemoteUsageConfig.parse(JSONObject(body))
        } catch (error: JSONException) {
            null
        }
    }
}
