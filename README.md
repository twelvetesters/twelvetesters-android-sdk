<div align="center">

# TwelveTesters Android SDK

**Automatic, privacy-first proof of testing for Google Play closed tests.**

[![JitPack](https://jitpack.io/v/twelvetesters/twelvetesters-android-sdk.svg)](https://jitpack.io/#twelvetesters/twelvetesters-android-sdk)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Min API](https://img.shields.io/badge/API-23%2B-brightgreen.svg)](#requirements)
[![Kotlin & Java](https://img.shields.io/badge/Kotlin%20%26%20Java-supported-7F52FF.svg?logo=kotlin&logoColor=white)](#requirements)
[![Permissions](https://img.shields.io/badge/permissions-INTERNET%20only-success.svg)](#privacy)

[Website](https://twelvetesters.com) ·
[Quick start](#quick-start) ·
[Remove before production](#remove-the-sdk-before-production) ·
[Privacy](#privacy) ·
[Report a vulnerability](SECURITY.md)

</div>

---

> [!WARNING]
> **For closed testing only. Remove the SDK before you publish your app to production.**
> This SDK exists to verify testers during your Google Play closed test. When your testing is
> done, delete the dependency and the initialisation code, then build your public release.
> See [Remove the SDK before production](#remove-the-sdk-before-production).

The TwelveTesters SDK is a small Android library that confirms a tester really used your app
on each day of your closed test. A screenshot only shows one moment. The SDK measures the
time your app is actually open and on screen, so you know who tested and who didn't.

- **Real usage, not a picture.** Counts the seconds your app is in the foreground with the screen
  on and unlocked, using a monotonic clock that the device clock can't change.
- **Nothing for testers to do.** They enter a one-time code once. After that, daily check-ins are
  automatic.
- **No special permissions.** Only `INTERNET`. No overlay permission and no accessibility service.
- **Small and transparent.** No analytics, crash reporting, screenshots or touch tracking. Read the
  code: it's all here.

## Contents

- [How it works](#how-it-works)
- [Requirements](#requirements)
- [Quick start](#quick-start)
- [Remove the SDK before production](#remove-the-sdk-before-production)
- [API reference](#api-reference)
- [Development and production modes](#development-and-production-modes)
- [How usage is measured](#how-usage-is-measured)
- [The timer overlay](#the-timer-overlay)
- [Debug builds](#debug-builds)
- [Privacy](#privacy)
- [Expo](#expo)
- [Sample app](#sample-app)
- [Building from source](#building-from-source)
- [Security](#security)
- [License](#license)

## How it works

1. **You connect your app.** Add the dependency and one initialisation call, using the app key
   from your listing's **Connect the SDK** page on TwelveTesters.
2. **Testers link their install.** The first time a tester opens your closed-test build, the SDK
   shows a one-time code. They enter it on their TwelveTesters session page, which counts as
   their install proof and Day 1 check-in.
3. **Daily check-ins happen automatically.** Each day a small timer counts while the tester
   explores your app. When the daily requirement is met (15 seconds by default), the day is
   submitted to TwelveTesters, which decides whether the check-in is accepted.

The SDK confirms that the app was opened and stayed in the foreground for the required time. It
does not judge how well someone tested, and it doesn't guarantee Google Play approval.

## Requirements

| | |
|---|---|
| Android | 6.0 (API 23) or later |
| Language | Kotlin 2.0+ or Java |
| Build | Android Gradle Plugin 8.x, JDK 17+ |
| Runtime permissions | None |
| Manifest permissions | `INTERNET` only, merged automatically |
| Dependencies | `kotlin-stdlib` only |

Tested end to end with native Android (Kotlin, Java, Jetpack Compose), Kotlin/Compose
Multiplatform, React Native, Expo, Flutter and Ionic Capacitor.

## Quick start

> [!TIP]
> **The fastest way is to let your AI coding assistant do it.** Your listing's **Connect the SDK**
> page on TwelveTesters has a ready-made setup prompt with your app key already filled in. Paste
> it into Claude, ChatGPT, Cursor or any coding assistant, and it wires up the SDK for your
> framework step by step.

To set it up by hand:

**1. Add the JitPack repository** to `settings.gradle.kts` (or the project-level `build.gradle`
if you don't use `dependencyResolutionManagement`):

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

**2. Add the dependency** to your app module:

```kotlin
dependencies {
    implementation("com.github.twelvetesters:twelvetesters-android-sdk:0.6.1")
}
```

**3. Initialise once** in your `Application` class:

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
            ),
        )
    }
}
```

<details>
<summary>Java</summary>

```java
public class MyApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        TwelveTesters.initialize(
            this,
            new TwelveTestersConfig(
                new TwelveTestersEnvironment.Production(
                    "https://twelvetesters.com",
                    "your-public-app-key"
                )
            )
        );
    }
}
```

</details>

If you created a new `Application` class, register it with `android:name` on the `<application>`
element in `AndroidManifest.xml`.

**4. Run a debug build and open the app.** Your listing's **Connect the SDK** page shows
**Connected** within a few seconds, and the app shows a small "SDK connected" developer widget.

That's it. In production mode, **don't call `startVerification()` yourself**. The SDK starts
automatically once a tester links their install with their code.

The app key is a public identifier, not a secret, so it's fine to keep it in source code.
TwelveTesters only accepts it from the package name registered on your listing.

## Remove the SDK before production

> [!IMPORTANT]
> The TwelveTesters SDK is only meant for your closed-testing builds. **Once your closed test is
> finished, remove it before you promote your app to production.**

1. Delete the dependency from your app module:
   `implementation("com.github.twelvetesters:twelvetesters-android-sdk:…")`
2. Delete the JitPack repository line, if you added it only for this SDK.
3. Delete the `TwelveTesters.initialize(...)` call. If you created an `Application` class only for
   the SDK, remove it and its `android:name` entry in `AndroidManifest.xml`.
4. **Expo:** remove `@twelvetesters/expo-plugin` from `app.json` and `package.json`, then run
   `npx expo prebuild --platform android --clean`.
5. Build your release, and update your Play Console **Data safety** form if you declared data
   only because of the SDK.

Your production users never need the SDK, and removing it keeps your public release as small and
simple as possible.

## API reference

| Call | Purpose |
|---|---|
| `TwelveTesters.initialize(application, config)` | Set up the SDK. Call once from `Application.onCreate()`. |
| `TwelveTesters.startVerification(token)` | Begin counting. Returns `false` if it cannot start. For development mode and the sample app. |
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

Verification stays active across app restarts until `TwelveTesters.stopVerification()` is called.
Until it starts, the SDK shows nothing and records nothing.

## Development and production modes

**`TwelveTestersEnvironment.Development`** is for local testing. It needs no TwelveTesters
account, assignment or network connection. Completed days are logged to Logcat (tag
`TwelveTesters`) and marked `RECORDED_LOCALLY`. Nothing is sent anywhere.

**`TwelveTestersEnvironment.Production`** submits completed days over HTTPS to the TwelveTesters
backend. It requires an HTTPS base URL and a public app key. Plain HTTP is rejected.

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
it to see the device and SDK version, preview what testers will see (a quick 15-second check-in,
connection lost, wrong phone date, session ended), or show a real tester link code to test
against a TwelveTesters session. Previews never send anything. Release builds are unchanged.
Debug builds also tell the dashboard which device they run on; release builds don't.

## Privacy

The SDK collects only:

- device manufacturer, model, Android version, API level and device type (phone or tablet);
- the host app's package name;
- the package name of the store that installed the host app (for example `com.android.vending`
  for Google Play; empty for builds installed from Android Studio), and whether the device looks
  like an emulator. TwelveTesters uses these only to confirm a release build came from Google Play
  on a real phone;
- daily qualifying seconds, completion time and lifecycle timestamps for the host app;
- the device's time zone;
- a random tester token (`tt_tst_…`) created on the device to link it to a TwelveTesters testing
  session. The server stores only its SHA-256 hash.

It does not collect advertising IDs, Android IDs, IMEI or serial numbers, contacts, location or
device fingerprints. It does not monitor other apps, record the screen or track touches. The
lifecycle events stay on the device; only the daily summary is submitted.

None of it needs a runtime permission: the make, model and Android version are public `Build`
constants.

### Google Play Data safety

Apps that ship the SDK to testers must describe this data in Google Play's **Data safety** form
(closed testing tracks included). Declare as collected, for **App functionality**:

| Data type | Subtype | What it covers |
|---|---|---|
| App activity | App interactions | The daily usage summary |
| App info and performance | Diagnostics | The device details |
| Device or other IDs | | The tester token |

Mark each as collected, not shared, not processed ephemerally, and required when the SDK is used.

## Expo

Use the config plugin in [`expo-plugin/`](expo-plugin), published on npm as
[`@twelvetesters/expo-plugin`](https://www.npmjs.com/package/@twelvetesters/expo-plugin). It adds
the repository, the dependency and the initialisation call during `expo prebuild`. Expo Go can't
load native SDKs, so testers need a development or store build.

## Sample app

The `sample` module runs in development mode. It shows the collected device information, today's
record, the recorded events and the daily history.

1. Open this project in Android Studio, or use the command line below.
2. Run the `sample` configuration on a device or emulator.
3. Tap **Start verification** and watch the timer count.
4. Press Home or lock the screen. The timer pauses. Return to the app and it resumes.
5. Swipe the app away from Recents and reopen it. Progress is kept.
6. Tap **Open second screen**. Counting continues across Activities.
7. After 15 seconds the timer shows a tick and the status becomes `RECORDED_LOCALLY`.
8. **Clear local data** resets everything.

The sample also logs each change to Logcat under the tag `TwelveTestersSample`.

## Building from source

```bash
./gradlew :sdk:testDebugUnitTest        # unit tests
./gradlew :sdk:assembleRelease          # sdk/build/outputs/aar/sdk-release.aar
./gradlew :sample:installDebug          # install the sample on a connected device
./gradlew :sdk:publishReleasePublicationToLocalBuildRepository   # sdk/build/repo
```

On Windows use `gradlew.bat`. The build needs JDK 17 or later and the Android SDK (platform 36).

Project layout:

```
├── sdk/          The library (JitPack artifact com.github.twelvetesters:twelvetesters-android-sdk)
├── sample/       A small app for trying the SDK locally
└── expo-plugin/  Expo config plugin (@twelvetesters/expo-plugin)
```

## Security

Please don't report security issues in public GitHub issues. See [SECURITY.md](SECURITY.md) for how
to report a vulnerability privately.

## License

Released under the [MIT License](LICENSE).

TwelveTesters is not affiliated with Google. Google Play is a trademark of Google LLC.
