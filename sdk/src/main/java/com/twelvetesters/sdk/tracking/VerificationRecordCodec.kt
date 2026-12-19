package com.twelvetesters.sdk.tracking

import com.twelvetesters.sdk.ActivityEvent
import com.twelvetesters.sdk.ActivityEventType
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object VerificationRecordCodec {
    private const val VERSION = 1

    fun encode(record: DailyVerification): String {
        val events = JSONArray()
        record.events.forEach { event ->
            events.put(JSONObject().put("type", event.type.name).put("at", event.atMillis))
        }
        return JSONObject()
            .put("version", VERSION)
            .put("dayKey", record.dayKey)
            .put("timeZone", record.timeZoneId)
            .put("requiredSeconds", record.requiredSeconds)
            .put("qualifyingMillis", record.qualifyingMillis)
            .put("activePeriods", record.activePeriods)
            .putOpt("firstActiveAt", record.firstActiveAtMillis)
            .putOpt("lastActiveAt", record.lastActiveAtMillis)
            .putOpt("completedAt", record.completedAtMillis)
            .put("reportStatus", record.reportStatus.name)
            .put("events", events)
            .toString()
    }

    fun decode(json: String): DailyVerification? =
        try {
            val value = JSONObject(json)
            if (value.optInt("version") != VERSION) {
                null
            } else {
                DailyVerification(
                    dayKey = value.getString("dayKey"),
                    timeZoneId = value.getString("timeZone"),
                    requiredSeconds = value.getInt("requiredSeconds"),
                    qualifyingMillis = value.getLong("qualifyingMillis").coerceAtLeast(0),
                    activePeriods = value.getInt("activePeriods"),
                    firstActiveAtMillis = value.optLongOrNull("firstActiveAt"),
                    lastActiveAtMillis = value.optLongOrNull("lastActiveAt"),
                    completedAtMillis = value.optLongOrNull("completedAt"),
                    reportStatus = enumValueOrNull<ReportStatus>(value.optString("reportStatus"))
                        ?: ReportStatus.NOT_SUBMITTED,
                    events = decodeEvents(value.optJSONArray("events")),
                )
            }
        } catch (_: JSONException) {
            null
        }

    private fun decodeEvents(array: JSONArray?): List<ActivityEvent> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val type = enumValueOrNull<ActivityEventType>(item.optString("type"))
                ?: return@mapNotNull null
            ActivityEvent(type, item.optLong("at"))
        }
    }

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (has(name) && !isNull(name)) getLong(name) else null

    private inline fun <reified T : Enum<T>> enumValueOrNull(name: String): T? =
        enumValues<T>().firstOrNull { it.name == name }
}
