package com.twelvetesters.sdk

import com.twelvetesters.sdk.device.DeviceType
import org.junit.Assert.assertEquals
import org.junit.Test

class TwelveTestersConfigTest {

    @Test
    fun defaultsToThirtySeconds() {
        val config = TwelveTestersConfig(TwelveTestersEnvironment.Development)
        assertEquals(15, config.requiredSeconds)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroSeconds() {
        TwelveTestersConfig(TwelveTestersEnvironment.Development, requiredSeconds = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun productionRejectsPlainHttp() {
        TwelveTestersEnvironment.Production(apiBaseUrl = "http://twelvetesters.com", appKey = "app")
    }

    @Test(expected = IllegalArgumentException::class)
    fun productionRejectsBlankAppKey() {
        TwelveTestersEnvironment.Production(apiBaseUrl = "https://twelvetesters.com", appKey = " ")
    }

    @Test
    fun classifiesTabletsBySmallestWidth() {
        assertEquals(DeviceType.PHONE, DeviceType.fromSmallestWidthDp(411))
        assertEquals(DeviceType.TABLET, DeviceType.fromSmallestWidthDp(600))
    }
}
