package com.twelvetesters.sdk.device

import android.content.Context
import android.os.Build

/** The only device details the SDK collects. */
public data class DeviceInfo(
    public val manufacturer: String,
    public val model: String,
    public val androidVersion: String,
    public val apiLevel: Int,
    public val deviceType: DeviceType,
)

public enum class DeviceType {
    PHONE,
    TABLET;

    internal companion object {
        private const val TABLET_SMALLEST_WIDTH_DP = 600

        fun fromSmallestWidthDp(smallestWidthDp: Int): DeviceType =
            if (smallestWidthDp >= TABLET_SMALLEST_WIDTH_DP) TABLET else PHONE
    }
}

internal object DeviceInfoCollector {
    fun collect(context: Context): DeviceInfo = DeviceInfo(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        androidVersion = Build.VERSION.RELEASE.orEmpty(),
        apiLevel = Build.VERSION.SDK_INT,
        deviceType = DeviceType.fromSmallestWidthDp(
            context.resources.configuration.smallestScreenWidthDp,
        ),
    )
}
