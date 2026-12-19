# TwelveTesters Android SDK

A small Android library that verifies a tester actively used your app on a given day, for
TwelveTesters testing assignments.

While a verification is running, the SDK counts the time your app is in the foreground with the
screen on and unlocked. It shows a small circular timer inside your app's own window, and shows a
tick once the daily requirement (15 seconds by default) is met. The completed day is then
submitted to TwelveTesters, which decides whether the check-in is accepted.

The SDK does nothing else: no analytics, crash reporting, screenshots or touch tracking.

## Requirements

- Android 6.0 (API 23) or later
- Kotlin or Java host app
- No runtime permissions. The only manifest permission is `INTERNET`, used to submit check-ins.

## Project layout

```
android-sdk/
├── sdk/          The library (JitPack artifact `com.github.twelvetesters:twelvetesters-android-sdk`)
├── sample/       A small app for trying the SDK locally
└── expo-plugin/  Expo config plugin (`@twelvetesters/expo-plugin`)
```

## Setup

The SDK is published on [JitPack](https://jitpack.io). Add the repository to your dependency
resolution (`settings.gradle.kts`, or the project-level `build.gradle` if you do not use
`dependencyResolutionManagement`):

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

Then add the dependency to the app module:

```kotlin
dependencies {
    implementation("com.github.twelvetesters:twelvetesters-android-sdk:0.5.0")
}
```

Initialize once, in your `Application` class:

```kotlin
class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TwelveTesters.initialize(
            this,
            TwelveTestersConfig(
                environment = TwelveTestersEnvironment.Production(
                    apiBaseUrl = "https://twelvetesters.com",
                    appKey = "your-public-app-key",
                ),
                requiredSeconds = 15,
            ),
        )
    }
}
```

Start verification when the tester's assignment is known:

```kotlin
TwelveTesters.startVerification(assignmentToken)
```

Verification stays active across app restarts until `TwelveTesters.stopVerification()` is called.
Until it starts, the SDK shows nothing and records nothing.

## Usage

| Call | Purpose |
|---|---|
| `TwelveTesters.initialize(application, config)` | Set up the SDK. Call once from `Application.onCreate()`. |
| `TwelveTesters.startVerification(token)` | Begin counting. Returns `false` if it cannot start. |
| `TwelveTesters.stopVerification()` | Stop counting and hide the timer. |
| `TwelveTesters.todayVerification()` | Today's `DailyVerification` record. |
| `TwelveTesters.verificationHistory()` | Stored records, newest first (up to 31 days). |
| `TwelveTesters.deviceInfo()` | The device details the SDK collects. |
| `TwelveTesters.addListener(listener)` | Receive updates on the main thread. |
| `TwelveTesters.clearLocalData()` | Delete local SDK data. Development mode only. |

`TwelveTestersConfig` options:

| Option | Default | Meaning |
|---|---|---|
| `environment` | (required) | `Development` or `Production(apiBaseUrl, appKey)` |
| `requiredSeconds` | `15` | Qualifying seconds needed per day (15 to 3600 in production; lower values are raised to 15) |
| `showOverlay` | `true` | Draw the timer inside the app's windows. The link code still shows until the tester links |

## Development and production modes

**`TwelveTestersEnvironment.Development`** is for local testing. It needs no TwelveTesters
account, assignment or network connection. Completed days are logged to Logcat (tag
`TwelveTesters`) and marked `RECORDED_LOCALLY`. Nothing is sent anywhere.

**`TwelveTestersEnvironment.Production`** submits completed days over HTTPS to the TwelveTesters
backend. It requires an HTTPS base URL, a public app key and an assignment token. Plain HTTP is
rejected.

Never ship a release build in development mode. The SDK logs a warning if development mode is used
in a non-debuggable build.

## How usage is measured

- **Foreground:** Activity lifecycle callbacks across all of the app's Activities. Usage counts
  while at least one Activity is resumed. Rotation and other configuration changes are not treated
  as leaving the app.
- **Interactive:** counting stops when the screen turns off or the device is locked.
- **Duration:** `SystemClock.elapsedRealtime()`, a monotonic clock. Changing the device clock does
  not change measured time. The wall clock is used only to decide which calendar day the usage
  belongs to and for informational timestamps.
- **No double counting:** only the interval between consecutive one-second checkpoints is added.
  The running period is held in memory, so time while the process is dead is never counted. A gap
  longer than 5 seconds between checkpoints, for example a stalled main thread, is capped.
- **Persistence:** progress is saved every second, when counting pauses, and on completion. After
  the process is killed, at most about one second is lost.
- **Day boundaries:** each local calendar day (`YYYY-MM-DD` in the device's time zone) has its own
  record. Usage that runs past midnight continues in the new day's record.
- **Events:** while verification is active, the SDK records timestamps for `FOREGROUND`,
  `BACKGROUND`, `RESUMED`, `PAUSED`, `CLOSED` and `PROCESS_TERMINATED`. A process that ended while in
  the foreground is detected on the next launch. At most 100 events are kept per day.

## The timer overlay

The timer is a 44 dp view added to each Activity's content frame. It lives inside your app's own
window, so it needs no `SYSTEM_ALERT_WINDOW` permission and no accessibility service. It:

- counts up to the requirement with a smoothly animated ring, then shows a tick;
- pauses the moment counting pauses;
- stays clear of the status bar, navigation bar and display cutouts;
- can be dragged anywhere, and remembers its position;
- only receives touches within its own circle.

The timer appears beneath dialogs and other separate windows, because those are drawn above the
Activity's window.

## Debug builds

When the app is debuggable (for example run from Android Studio), the SDK shows a small
"SDK connected" developer widget in the bottom-left corner instead of the tester link code. Tap
it to see the device and SDK version, preview what testers will see (the 15-second check-in,
"SDK disconnected", wrong phone date, session ended), or show a real tester link code to test
against a TwelveTesters session. Previews never send anything. Release builds are unchanged.
Debug builds also tell the dashboard which device they run on; release builds don't.

## Privacy

The SDK collects only:

- device manufacturer, model, Android version, API level and device type (phone or tablet);
- the host app's package name;
- daily qualifying seconds, completion time and lifecycle timestamps for the host app.

It does not collect advertising IDs, Android IDs, IMEI or serial numbers, contacts, location or
device fingerprints. It does not monitor other apps, record the screen or track touches. The
lifecycle events stay on the device; only the daily summary is submitted.

None of it needs a runtime permission: the make, model and Android version are public `Build`
constants. Host apps that ship the SDK to testers must still describe this data in Google Play's
Data safety form. The daily usage summary is app activity data; the device details are usually
declared under App info and performance (Diagnostics).

## Sample app

The `sample` module runs in development mode. It shows the collected device information, today's
record, the recorded events and the daily history.

1. Open `android-sdk/` in Android Studio, or use the command line below.
2. Run the `sample` configuration on a device or emulator.
3. Tap **Start verification** and watch the timer count.
4. Press Home or lock the screen. The timer pauses. Return to the app and it resumes.
5. Swipe the app away from Recents and reopen it. Progress is kept.
6. Tap **Open second screen**. Counting continues across Activities.
7. After 15 seconds the timer shows a tick and the status becomes `RECORDED_LOCALLY`.
8. **Clear local data** resets everything.

The sample also logs each change to Logcat under the tag `TwelveTestersSample`.

## Building

```bash
./gradlew :sdk:testDebugUnitTest        # unit tests
./gradlew :sdk:assembleRelease          # sdk/build/outputs/aar/sdk-release.aar
./gradlew :sample:installDebug          # install the sample on a connected device
./gradlew :sdk:publishReleasePublicationToLocalBuildRepository   # sdk/build/repo
```

On Windows use `gradlew.bat`. The build needs JDK 17 or later and the Android SDK (platform 36).
