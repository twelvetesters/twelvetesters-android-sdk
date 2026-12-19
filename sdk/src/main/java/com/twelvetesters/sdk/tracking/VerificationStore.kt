package com.twelvetesters.sdk.tracking

import android.content.Context
import android.content.SharedPreferences
import com.twelvetesters.sdk.DailyVerification

internal interface VerificationStore {
    fun load(dayKey: String): DailyVerification?

    fun save(record: DailyVerification)

    /** Stored records, newest day first. */
    fun all(): List<DailyVerification>

    fun clear()
}

internal class SharedPreferencesVerificationStore(context: Context) : VerificationStore {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(dayKey: String): DailyVerification? =
        preferences.getString(KEY_PREFIX + dayKey, null)?.let(VerificationRecordCodec::decode)

    override fun save(record: DailyVerification) {
        val editor = preferences.edit()
        editor.putString(KEY_PREFIX + record.dayKey, VerificationRecordCodec.encode(record))
        storedDayKeys()
            .plus(record.dayKey)
            .distinct()
            .sortedDescending()
            .drop(MAX_STORED_DAYS)
            .forEach { editor.remove(KEY_PREFIX + it) }
        editor.apply()
    }

    override fun all(): List<DailyVerification> =
        storedDayKeys().sortedDescending().mapNotNull(::load)

    override fun clear() {
        preferences.edit().clear().apply()
    }

    private fun storedDayKeys(): List<String> =
        preferences.all.keys.filter { it.startsWith(KEY_PREFIX) }.map { it.removePrefix(KEY_PREFIX) }

    private companion object {
        const val PREFERENCES_NAME = "com.twelvetesters.sdk.verifications"
        const val KEY_PREFIX = "day:"
        const val MAX_STORED_DAYS = 31
    }
}
