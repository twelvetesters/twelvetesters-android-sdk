package com.twelvetesters.sdk.sample

import android.app.Application
import com.twelvetesters.sdk.TwelveTesters
import com.twelvetesters.sdk.TwelveTestersConfig
import com.twelvetesters.sdk.TwelveTestersEnvironment

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TwelveTesters.initialize(
            this,
            TwelveTestersConfig(
                environment = TwelveTestersEnvironment.Development,
                requiredSeconds = TwelveTestersConfig.DEFAULT_REQUIRED_SECONDS,
            ),
        )
    }
}
