package com.twelvetesters.sdk.network

import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.device.DeviceInfo
import org.json.JSONObject

/** Everything sent for one completed day. The assignment token travels in a header, not here. */
internal data class DailyCheckInPayload(
    val sdkVersion: String,
    val packageName: String,
    val verification: DailyVerification,
    val device: DeviceInfo,
) {
    fun toJson(): String = JSONObject()
        .put("schemaVersion", SCHEMA_VERSION)
        .put("sdkVersion", sdkVersion)
        .put("packageName", packageName)
        .put("dayKey", verification.dayKey)
        .put("timeZone", verification.timeZoneId)
        .put("requiredSeconds", verification.requiredSeconds)
        .put("qualifyingSeconds", verification.qualifyingSeconds)
        .put("completed", verification.isCompleted)
        .putOpt("firstActiveAt", verification.firstActiveAtMillis)
        .putOpt("completedAt", verification.completedAtMillis)
        .put(
            "device",
            JSONObject()
                .put("manufacturer", device.manufacturer)
                .put("model", device.model)
                .put("androidVersion", device.androidVersion)
                .put("apiLevel", device.apiLevel)
                .put("deviceType", device.deviceType.name),
        )
        .toString()

    private companion object {
        const val SCHEMA_VERSION = 1
    }
}
