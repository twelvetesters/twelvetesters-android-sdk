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
import com.twelvetesters.sdk.device.InstallEnvironment
import com.twelvetesters.sdk.lifecycle.AppActivityTracker
import com.twelvetesters.sdk.lifecycle.DeviceInteractivityMonitor
import com.twelvetesters.sdk.network.ApiEndpoint
import com.twelvetesters.sdk.network.ConnectionReporter
import com.twelvetesters.sdk.network.ReportIssue
import com.twelvetesters.sdk.overlay.DevConnection
import com.twelvetesters.sdk.overlay.DevWidgetActions
import com.twelvetesters.sdk.overlay.DevWidgetState
import com.twelvetesters.sdk.network.ConnectionSignal
import com.twelvetesters.sdk.network.DailyCheckInPayload
import com.twelvetesters.sdk.network.DevelopmentVerificationReporter
import com.twelvetesters.sdk.network.HttpsVerificationReporter
import com.twelvetesters.sdk.network.LinkCodeClient
import com.twelvetesters.sdk.network.LinkPollResult
import com.twelvetesters.sdk.network.RemoteConfigClient
import com.twelvetesters.sdk.network.RemoteConfigFetchResult
import com.twelvetesters.sdk.network.VerificationReporter
import com.twelvetesters.sdk.overlay.OverlayState
import com.twelvetesters.sdk.overlay.VerificationOverlay
import com.twelvetesters.sdk.tracking.DailyVerificationTracker
import com.twelvetesters.sdk.tracking.SharedPreferencesVerificationStore
import com.twelvetesters.sdk.tracking.SystemClockSource
import java.util.TimeZone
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
    private val debuggable = application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    /** Play rejects debuggable builds, so a debuggable Production build is the developer's own. */
    private val devMode = debuggable && config.environment is TwelveTestersEnvironment.Production
    private var devConnection = DevConnection.CONNECTING
    private var devLinkRequested = false
    private var simulationStartedAt = 0L
    private val devActions = object : DevWidgetActions {
        override fun simulateCheckIn() = safely { startSimulation() }
        override fun previewDisconnected() = safely { preview(ReportStatus.REJECTED, ReportIssue.DISCONNECTED) }
        override fun previewWrongDate() = safely { preview(ReportStatus.REJECTED, ReportIssue.WRONG_DATE) }
        override fun previewSessionEnded() = safely { preview(ReportStatus.REJECTED, ReportIssue.SESSION_ENDED) }
        override fun toggleLinkCode() = safely {
            devLinkRequested = !devLinkRequested
            if (devLinkRequested) requestLinkCodeIfNeeded() else endLinkAttempt()
            renderDev()
        }
    }
    private val overlay = VerificationOverlay(preferences, if (devMode) devActions else null)
    private val simulation = object : Runnable {
        override fun run() {
            safely {
                val elapsed = SystemClock.elapsedRealtime() - simulationStartedAt
                val required = config.requiredSeconds * 1000L
                if (elapsed >= required + PREVIEW_HOLD_MILLIS) {
                    overlay.renderPreview(null)
                    return@safely
                }
                overlay.renderPreview(
                    OverlayState(
                        visible = true,
                        qualifyingMillis = elapsed.coerceAtMost(required),
                        requiredSeconds = config.requiredSeconds,
                        counting = elapsed < required,
                        completed = elapsed >= required,
                        reportStatus = ReportStatus.ACCEPTED,
                    ),
                )
                mainHandler.postDelayed(this, SIMULATION_FRAME_MILLIS)
            }
        }
    }
    private val clearPreview = Runnable { safely { overlay.renderPreview(null) } }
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
    private val remoteConfigClient: RemoteConfigClient? =
        (config.environment as? TwelveTestersEnvironment.Production)?.let { environment ->
            RemoteConfigClient(
                ApiEndpoint.resolve(environment.apiBaseUrl, RemoteConfigClient.CONFIG_PATH, debuggable),
                environment.appKey,
            )
        }
    private var remoteConfig: RemoteUsageConfig = loadCachedRemoteConfig()
    private var configFetchInFlight = false
    private var configFetchedThisProcess = false
    private var lastConfigFailureElapsed = Long.MIN_VALUE
    private var activeLinkToken: String? = null
    /** True while checking a token saved by an earlier process, whose code is no longer on screen. */
    private var resumingLink = false
    private var linkPollDelay = LINK_POLL_MIN_MILLIS
    /** Set when a poll was skipped in the background; the next foreground resumes polling. */
    private var linkPollPaused = false
    private var lastRetryElapsed = Long.MIN_VALUE
    private var lastUsageReportElapsed = SystemClock.elapsedRealtime()
    private var lastUsageFailureElapsed = Long.MIN_VALUE
    private var usageReportInFlight = false
    private var earlierUsageSentFor: String? = null
    private var connectionSent = false
    private var connectionAttempts = 0
    private var lastConnectionAttemptElapsed = Long.MIN_VALUE

    private val pollLink = object : Runnable {
        override fun run() {
            val token = activeLinkToken ?: return
            val client = linkCodeClient ?: return
            if (!preferences.inForeground) {
                linkPollPaused = true
                return
            }
            client.pollStatus(token) { result ->
                mainHandler.post {
                    safely {
                        if (activeLinkToken != token) return@safely
                        when (result) {
                            is LinkPollResult.Linked -> {
                                val resumed = resumingLink
                                endLinkAttempt()
                                SdkLog.i("App linked to TwelveTesters session.")
                                // Older servers don't say whether the claim recorded today. A resumed
                                // link may be from an earlier day, so let today's countdown run instead.
                                if (result.todayRecorded ?: !resumed) tracker.markTodayAccepted()
                                startVerification(token)
                                devLinkRequested = false
                                renderDev()
                            }
                            LinkPollResult.Pending -> {
                                if (resumingLink) {
                                    endLinkAttempt()
                                    requestLinkCodeIfNeeded()
                                } else {
                                    scheduleLinkPoll()
                                }
                            }
                            LinkPollResult.Expired -> {
                                endLinkAttempt()
                                requestLinkCodeIfNeeded()
                            }
                            LinkPollResult.Failed -> scheduleLinkPoll()
                        }
                    }
                }
            }
        }
    }

    private fun scheduleLinkPoll() {
        mainHandler.removeCallbacks(pollLink)
        mainHandler.postDelayed(pollLink, linkPollDelay)
        linkPollDelay = nextLinkPollDelay(linkPollDelay)
    }

    private fun endLinkAttempt() {
        mainHandler.removeCallbacks(pollLink)
        activeLinkToken = null
        resumingLink = false
        linkPollPaused = false
        preferences.pendingLinkToken = null
        overlay.renderLinkCode(null)
    }

    private fun needsLinkCode(): Boolean =
        config.environment is TwelveTestersEnvironment.Production && preferences.assignmentToken.isNullOrBlank()

    private val tick = object : Runnable {
        override fun run() {
            safely {
                tracker.checkpoint()
                preferences.lastSeenAtMillis = System.currentTimeMillis()
                publish()
                val now = SystemClock.elapsedRealtime()
                if (now - lastUsageReportElapsed >= remoteConfig.usageReportIntervalMillis) {
                    lastUsageReportElapsed = now
                    reportUsageIfNeeded(UsageReportTrigger.PERIODIC)
                }
                fetchRemoteConfigIfNeeded(force = false)
                retryPendingSubmissions(force = false)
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
        sendConnectionIfNeeded(force = true)
        fetchRemoteConfigIfNeeded(force = true)
    }

    private fun sendConnectionIfNeeded(force: Boolean) {
        if (connectionSent || connectionAttempts >= MAX_CONNECTION_ATTEMPTS) return
        val reporter = connectionReporter ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastConnectionAttemptElapsed != Long.MIN_VALUE && now - lastConnectionAttemptElapsed < RETRY_INTERVAL_MILLIS) {
            return
        }
        lastConnectionAttemptElapsed = now
        connectionAttempts++
        reporter.send(connectionSignal()) { ok ->
            mainHandler.post {
                safely {
                    if (ok) {
                        connectionSent = true
                        if (!configFetchedThisProcess) fetchRemoteConfigIfNeeded(force = true)
                    }
                    devConnection = if (ok) DevConnection.CONNECTED else DevConnection.FAILED
                    renderDev()
                }
            }
        }
    }

    private fun loadCachedRemoteConfig(): RemoteUsageConfig =
        RemoteUsageConfig.fromCacheJson(preferences.cachedRemoteConfigJson) ?: RemoteUsageConfig.DEFAULT

    private fun fetchRemoteConfigIfNeeded(force: Boolean) {
        val client = remoteConfigClient ?: return
        if (configFetchInFlight) return
        val nowElapsed = SystemClock.elapsedRealtime()
        if (
            !force &&
            lastConfigFailureElapsed != Long.MIN_VALUE &&
            nowElapsed - lastConfigFailureElapsed < CONFIG_FAILURE_RETRY_MILLIS
        ) {
            return
        }
        val nowWall = System.currentTimeMillis()
        if (!force && !remoteConfig.shouldRefresh(nowWall, preferences.cachedRemoteConfigFetchedAtMillis)) {
            return
        }
        val etag = if (RemoteUsageConfig.fromCacheJson(preferences.cachedRemoteConfigJson) != null) {
            preferences.cachedRemoteConfigEtag
        } else {
            null
        }
        configFetchInFlight = true
        client.fetch(etag) { result ->
            mainHandler.post {
                safely {
                    configFetchInFlight = false
                    applyRemoteConfigResult(result)
                }
            }
        }
    }

    private fun applyRemoteConfigResult(result: RemoteConfigFetchResult) {
        when (result) {
            is RemoteConfigFetchResult.Updated -> {
                remoteConfig = result.config
                preferences.cachedRemoteConfigJson = result.config.toCacheJson()
                preferences.cachedRemoteConfigEtag = result.etag
                preferences.cachedRemoteConfigFetchedAtMillis = System.currentTimeMillis()
                configFetchedThisProcess = true
                lastConfigFailureElapsed = Long.MIN_VALUE
            }
            is RemoteConfigFetchResult.NotModified -> {
                preferences.cachedRemoteConfigFetchedAtMillis = System.currentTimeMillis()
                if (result.etag != null) preferences.cachedRemoteConfigEtag = result.etag
                configFetchedThisProcess = true
                lastConfigFailureElapsed = Long.MIN_VALUE
            }
            RemoteConfigFetchResult.Failed -> {
                lastConfigFailureElapsed = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun renderDev() {
        if (!devMode) return
        overlay.renderDev(
            DevWidgetState(
                connection = devConnection,
                deviceName = deviceLabel(deviceInfo.manufacturer, deviceInfo.model),
                androidVersion = deviceInfo.androidVersion,
                sdkVersion = TwelveTesters.SDK_VERSION,
                linked = !preferences.assignmentToken.isNullOrBlank(),
                showingLinkCode = devLinkRequested,
            ),
        )
    }

    private fun startSimulation() {
        mainHandler.removeCallbacks(clearPreview)
        mainHandler.removeCallbacks(simulation)
        simulationStartedAt = SystemClock.elapsedRealtime()
        mainHandler.post(simulation)
    }

    private fun preview(status: ReportStatus, issue: ReportIssue) {
        mainHandler.removeCallbacks(simulation)
        mainHandler.removeCallbacks(clearPreview)
        overlay.renderPreview(
            OverlayState(
                visible = true,
                qualifyingMillis = config.requiredSeconds * 1000L,
                requiredSeconds = config.requiredSeconds,
                counting = false,
                completed = true,
                reportStatus = status,
                issue = issue,
            ),
        )
        mainHandler.postDelayed(clearPreview, PREVIEW_HOLD_MILLIS)
    }

    /** Only runs in the foreground, so background process starts never mint codes nobody sees. */
    private fun requestLinkCodeIfNeeded() {
        if (!needsLinkCode() || !preferences.inForeground) return
        // Debug builds link only when the developer asks, from the widget.
        if (devMode && !devLinkRequested) return
        val client = linkCodeClient ?: return
        if (activeLinkToken != null) {
            if (linkPollPaused) {
                linkPollPaused = false
                linkPollDelay = LINK_POLL_MIN_MILLIS
                mainHandler.removeCallbacks(pollLink)
                mainHandler.post(pollLink)
            }
            return
        }

        linkPollPaused = false
        linkPollDelay = LINK_POLL_MIN_MILLIS
        val saved = preferences.pendingLinkToken
        if (!saved.isNullOrBlank()) {
            activeLinkToken = saved
            resumingLink = true
            mainHandler.removeCallbacks(pollLink)
            mainHandler.post(pollLink)
            return
        }

        val token = DeviceToken.generate()
        preferences.pendingLinkToken = token
        activeLinkToken = token
        client.requestCode(application.packageName, token, TimeZone.getDefault().id) { code ->
            mainHandler.post {
                safely {
                    if (activeLinkToken != token) return@safely
                    if (code == null) {
                        activeLinkToken = null
                        return@safely
                    }
                    overlay.renderLinkCode(code)
                    SdkLog.i(if (debuggable) "Link code ready: $code" else "Link code ready.")
                    scheduleLinkPoll()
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
            device = deviceInfo,
            installer = InstallEnvironment.installerOf(application),
            emulator = InstallEnvironment.isEmulator(),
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
        remoteConfig = RemoteUsageConfig.DEFAULT
        lastUsageFailureElapsed = Long.MIN_VALUE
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
        sendConnectionIfNeeded(force = false)
        fetchRemoteConfigIfNeeded(force = false)
        retryPendingSubmissions(force = false)
        reportUsageIfNeeded(UsageReportTrigger.FOREGROUND)
        requestLinkCodeIfNeeded()
    }

    override fun onAppBackground() = safely {
        recordEvent(ActivityEventType.BACKGROUND)
        refreshCounting()
        preferences.inForeground = false
        reportUsageIfNeeded(UsageReportTrigger.BACKGROUND)
    }

    override fun onActivityResumed(activity: Activity) = safely {
        // The link code pill shows even with showOverlay off; it is the only way to link.
        if (config.showOverlay || needsLinkCode() || devMode) overlay.attach(activity)
        renderDev()
        recordEvent(ActivityEventType.RESUMED)
        refreshCounting()
        // Covers start() being called after the first activity had already started.
        preferences.inForeground = true
        requestLinkCodeIfNeeded()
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
                reportStatus = current.reportStatus,
                issue = issueFor(current.dayKey),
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
        reporter.submit(payloadFor(verification), preferences.assignmentToken) { outcome ->
            mainHandler.post {
                safely {
                    tracker.updateReportStatus(dayKey, outcome.status)
                    rememberIssue(dayKey, outcome.issue)
                    if (outcome.status == ReportStatus.ACCEPTED) rememberReportedUsage(verification)
                    publish(reloadHistory = true)
                }
            }
        }
    }

    private fun rememberIssue(dayKey: String, issue: ReportIssue) {
        preferences.reportIssueDayKey = dayKey
        preferences.reportIssue = issue.name
    }

    /** A failure recorded before an upgrade or without a reason is treated as temporary. */
    private fun issueFor(dayKey: String): ReportIssue {
        if (preferences.reportIssueDayKey != dayKey) return ReportIssue.RETRYING
        return ReportIssue.entries.firstOrNull { it.name == preferences.reportIssue } ?: ReportIssue.RETRYING
    }

    /**
     * Sends today's growing foreground total after the check-in was accepted, so developers see
     * how long each tester used the app. It never changes the day's report status.
     */
    private fun reportUsageIfNeeded(trigger: UsageReportTrigger) {
        if (!preferences.verificationActive || usageReportInFlight) return
        if (config.environment !is TwelveTestersEnvironment.Production) return
        val cfg = remoteConfig
        if (!cfg.allowsTrigger(trigger)) return
        if (cfg.isRetryBlocked(SystemClock.elapsedRealtime(), lastUsageFailureElapsed)) return

        val today = tracker.current()
        // The last minutes of an earlier day (midnight in use, or the process was killed) are
        // sent once; the server keeps the larger total and rejects days past its grace window.
        val earlier = history.firstOrNull {
            it.dayKey != today.dayKey && it.isCompleted && it.reportStatus == ReportStatus.ACCEPTED
        }
        if (earlier != null && earlierUsageSentFor != earlier.dayKey) {
            val reportedEarlier = if (preferences.reportedUsageDayKey == earlier.dayKey) preferences.reportedUsageSeconds else 0L
            if (cfg.shouldReportUsage(earlier.qualifyingSeconds, reportedEarlier)) {
                sendUsage(earlier, remember = false, earlierDayKey = earlier.dayKey)
                return
            }
            earlierUsageSentFor = earlier.dayKey
        }
        if (!today.isCompleted || today.reportStatus != ReportStatus.ACCEPTED) return
        val reported = if (preferences.reportedUsageDayKey == today.dayKey) preferences.reportedUsageSeconds else 0L
        if (!cfg.shouldReportUsage(today.qualifyingSeconds, reported)) return
        sendUsage(today, remember = true)
    }

    private fun sendUsage(
        verification: DailyVerification,
        remember: Boolean,
        earlierDayKey: String? = null,
    ) {
        usageReportInFlight = true
        reporter.submit(payloadFor(verification), preferences.assignmentToken) { outcome ->
            mainHandler.post {
                safely {
                    usageReportInFlight = false
                    if (outcome.status == ReportStatus.ACCEPTED) {
                        lastUsageFailureElapsed = Long.MIN_VALUE
                        if (earlierDayKey != null) earlierUsageSentFor = earlierDayKey
                        if (remember) rememberReportedUsage(verification)
                    } else {
                        lastUsageFailureElapsed = SystemClock.elapsedRealtime()
                        if (outcome.status == ReportStatus.REJECTED && earlierDayKey != null) {
                            earlierUsageSentFor = earlierDayKey
                        }
                    }
                }
            }
        }
    }

    private fun rememberReportedUsage(verification: DailyVerification) {
        val reported = if (preferences.reportedUsageDayKey == verification.dayKey) preferences.reportedUsageSeconds else 0L
        preferences.reportedUsageDayKey = verification.dayKey
        preferences.reportedUsageSeconds = maxOf(reported, verification.qualifyingSeconds)
    }

    private fun payloadFor(verification: DailyVerification) = DailyCheckInPayload(
        sdkVersion = TwelveTesters.SDK_VERSION,
        packageName = application.packageName,
        verification = verification,
        device = deviceInfo,
    )

    private fun warnIfDevelopmentInReleaseBuild() {
        if (config.environment == TwelveTestersEnvironment.Development && !debuggable) {
            SdkLog.w("Development mode is enabled in a non-debuggable build. Check-ins will not be sent.")
        }
    }

    internal companion object {
        private const val TICK_MILLIS = 1_000L
        const val LINK_POLL_MIN_MILLIS = 5_000L
        const val LINK_POLL_MAX_MILLIS = 30_000L
        private const val RETRY_INTERVAL_MILLIS = 60_000L
        private const val MAX_CONNECTION_ATTEMPTS = 5
        private const val PREVIEW_HOLD_MILLIS = 5_000L
        private const val SIMULATION_FRAME_MILLIS = 200L

        /** "Google" + "Pixel 8" reads as "Google Pixel 8"; "samsung" + "samsung SM-S921B" isn't doubled. */
        fun deviceLabel(manufacturer: String, model: String): String {
            val make = manufacturer.trim().replaceFirstChar { it.uppercase() }
            val name = model.trim()
            return when {
                name.isEmpty() -> make.ifEmpty { "Unknown device" }
                make.isEmpty() || name.startsWith(make, ignoreCase = true) -> name
                else -> "$make $name"
            }
        }
        private const val CONFIG_FAILURE_RETRY_MILLIS = 60_000L
        const val USAGE_REPORT_MIN_DELTA_SECONDS = RemoteUsageConfig.DEFAULT_USAGE_REPORT_MIN_DELTA_SECONDS

        fun nextLinkPollDelay(current: Long): Long =
            (current * 3 / 2).coerceAtMost(LINK_POLL_MAX_MILLIS)

        fun shouldReportUsage(
            totalSeconds: Long,
            reportedSeconds: Long,
            config: RemoteUsageConfig = RemoteUsageConfig.DEFAULT,
        ): Boolean = config.shouldReportUsage(totalSeconds, reportedSeconds)
    }
}
