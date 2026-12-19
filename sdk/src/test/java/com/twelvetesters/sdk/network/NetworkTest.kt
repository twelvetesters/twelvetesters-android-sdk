package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus
import com.twelvetesters.sdk.device.DeviceInfo
import com.twelvetesters.sdk.device.DeviceType
import com.twelvetesters.sdk.internal.VerificationController
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkTest {

    @Test
    fun payloadContainsOnlyCheckInAndAllowedDeviceFields() {
        val payload = DailyCheckInPayload(
            sdkVersion = "0.1.0",
            packageName = "com.example.app",
            verification = DailyVerification(
                dayKey = "2026-06-09",
                timeZoneId = "UTC",
                requiredSeconds = 30,
                qualifyingMillis = 30_400,
                activePeriods = 1,
                firstActiveAtMillis = 1L,
                lastActiveAtMillis = 2L,
                completedAtMillis = 3L,
                reportStatus = ReportStatus.SUBMITTING,
                events = emptyList(),
            ),
            device = DeviceInfo("Google", "Pixel 8", "15", 35, DeviceType.PHONE),
        )

        val json = JSONObject(payload.toJson())
        assertEquals("2026-06-09", json.getString("dayKey"))
        assertEquals(30, json.getInt("qualifyingSeconds"))
        assertEquals(true, json.getBoolean("completed"))
        assertFalse(json.has("events"))
        val device = json.getJSONObject("device")
        assertEquals(
            setOf("manufacturer", "model", "androidVersion", "apiLevel", "deviceType"),
            device.keys().asSequence().toSet(),
        )
        assertEquals("PHONE", device.getString("deviceType"))
    }

    @Test
    fun connectionSignalContainsOnlyAppAndSdkFields() {
        val json = JSONObject(
            ConnectionSignal(
                sdkVersion = "0.2.0",
                packageName = "com.example.app",
                appVersionName = "1.4",
                appVersionCode = 14,
                debuggable = false,
            ).toJson(),
        )
        assertEquals(
            setOf("schemaVersion", "sdkVersion", "packageName", "appVersionName", "appVersionCode", "buildType"),
            json.keys().asSequence().toSet(),
        )
        assertEquals("release", json.getString("buildType"))
        assertEquals(14, json.getInt("appVersionCode"))
    }

    @Test
    fun endpointRequiresHttpsExceptLocalHttpInDebugBuilds() {
        val path = ConnectionReporter.CONNECT_PATH
        assertEquals(
            "https://twelvetesters.com/api/sdk/v1/connect",
            ApiEndpoint.resolve("https://twelvetesters.com/", path, debuggable = false).toString(),
        )
        assertEquals(
            "http://10.0.2.2:3010/api/sdk/v1/connect",
            ApiEndpoint.resolve("http://10.0.2.2:3010", path, debuggable = true).toString(),
        )
        assertNull(ApiEndpoint.resolve("http://10.0.2.2:3010", path, debuggable = false))
        assertNull(ApiEndpoint.resolve("http://twelvetesters.com", path, debuggable = true))
        assertTrue(ApiEndpoint.isLocalHttp("http://localhost:3010"))
        assertFalse(ApiEndpoint.isLocalHttp("http://example.com"))
    }

    @Test
    fun mapsResponseCodes() {
        assertEquals(ReportStatus.ACCEPTED, HttpsVerificationReporter.statusForResponse(201))
        assertEquals(ReportStatus.ACCEPTED, HttpsVerificationReporter.statusForResponse(409))
        assertEquals(ReportStatus.REJECTED, HttpsVerificationReporter.statusForResponse(401))
        assertEquals(ReportStatus.REJECTED, HttpsVerificationReporter.statusForResponse(422))
        assertEquals(ReportStatus.FAILED, HttpsVerificationReporter.statusForResponse(403))
        assertEquals(ReportStatus.FAILED, HttpsVerificationReporter.statusForResponse(429))
        assertEquals(ReportStatus.FAILED, HttpsVerificationReporter.statusForResponse(503))
    }

    @Test
    fun parsesLinkStatus() {
        fun parse(json: String) = LinkCodeClient.parsePollResponse(JSONObject(json))
        assertEquals(LinkPollResult.Linked(true), parse("""{"status":"linked","todayRecorded":true}"""))
        assertEquals(LinkPollResult.Linked(false), parse("""{"status":"linked","todayRecorded":false}"""))
        assertEquals(LinkPollResult.Linked(null), parse("""{"status":"linked"}"""))
        assertEquals(LinkPollResult.Pending, parse("""{"status":"pending"}"""))
        assertEquals(LinkPollResult.Expired, parse("""{"status":"revoked"}"""))
        assertEquals(LinkPollResult.Failed, parse("""{}"""))
    }

    @Test
    fun linkPollingBacksOffToThirtySeconds() {
        var delay = VerificationController.LINK_POLL_MIN_MILLIS
        val delays = mutableListOf(delay)
        repeat(8) {
            delay = VerificationController.nextLinkPollDelay(delay)
            delays += delay
        }
        assertEquals(listOf(5_000L, 7_500L, 11_250L, 16_875L, 25_312L, 30_000L), delays.take(6))
        assertEquals(30_000L, delays.last())
    }
}
