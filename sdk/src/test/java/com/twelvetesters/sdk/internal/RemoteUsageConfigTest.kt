package com.twelvetesters.sdk.internal

import com.twelvetesters.sdk.TwelveTesters
import com.twelvetesters.sdk.TwelveTestersConfig
import com.twelvetesters.sdk.TwelveTestersEnvironment
import com.twelvetesters.sdk.network.ApiEndpoint
import com.twelvetesters.sdk.network.RemoteConfigClient
import com.twelvetesters.sdk.network.RemoteConfigFetchResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class RemoteUsageConfigTest {

    private val directExecutor = Executor { it.run() }

    @Test
    fun builtInDefaultsMatchPr227AndCheckInThresholdRemains15Seconds() {
        val defaults = RemoteUsageConfig.DEFAULT
        assertTrue(defaults.usageReportingEnabled)
        assertEquals(30L, defaults.usageReportIntervalSeconds)
        assertEquals(1L, defaults.usageReportMinDeltaSeconds)
        assertTrue(defaults.reportOnBackground)
        assertTrue(defaults.reportOnForeground)
        assertEquals(60L, defaults.usageRetryDelaySeconds)
        assertEquals(300L, defaults.refreshIntervalSeconds)

        // Daily check-in threshold is independent of remote usage-reporting settings.
        val sdkConfig = TwelveTestersConfig(TwelveTestersEnvironment.Development)
        assertEquals(15, sdkConfig.requiredSeconds)
        assertEquals("0.6.2", TwelveTesters.SDK_VERSION)
    }

    @Test
    fun parsesValidPayloadAndRoundTripsThroughLocalCacheJson() {
        val raw = """
            {
              "schemaVersion": 1,
              "configVersion": 7,
              "refreshIntervalSeconds": 600,
              "usageReporting": {
                "enabled": true,
                "intervalSeconds": 60,
                "minDeltaSeconds": 10,
                "reportOnBackground": false,
                "reportOnForeground": true,
                "retryDelaySeconds": 120
              }
            }
        """.trimIndent()

        val parsed = RemoteUsageConfig.parse(JSONObject(raw))
        assertNotNull(parsed)
        assertEquals(7, parsed!!.configVersion)
        assertEquals(600L, parsed.refreshIntervalSeconds)
        assertTrue(parsed.usageReportingEnabled)
        assertEquals(60L, parsed.usageReportIntervalSeconds)
        assertEquals(10L, parsed.usageReportMinDeltaSeconds)
        assertFalse(parsed.reportOnBackground)
        assertTrue(parsed.reportOnForeground)
        assertEquals(120L, parsed.usageRetryDelaySeconds)

        // Local SharedPreferences cache round-trip preserves exact settings.
        val restored = RemoteUsageConfig.fromCacheJson(parsed.toCacheJson())
        assertEquals(parsed, restored)
    }

    @Test
    fun rejectsInvalidOutOfRangeOrWrongTypePayloads() {
        assertNull(RemoteUsageConfig.fromCacheJson(null))
        assertNull(RemoteUsageConfig.fromCacheJson(""))
        assertNull(RemoteUsageConfig.fromCacheJson("{not-json"))

        // Out-of-range interval (<10s)
        assertNull(
            RemoteUsageConfig.parse(
                JSONObject(
                    """{"schemaVersion":1,"configVersion":2,"usageReporting":{"enabled":true,"intervalSeconds":5,"minDeltaSeconds":1,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""",
                ),
            ),
        )

        // Out-of-range minDelta (0s)
        assertNull(
            RemoteUsageConfig.parse(
                JSONObject(
                    """{"schemaVersion":1,"configVersion":2,"usageReporting":{"enabled":true,"intervalSeconds":30,"minDeltaSeconds":0,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""",
                ),
            ),
        )

        // Wrong schema version
        assertNull(
            RemoteUsageConfig.parse(
                JSONObject(
                    """{"schemaVersion":99,"configVersion":2,"usageReporting":{"enabled":true,"intervalSeconds":30,"minDeltaSeconds":1,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""",
                ),
            ),
        )

        // Wrong field types (string boolean / float interval)
        assertNull(
            RemoteUsageConfig.parse(
                JSONObject(
                    """{"schemaVersion":1,"configVersion":2,"usageReporting":{"enabled":"true","intervalSeconds":30,"minDeltaSeconds":1,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""",
                ),
            ),
        )
        assertNull(
            RemoteUsageConfig.parse(
                JSONObject(
                    """{"schemaVersion":1,"configVersion":2,"usageReporting":{"enabled":true,"intervalSeconds":30.5,"minDeltaSeconds":1,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""",
                ),
            ),
        )
    }

    @Test
    fun appliesTriggerMinDeltaRetryDelayAndRefreshRules() {
        val disabled = RemoteUsageConfig(usageReportingEnabled = false)
        assertFalse(disabled.allowsTrigger(UsageReportTrigger.PERIODIC))
        assertFalse(disabled.allowsTrigger(UsageReportTrigger.BACKGROUND))
        assertFalse(disabled.allowsTrigger(UsageReportTrigger.FOREGROUND))

        val fgOnly = RemoteUsageConfig(
            usageReportingEnabled = true,
            usageReportIntervalSeconds = 60,
            usageReportMinDeltaSeconds = 10,
            reportOnBackground = false,
            reportOnForeground = true,
            usageRetryDelaySeconds = 45,
            refreshIntervalSeconds = 300,
        )
        assertTrue(fgOnly.allowsTrigger(UsageReportTrigger.PERIODIC))
        assertFalse(fgOnly.allowsTrigger(UsageReportTrigger.BACKGROUND))
        assertTrue(fgOnly.allowsTrigger(UsageReportTrigger.FOREGROUND))

        // Minimum delta check
        assertFalse(fgOnly.shouldReportUsage(totalSeconds = 24, reportedSeconds = 15))
        assertTrue(fgOnly.shouldReportUsage(totalSeconds = 25, reportedSeconds = 15))

        // Retry delay after failed usage upload
        assertFalse(fgOnly.isRetryBlocked(nowElapsedMillis = 100_000L, lastFailureElapsedMillis = Long.MIN_VALUE))
        assertTrue(fgOnly.isRetryBlocked(nowElapsedMillis = 144_999L, lastFailureElapsedMillis = 100_000L))
        assertFalse(fgOnly.isRetryBlocked(nowElapsedMillis = 145_000L, lastFailureElapsedMillis = 100_000L))

        // Refresh interval (5 minutes = 300_000 ms)
        assertTrue(fgOnly.shouldRefresh(nowWallMillis = 1_000_000L, lastFetchedAtWallMillis = 0L))
        assertFalse(fgOnly.shouldRefresh(nowWallMillis = 1_299_999L, lastFetchedAtWallMillis = 1_000_000L))
        assertTrue(fgOnly.shouldRefresh(nowWallMillis = 1_300_000L, lastFetchedAtWallMillis = 1_000_000L))
        // Clock moved backwards should allow refresh rather than freezing cache forever
        assertTrue(fgOnly.shouldRefresh(nowWallMillis = 900_000L, lastFetchedAtWallMillis = 1_000_000L))
    }

    @Test
    fun clientHandles200Updated304NotModified403Revoked500AndMalformedJson() {
        val statusToSend = AtomicReference(200)
        val bodyToSend = AtomicReference(
            """{"schemaVersion":1,"configVersion":3,"refreshIntervalSeconds":300,"usageReporting":{"enabled":true,"intervalSeconds":60,"minDeltaSeconds":10,"reportOnBackground":true,"reportOnForeground":false,"retryDelaySeconds":90}}""",
        )
        val etagToSend = AtomicReference("\"sdk-cfg-v3\"")
        val receivedAppKey = AtomicReference<String?>(null)
        val receivedSdkVersion = AtomicReference<String?>(null)
        val receivedIfNoneMatch = AtomicReference<String?>(null)

        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: SocketException) {
                    break
                }
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    reader.readLine() // request line
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                        }
                    }
                    receivedAppKey.set(headers["x-twelvetesters-app-key"])
                    receivedSdkVersion.set(headers["x-twelvetesters-sdk-version"])
                    receivedIfNoneMatch.set(headers["if-none-match"])

                    val code = statusToSend.get()
                    val reason = when (code) {
                        200 -> "OK"
                        304 -> "Not Modified"
                        403 -> "Forbidden"
                        else -> "Error"
                    }
                    val out = s.getOutputStream()
                    val sb = StringBuilder()
                    sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
                    etagToSend.get()?.let { sb.append("ETag: ").append(it).append("\r\n") }
                    sb.append("Connection: close\r\n")
                    if (code == 304) {
                        sb.append("\r\n")
                        out.write(sb.toString().toByteArray(Charsets.UTF_8))
                    } else {
                        val bytes = bodyToSend.get().toByteArray(Charsets.UTF_8)
                        sb.append("Content-Type: application/json\r\n")
                        sb.append("Content-Length: ").append(bytes.size).append("\r\n\r\n")
                        out.write(sb.toString().toByteArray(Charsets.UTF_8))
                        out.write(bytes)
                    }
                    out.flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val endpoint = ApiEndpoint.resolve(baseUrl, RemoteConfigClient.CONFIG_PATH, debuggable = true)
            assertNotNull(endpoint)
            val client = RemoteConfigClient(endpoint, appKey = "tt_app_testkey12345678901234", executor = directExecutor)

            fun fetchSync(etag: String?): RemoteConfigFetchResult {
                val ref = AtomicReference<RemoteConfigFetchResult>()
                val latch = CountDownLatch(1)
                client.fetch(etag) {
                    ref.set(it)
                    latch.countDown()
                }
                assertTrue(latch.await(5, TimeUnit.SECONDS))
                return ref.get()
            }

            // 1. 200 OK returns Updated config + ETag and sends expected headers.
            val r1 = fetchSync(null)
            assertTrue(r1 is RemoteConfigFetchResult.Updated)
            val updated = r1 as RemoteConfigFetchResult.Updated
            assertEquals(3, updated.config.configVersion)
            assertEquals(60L, updated.config.usageReportIntervalSeconds)
            assertEquals(10L, updated.config.usageReportMinDeltaSeconds)
            assertFalse(updated.config.reportOnForeground)
            assertEquals("\"sdk-cfg-v3\"", updated.etag)
            assertEquals("tt_app_testkey12345678901234", receivedAppKey.get())
            assertEquals("0.6.2", receivedSdkVersion.get())
            assertNull(receivedIfNoneMatch.get())

            // 2. 304 Not Modified sends If-None-Match and preserves ETag.
            statusToSend.set(304)
            val r2 = fetchSync(updated.etag)
            assertEquals("\"sdk-cfg-v3\"", receivedIfNoneMatch.get())
            assertEquals(RemoteConfigFetchResult.NotModified("\"sdk-cfg-v3\""), r2)

            // 3. 403 Revoked key fails safely without throwing.
            statusToSend.set(403)
            bodyToSend.set("""{"error":"This app key has been revoked."}""")
            assertEquals(RemoteConfigFetchResult.Failed, fetchSync(updated.etag))

            // 4. 500 Server unavailable fails safely.
            statusToSend.set(500)
            bodyToSend.set("""{"error":"boom"}""")
            assertEquals(RemoteConfigFetchResult.Failed, fetchSync(updated.etag))

            // 5. 200 with invalid/out-of-range JSON fails safely so SDK keeps cached config.
            statusToSend.set(200)
            bodyToSend.set("""{"schemaVersion":1,"configVersion":4,"usageReporting":{"enabled":true,"intervalSeconds":1,"minDeltaSeconds":1,"reportOnBackground":true,"reportOnForeground":true,"retryDelaySeconds":60}}""")
            assertEquals(RemoteConfigFetchResult.Failed, fetchSync(updated.etag))

            // 6. Null endpoint (e.g., plain HTTP in release build) fails safely.
            val blocked = RemoteConfigClient(null, appKey = "tt_app_testkey12345678901234", executor = directExecutor)
            val blockedRef = AtomicReference<RemoteConfigFetchResult>()
            blocked.fetch(null) { blockedRef.set(it) }
            assertEquals(RemoteConfigFetchResult.Failed, blockedRef.get())

            // 7. Unreachable port (offline) fails safely.
            val offline = RemoteConfigClient(
                URL("http://127.0.0.1:1/api/sdk/v1/config"),
                appKey = "tt_app_testkey12345678901234",
                executor = directExecutor,
            )
            val offlineRef = AtomicReference<RemoteConfigFetchResult>()
            offline.fetch(null) { offlineRef.set(it) }
            assertEquals(RemoteConfigFetchResult.Failed, offlineRef.get())
        } finally {
            server.close()
            serverThread.join(1_000)
        }
    }
}
