function loadConfigPlugins() {
  try {
    return require("expo/config-plugins");
  } catch {
    // Linked installs (npm file:, workspaces) resolve from the plugin's real path, not the app.
    return require(require.resolve("expo/config-plugins", { paths: [process.cwd()] }));
  }
}

const { withAppBuildGradle, withMainApplication, withProjectBuildGradle } = loadConfigPlugins();

const SDK_VERSION = "0.4.1";
// The SDK is published on JitPack, so the group is com.github.<github-org>.
const COORDINATE = `com.github.twelvetesters:twelvetesters-android-sdk:${SDK_VERSION}`;
const MARKER = "// @twelvetesters/expo-plugin";

function withTwelveTesters(config, props = {}) {
  const { appKey, apiBaseUrl = "https://twelvetesters.com" } = props;
  if (!appKey || !/^tt_app_/.test(appKey)) {
    throw new Error(
      '@twelvetesters/expo-plugin: set "appKey" to the key from your listing\'s Connect the SDK page.'
    );
  }

  config = withProjectBuildGradle(config, (cfg) => {
    if (cfg.modResults.language !== "groovy") return cfg;
    if (!cfg.modResults.contents.includes(MARKER)) {
      cfg.modResults.contents += `
${MARKER}
allprojects {
    repositories {
        maven {
            url "https://jitpack.io"
            content { includeGroup("com.github.twelvetesters") }
        }
    }
}
`;
    }
    return cfg;
  });

  config = withAppBuildGradle(config, (cfg) => {
    if (cfg.modResults.language !== "groovy") return cfg;
    const src = cfg.modResults.contents;
    if (!src.includes(COORDINATE)) {
      cfg.modResults.contents = src.replace(
        /dependencies\s*\{/,
        `dependencies {\n    implementation("${COORDINATE}") ${MARKER}`
      );
    }
    return cfg;
  });

  config = withMainApplication(config, (cfg) => {
    let src = cfg.modResults.contents;
    if (src.includes("TwelveTesters.initialize")) return cfg;
    const kotlin = cfg.modResults.language === "kt";

    const imports = kotlin
      ? [
          "import com.twelvetesters.sdk.TwelveTesters",
          "import com.twelvetesters.sdk.TwelveTestersConfig",
          "import com.twelvetesters.sdk.TwelveTestersEnvironment",
        ]
      : [
          "import com.twelvetesters.sdk.TwelveTesters;",
          "import com.twelvetesters.sdk.TwelveTestersConfig;",
          "import com.twelvetesters.sdk.TwelveTestersEnvironment;",
        ];
    src = src.replace(/^(package [^\n]+\n)/m, `$1\n${imports.join("\n")}\n`);

    const call = kotlin
      ? `
    TwelveTesters.initialize(
      this,
      TwelveTestersConfig(
        TwelveTestersEnvironment.Production(
          apiBaseUrl = "${apiBaseUrl}",
          appKey = "${appKey}",
        ),
      ),
    )`
      : `
    TwelveTesters.initialize(
      this,
      new TwelveTestersConfig(
        new TwelveTestersEnvironment.Production("${apiBaseUrl}", "${appKey}")
      )
    );`;

    const superCall = kotlin ? /super\.onCreate\(\)\n/ : /super\.onCreate\(\);\n/;
    if (!superCall.test(src)) {
      throw new Error("@twelvetesters/expo-plugin: could not find super.onCreate() in MainApplication.");
    }
    cfg.modResults.contents = src.replace(superCall, (m) => `${m}${call}\n`);
    return cfg;
  });

  return config;
}

module.exports = withTwelveTesters;
