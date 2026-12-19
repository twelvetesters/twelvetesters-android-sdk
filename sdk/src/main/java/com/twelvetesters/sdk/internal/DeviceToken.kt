package com.twelvetesters.sdk.internal

import android.util.Base64
import java.security.SecureRandom

/** Tester token created on the device. The server only stores its SHA-256 hash. */
internal object DeviceToken {
    private const val PREFIX = "tt_tst_"
    private const val BYTES = 32
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(BYTES).also(random::nextBytes)
        val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        return PREFIX + Base64.encodeToString(bytes, flags)
    }
}
