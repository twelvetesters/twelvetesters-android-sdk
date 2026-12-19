package com.twelvetesters.sdk.network

import java.net.MalformedURLException
import java.net.URL

internal object ApiEndpoint {
    /** Host machine as seen from a phone over adb reverse, the Android emulator and Genymotion. */
    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2", "10.0.3.2")

    fun isLocalHttp(apiBaseUrl: String): Boolean {
        val url = try {
            URL(apiBaseUrl)
        } catch (error: MalformedURLException) {
            return false
        }
        return url.protocol == "http" && url.host in LOCAL_HOSTS
    }

    /**
     * Extra advice for a failed request to an emulator host address. Android 17 blocks private
     * network addresses for apps targeting SDK 37+ unless they hold ACCESS_LOCAL_NETWORK.
     */
    fun localNetworkHint(url: URL): String =
        if (url.protocol == "http" && url.host.startsWith("10.")) {
            " If your app targets SDK 37 or higher, declare and grant " +
                "android.permission.ACCESS_LOCAL_NETWORK in your debug build to reach a local server."
        } else {
            ""
        }

    /**
     * Builds the URL for [path], or returns null when it may not be used: anything other than
     * HTTPS is refused, except plain http to a local development server from a debuggable build.
     */
    fun resolve(apiBaseUrl: String, path: String, debuggable: Boolean): URL? {
        val url = URL(apiBaseUrl.trimEnd('/') + path)
        return when {
            url.protocol == "https" -> url
            debuggable && isLocalHttp(apiBaseUrl) -> url
            else -> null
        }
    }
}
