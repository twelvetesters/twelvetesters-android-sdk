package com.twelvetesters.sdk.internal

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.twelvetesters.sdk.ActivityEventType
import com.twelvetesters.sdk.DailyVerification
import com.twelvetesters.sdk.ReportStatus
import com.twelvetesters.sdk.TwelveTesters
import com.twelvetesters.sdk.TwelveTestersConfig
import com.twelvetesters.sdk.TwelveTestersEnvironment
import com.twelvetesters.sdk.VerificationListener
import com.twelvetesters.sdk.device.DeviceInfo
import com.twelvetesters.sdk.device.DeviceInfoCollector
import com.twelvetesters.sdk.lifecycle.AppActivityTracker
import com.twelvetesters.sdk.lifecycle.DeviceInteractivityMonitor
import com.twelvetesters.sdk.network.ApiEndpoint
import com.twelvetesters.sdk.network.ConnectionReporter
import com.twelvetesters.sdk.network.ConnectionSignal
import com.twelvetesters.sdk.network.DailyCheckInPayload
import com.twelvetesters.sdk.network.DevelopmentVerificationReporter
import com.twelvetesters.sdk.network.HttpsVerificationReporter
import com.twelvetesters.sdk.network.LinkCodeClient
import com.twelvetesters.sdk.network.LinkPollResult
import com.twelvetesters.sdk.network.VerificationReporter
import com.twelvetesters.sdk.overlay.OverlayState
import com.twelvetesters.sdk.overlay.VerificationOverlay
import com.twelvetesters.sdk.tracking.DailyVerificationTracker
import com.twelvetesters.sdk.tracking.SharedPreferencesVerificationStore
import com.twelvetesters.sdk.tracking.SystemClockSource
import java.util.concurrent.CopyOnWriteArraySet

/** Owns all SDK components. Every method runs on the main thread. */
internal class VerificationController(
    private val application: Application,
    private val config: TwelveTestersConfig,
) : AppActivityTracker.Listener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val preferences = SdkPreferences(application)
    private val listeners = CopyOnWriteArraySet<VerificationListener>()
    private val tracker = DailyVerificationTracker(
        clock = SystemClockSource,
        store = SharedPreferencesVerificationStore(application),
        requiredSeconds = config.requiredSeconds,
        onCompleted = ::submit,
    )
    private val activityTracker = AppActivityTracker(this)
    private val interactivity = DeviceInteractivityMonitor(application) { safely { refreshCounting() } }
    private val overlay = VerificationOverlay(preferences)
    private val debuggable = application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val reporter: VerificationReporter = when (val environment = config.environment) {
        TwelveTestersEnvironment.Development -> DevelopmentVerificationReporter()
        is TwelveTestersEnvironment.Production -> HttpsVerificationReporter(
            ApiEndpoint.resolve(environment.apiBaseUrl, HttpsVerificationReporter.CHECK_IN_PATH, debuggable),
            environment.appKey,
        )
    }
    private val connectionReporter: ConnectionReporter? =
        (config.environment as? TwelveTestersEnvironment.Production)?.let { environment ->
            ConnectionReporter(
                ApiEndpoint.resolve(environment.apiBaseUrl, ConnectionReporter.CONNECT_PATH, debuggable),
                environment.appKey,
            )
        }
    private val linkCodeClient: LinkCodeClient? =
        (config.environment as? TwelveTestersEnvironment.Production)?.let { environment ->
            LinkCodeClient(
                ApiEndpoint.resolve(environment.apiBaseUrl, LinkCodeClient.LINK_CODE_PATH, debuggable),
                ApiEndpoint.resolve(environment.apiBaseUrl, LinkCodeClient.LINK_STATUS_PATH, debuggable),
                environment.appKey,
            )
        }
    private var activeDeviceSecret: String? = null
    private var lastRetryElapsed = Long.MIN_VALUE

    private val pollLink = object : Runnable {
        override fun run() {
            val secret = activeDeviceSecret ?: return
            val client = linkCodeClient ?: return
            client.pollStatus(secret) { result ->
                mainHandler.post {
                    safely {
                        when (result) {
                            is LinkPollResult.Linked -> {
                                activeDeviceSecret = null
                                overlay.renderLinkCode(null)
                                SdkLog.i("App linked to TwelveTesters session.")
                                tracker.markTodayAccepted()
                                startVerification(result.assignmentToken)
                            }
                            LinkPollResult.Pending -> {
                                if (activeDeviceSecret == secret) {
                                    mainHandler.postDelayed(this, LINK_POLL_MILLIS)
                                }
                            }
                            LinkPollResult.Expired -> {
                                activeDeviceSecret = null
                                overlay.renderLinkCode(null)
                                requestLinkCodeIfNeeded()
                            }
                            LinkPollResult.Failed -> {
                                if (activeDeviceSecret == secret) {
                                    mainHandler.postDelayed(this, LINK_POLL_MILLIS * 2)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            safely {
                tracker.checkpoint()
                preferences.lastSeenAtMillis = System.currentTimeMillis()
                publish()
                if (tracker.isCounting) mainHandler.postDelayed(this, TICK_MILLIS)
            }
        }
    }

    val deviceInfo: DeviceInfo = DeviceInfoCollector.collect(application)

    @Volatile
    var latest: DailyVerification = tracker.current()
        private set

    @Volatile
    var history: List<DailyVerification> = tracker.history()
        private set

    val isVerificationActive: Boolean get() = preferences.verificationActive

    fun start() {
        warnIfDevelopmentInReleaseBuild()
        if (config.environment is TwelveTestersEnvironment.Production && preferences.assignmentToken.isNullOrBlank()) {
            preferences.verificationActive = false
        }
        if (preferences.inForeground) {
            if (preferences.verificationActive) {
                tracker.recordEvent(ActivityEventType.PROCESS_TERMINATED, preferences.lastSeenAtMillis)
            }
            preferences.inForeground = false
        }
        tracker.resetInterruptedSubmissions()
        application.registerActivityLifecycleCallbacks(activityTracker)
        interactivity.start()
        publish()
        connectionReporter?.send(connectionSignal())
        requestLinkCodeIfNeeded()
    }

    private fun requestLinkCodeIfNeeded() {
        if (config.environment !is TwelveTestersEnvironment.Production) return
        if (!preferences.assignmentToken.isNullOrBlank()) return
        if (activeDeviceSecret != null) return
        val client = linkCodeClient ?: return
        client.requestCode(application.packageName) { response ->
            if (response == null) return@requestCode
            mainHandler.post {
                safely {
                    if (!preferences.assignmentToken.isNullOrBlank()) return@safely
                    activeDeviceSecret = response.deviceSecret
                    overlay.renderLinkCode(response.code)
                    SdkLog.i("Link code ready: ${response.code}")
                    mainHandler.removeCallbacks(pollLink)
                    mainHandler.postDelayed(pollLink, LINK_POLL_MILLIS)
                }
            }
        }
    }

    private fun connectionSignal(): ConnectionSignal {
        val info = safely(null) {
            @Suppress("DEPRECATION")
            application.packageManager.getPackageInfo(application.packageName, 0)
        }
        val versionCode = info?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                it.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                it.versionCode
            }
        }
        return ConnectionSignal(
            sdkVersion = TwelveTesters.SDK_VERSION,
            packageName = application.packageName,
            appVersionName = info?.versionName.orEmpty(),
            appVersionCode = versionCode,
            debuggable = debuggable,
        )
    }

    fun startVerification(assignmentToken: String?): Boolean {
        if (config.environment is TwelveTestersEnvironment.Production && assignmentToken.isNullOrBlank()) {
            SdkLog.e("An assignment token is required to start verification in production.")
            return false
        }
        preferences.assignmentToken = assignmentToken?.takeIf { it.isNotBlank() }
        preferences.verificationActive = true
        refreshCounting()
        retryPendingSubmissions(force = true)
        return true
    }

    fun stopVerification() {
        preferences.verificationActive = false
        preferences.assignmentToken = null
        refreshCounting()
    }

    fun clearLocalData(): Boolean {
        if (config.environment !is TwelveTestersEnvironment.Development) {
            SdkLog.e("Local data can only be cleared in development mode.")
            return false
        }
        mainHandler.removeCallbacks(tick)
        tracker.reset()
        preferences.clear()
        publish(reloadHistory = true)
        return true
    }

    fun addListener(listener: VerificationListener) {
        listeners.add(listener)
        listener.onVerificationChanged(latest)
    }

    fun removeListener(listener: VerificationListener) {
        listeners.remove(listener)
    }

    override fun onAppForeground() = safely {
        preferences.inForeground = true
        preferences.lastSeenAtMillis = System.currentTimeMillis()
        recordEvent(ActivityEventType.FOREGROUND)
        retryPendingSubmissions(force = false)
    }

    override fun onAppBackground() = safely {
        recordEvent(ActivityEventType.BACKGROUND)
        refreshCounting()
        preferences.inForeground = false
    }

    override fun onActivityResumed(activity: Activity) = safely {
        if (config.showOverlay) overlay.attach(activity)
        recordEvent(ActivityEventType.RESUMED)
        refreshCounting()
    }

    override fun onActivityPaused(activity: Activity) = safely {
        recordEvent(ActivityEventType.PAUSED)
        refreshCounting()
    }

    override fun onActivityDestroyed(activity: Activity) = safely {
        overlay.detach(activity)
    }

    override fun onAppClosed() = safely {
        recordEvent(ActivityEventType.CLOSED)
    }

    private fun recordEvent(type: ActivityEventType) {
        if (!preferences.verificationActive) return
        tracker.recordEvent(type)
        publish()
    }

    private fun refreshCounting() {
        val shouldCount = preferences.verificationActive &&
            activityTracker.hasResumedActivity &&
            interactivity.isInteractive()
        if (shouldCount && !tracker.isCounting) {
            tracker.startCounting()
            mainHandler.removeCallbacks(tick)
            mainHandler.postDelayed(tick, TICK_MILLIS)
        } else if (!shouldCount && tracker.isCounting) {
            mainHandler.removeCallbacks(tick)
            tracker.stopCounting()
        }
        publish()
    }

    private fun publish(reloadHistory: Boolean = false) {
        val current = tracker.current()
        latest = current
        history = if (reloadHistory || history.firstOrNull()?.dayKey != current.dayKey) {
            tracker.history()
        } else {
            listOf(current) + history.drop(1)
        }
        overlay.render(
            OverlayState(
                visible = config.showOverlay && preferences.verificationActive,
                qualifyingMillis = tracker.liveMillis(),
                requiredSeconds = current.requiredSeconds,
                counting = tracker.isCounting,
                completed = current.isCompleted,
            ),
        )
        listeners.forEach { listener ->
            safely { listener.onVerificationChanged(current) }
        }
    }

    private fun retryPendingSubmissions(force: Boolean) {
        if (!preferences.verificationActive) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastRetryElapsed != Long.MIN_VALUE && now - lastRetryElapsed < RETRY_INTERVAL_MILLIS) {
            return
        }
        lastRetryElapsed = now
        tracker.pendingSubmissions().forEach(::submit)
    }

    private fun submit(verification: DailyVerification) {
        if (!preferences.verificationActive) return
        val dayKey = verification.dayKey
        tracker.updateReportStatus(dayKey, ReportStatus.SUBMITTING)
        val payload = DailyCheckInPayload(
            sdkVersion = TwelveTesters.SDK_VERSION,
            packageName = application.packageName,
            verification = verification,
            device = deviceInfo,
        )
        reporter.submit(payload, preferences.assignmentToken) { status ->
            mainHandler.post {
                safely {
                    tracker.updateReportStatus(dayKey, status)
                    publish(reloadHistory = true)
                }
            }
        }
    }

    private fun warnIfDevelopmentInReleaseBuild() {
        if (config.environment == TwelveTestersEnvironment.Development && !debuggable) {
            SdkLog.w("Development mode is enabled in a non-debuggable build. Check-ins will not be sent.")
        }
    }

    private companion object {
        const val TICK_MILLIS = 1_000L
        const val LINK_POLL_MILLIS = 3_000L
        const val RETRY_INTERVAL_MILLIS = 60_000L
    }
}
