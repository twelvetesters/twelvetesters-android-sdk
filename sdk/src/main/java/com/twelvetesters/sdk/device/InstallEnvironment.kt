package com.twelvetesters.sdk.device

import android.content.Context
import android.os.Build

/**
 * Where this copy of the host app came from. Lets TwelveTesters tell a build installed from
 * Google Play apart from one the developer built and installed themselves.
 */
internal object InstallEnvironment {
    const val GOOGLE_PLAY_INSTALLER = "com.android.vending"

    /** Package name of the app that installed the host app, or null when Android doesn't say (adb, Android Studio). */
    fun installerOf(context: Context): String? = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(context.packageName)
        }
    } catch (error: Exception) {
        null
    }

    fun isEmulator(): Boolean = looksLikeEmulator(
        fingerprint = Build.FINGERPRINT.orEmpty(),
        hardware = Build.HARDWARE.orEmpty(),
        model = Build.MODEL.orEmpty(),
        product = Build.PRODUCT.orEmpty(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
    )

    internal fun looksLikeEmulator(
        fingerprint: String,
        hardware: String,
        model: String,
        product: String,
        manufacturer: String,
    ): Boolean =
        fingerprint.startsWith("generic") ||
            fingerprint.contains("emulator") ||
            hardware == "goldfish" ||
            hardware == "ranchu" ||
            model.contains("Emulator") ||
            model.contains("Android SDK built for") ||
            model.startsWith("sdk_gphone") ||
            product.startsWith("sdk") ||
            product.contains("emulator") ||
            product.contains("simulator") ||
            manufacturer.contains("Genymotion")
}
