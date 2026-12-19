package com.twelvetesters.sdk.lifecycle

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Derives app-level foreground, background and close transitions from Activity callbacks.
 *
 * Counting started Activities (rather than tracking one) handles apps with several Activities.
 * A stop caused by a configuration change, such as rotation, is not treated as backgrounding.
 */
internal class AppActivityTracker(
    private val listener: Listener,
) : Application.ActivityLifecycleCallbacks {

    interface Listener {
        fun onAppForeground()

        fun onAppBackground()

        fun onActivityResumed(activity: Activity)

        fun onActivityPaused(activity: Activity)

        fun onActivityDestroyed(activity: Activity)

        fun onAppClosed()
    }

    private var createdCount = 0
    private var startedCount = 0
    private var resumedCount = 0
    private var changingConfiguration = false

    val hasResumedActivity: Boolean get() = resumedCount > 0

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        createdCount++
    }

    override fun onActivityStarted(activity: Activity) {
        startedCount++
        if (startedCount == 1 && !changingConfiguration) listener.onAppForeground()
        changingConfiguration = false
    }

    override fun onActivityResumed(activity: Activity) {
        resumedCount++
        listener.onActivityResumed(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        resumedCount = (resumedCount - 1).coerceAtLeast(0)
        listener.onActivityPaused(activity)
    }

    override fun onActivityStopped(activity: Activity) {
        startedCount = (startedCount - 1).coerceAtLeast(0)
        if (startedCount == 0) {
            if (activity.isChangingConfigurations) {
                changingConfiguration = true
            } else {
                listener.onAppBackground()
            }
        }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        createdCount = (createdCount - 1).coerceAtLeast(0)
        listener.onActivityDestroyed(activity)
        if (createdCount == 0 && activity.isFinishing && !activity.isChangingConfigurations) {
            listener.onAppClosed()
        }
    }
}
