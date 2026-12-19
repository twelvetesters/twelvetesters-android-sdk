package com.twelvetesters.sdk

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.twelvetesters.sdk.device.DeviceInfo
import com.twelvetesters.sdk.internal.SdkLog
import com.twelvetesters.sdk.internal.VerificationController
import com.twelvetesters.sdk.internal.safely

/**
 * Entry point of the TwelveTesters SDK.
 *
 * Call [initialize] once from `Application.onCreate()`, then [startVerification] when the
 * tester's assignment is known. Methods that change state must be called on the main thread;
 * read-only methods are safe from any thread. No method throws because of an SDK fault.
 */
public object TwelveTesters {

    public const val SDK_VERSION: String = "0.5.0"

    @Volatile
    private var controller: VerificationController? = null

    @JvmStatic
    public val isInitialized: Boolean get() = controller != null

    @JvmStatic
    public fun initialize(application: Application, config: TwelveTestersConfig) {
        if (!onMainThread("initialize")) return
        if (controller != null) {
            SdkLog.w("TwelveTesters is already initialized.")
            return
        }
        safely {
            controller = VerificationController(application, config).also { it.start() }
        }
    }

    /**
     * Starts counting qualifying usage. Survives process restarts until [stopVerification].
     *
     * @param assignmentToken Credential issued by TwelveTesters for this tester's assignment.
     *   Required in production; ignored in development.
     * @return `false` if the SDK is not initialized or the token is missing in production.
     */
    @JvmStatic
    @JvmOverloads
    public fun startVerification(assignmentToken: String? = null): Boolean {
        if (!onMainThread("startVerification")) return false
        val current = controller ?: return notInitialized(false)
        return safely(false) { current.startVerification(assignmentToken) }
    }

    @JvmStatic
    public fun stopVerification() {
        if (!onMainThread("stopVerification")) return
        val current = controller ?: return notInitialized(Unit)
        safely { current.stopVerification() }
    }

    @JvmStatic
    public fun isVerificationActive(): Boolean =
        safely(false) { controller?.isVerificationActive ?: false }

    @JvmStatic
    public fun deviceInfo(): DeviceInfo? = controller?.deviceInfo

    /** Today's record, or `null` before [initialize]. */
    @JvmStatic
    public fun todayVerification(): DailyVerification? = controller?.latest

    /** Stored records, newest day first. */
    @JvmStatic
    public fun verificationHistory(): List<DailyVerification> = controller?.history.orEmpty()

    /** Registers [listener] and immediately delivers the current record. */
    @JvmStatic
    public fun addListener(listener: VerificationListener) {
        runOnMain { controller?.addListener(listener) }
    }

    @JvmStatic
    public fun removeListener(listener: VerificationListener) {
        runOnMain { controller?.removeListener(listener) }
    }

    /** Deletes all locally stored SDK data. Only allowed in development mode. */
    @JvmStatic
    public fun clearLocalData(): Boolean {
        if (!onMainThread("clearLocalData")) return false
        val current = controller ?: return notInitialized(false)
        return safely(false) { current.clearLocalData() }
    }

    private fun onMainThread(method: String): Boolean {
        val isMain = Looper.myLooper() == Looper.getMainLooper()
        if (!isMain) SdkLog.e("TwelveTesters.$method must be called on the main thread.")
        return isMain
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            safely(block)
        } else {
            Handler(Looper.getMainLooper()).post { safely(block) }
        }
    }

    private fun <T> notInitialized(result: T): T {
        SdkLog.e("TwelveTesters.initialize must be called first.")
        return result
    }
}
