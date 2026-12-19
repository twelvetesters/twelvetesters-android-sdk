package com.twelvetesters.sdk.internal

import android.util.Log

internal object SdkLog {
    private const val TAG = "TwelveTesters"

    fun d(message: String) {
        Log.d(TAG, message)
    }

    fun i(message: String) {
        Log.i(TAG, message)
    }

    fun w(message: String) {
        Log.w(TAG, message)
    }

    fun e(message: String, error: Throwable? = null) {
        Log.e(TAG, message, error)
    }
}

/** Runs [block], logging and swallowing any exception so SDK faults never reach the host app. */
internal inline fun <T> safely(fallback: T, block: () -> T): T =
    try {
        block()
    } catch (error: Exception) {
        SdkLog.e("Unexpected SDK error", error)
        fallback
    }

internal inline fun safely(block: () -> Unit) {
    safely(Unit, block)
}
