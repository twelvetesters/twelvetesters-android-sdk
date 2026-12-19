package com.twelvetesters.sdk

import com.twelvetesters.sdk.internal.SdkLog
import com.twelvetesters.sdk.network.ApiEndpoint

/**
 * Configuration passed to [TwelveTesters.initialize].
 *
 * @property environment Where daily check-ins are sent. Use [TwelveTestersEnvironment.Development]
 *   for local testing; it never contacts a server.
 * @property requiredSeconds Qualifying foreground seconds needed to complete a day. In
 *   [TwelveTestersEnvironment.Production] values below [MIN_PRODUCTION_REQUIRED_SECONDS] are
 *   raised to it, because the server rejects shorter check-ins.
 * @property showOverlay Whether the circular timer is drawn inside the host app's windows. The
 *   link code pill is still shown until the tester links, since it is the only way to link.
 */
public class TwelveTestersConfig @JvmOverloads constructor(
    public val environment: TwelveTestersEnvironment,
    requiredSeconds: Int = DEFAULT_REQUIRED_SECONDS,
    public val showOverlay: Boolean = true,
) {
    public val requiredSeconds: Int

    init {
        require(requiredSeconds in 1..MAX_REQUIRED_SECONDS) {
            "requiredSeconds must be between 1 and $MAX_REQUIRED_SECONDS."
        }
        val minimum = if (environment is TwelveTestersEnvironment.Production) MIN_PRODUCTION_REQUIRED_SECONDS else 1
        if (requiredSeconds < minimum) {
            SdkLog.w("requiredSeconds $requiredSeconds is below the production minimum; using $minimum.")
        }
        this.requiredSeconds = requiredSeconds.coerceAtLeast(minimum)
    }

    public companion object {
        public const val DEFAULT_REQUIRED_SECONDS: Int = 15
        public const val MIN_PRODUCTION_REQUIRED_SECONDS: Int = 15
        public const val MAX_REQUIRED_SECONDS: Int = 3600
    }
}

public sealed class TwelveTestersEnvironment {

    /** Local-only mode. Check-ins are kept on the device and logged; nothing is sent. */
    public data object Development : TwelveTestersEnvironment()

    /**
     * Connects the host app to its TwelveTesters listing and sends completed daily check-ins
     * to the TwelveTesters backend over HTTPS.
     *
     * @property apiBaseUrl Backend origin, for example `https://twelvetesters.com`. Must use HTTPS,
     *   except plain http to a local development server (localhost, 127.0.0.1, 10.0.2.2,
     *   10.0.3.2), which is used only in debuggable builds.
     * @property appKey The listing's app key from the TwelveTesters dashboard. It is a public
     *   identifier, not a secret.
     */
    public class Production(
        public val apiBaseUrl: String,
        public val appKey: String,
    ) : TwelveTestersEnvironment() {
        init {
            require(apiBaseUrl.startsWith("https://") || ApiEndpoint.isLocalHttp(apiBaseUrl)) {
                "apiBaseUrl must use HTTPS."
            }
            require(appKey.isNotBlank()) { "appKey must not be blank." }
        }
    }
}
