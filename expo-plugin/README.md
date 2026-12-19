# @twelvetesters/expo-plugin

Expo config plugin that adds the [TwelveTesters](https://twelvetesters.com) Android SDK to your app
during `expo prebuild`.

## Install

```bash
npm install --save-dev @twelvetesters/expo-plugin
```

Add it to `app.json` with the app key from your listing's **Connect the SDK** page:

```json
{
  "expo": {
    "android": { "package": "com.example.yourapp" },
    "plugins": [
      ["@twelvetesters/expo-plugin", { "appKey": "YOUR_APP_KEY" }]
    ]
  }
}
```

Then regenerate the native project:

```bash
npx expo prebuild --platform android
```

## What it does

- Adds the JitPack repository, scoped to the `com.github.twelvetesters` group.
- Adds `com.github.twelvetesters:twelvetesters-android-sdk` to `android/app/build.gradle`.
- Calls `TwelveTesters.initialize(...)` in `MainApplication` right after `super.onCreate()`.

No JavaScript changes are needed. Expo Go can't load native SDKs, so testers need a development or
store build.

## Options

| Option | Default | Meaning |
|---|---|---|
| `appKey` | (required) | Public app key from TwelveTesters |
| `apiBaseUrl` | `https://twelvetesters.com` | TwelveTesters server URL |

## Licence

MIT
