# PocketKnife

A 3D-print slicer that runs entirely on your phone, for Android and iOS. The slicing engine is
[OrcaSlicer](https://github.com/SoftFever/OrcaSlicer)'s libslic3r, compiled for mobile. The 3D plate and toolpath
preview is three.js in a WebView. It works with any printer and needs no host software.

## Layout

```
shared/       Kotlin Multiplatform: all logic and state (view models, engine bridge, profiles)
composeApp/   Android app (Compose Multiplatform)
iosApp/       iOS app (SwiftUI). project.yml is the XcodeGen source; the .xcodeproj is generated
web/          three.js plate canvas (src/ is built into dist/, which is committed)
native/       C API over libslic3r (pocketknife.h), JNI bridge, engine build scripts
libs/         prebuilt engine (git-lfs): Android .so, iOS XCFramework
tools/        profile library generator (tools/profiles), version and CI helpers
fixtures/     engine test inputs
```

## Building

Requirements: macOS, JDK 17, Android SDK, Xcode (version in `xcode_version`), [XcodeGen](https://github.com/yonaskolb/XcodeGen),
Node.js, git-lfs.

```bash
git lfs install && git lfs pull                     # prebuilt engine + fixtures
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

./gradlew :shared:testDebugUnitTest                 # shared unit tests (JVM)
./gradlew :composeApp:installDebug                  # build + install the Android app

source tools/xcode_env.sh                           # selects the Xcode from xcode_version
cd iosApp && xcodegen generate && open iosApp.xcodeproj
```

The web viewer (`web/`): `npm ci`, `node --test test/*.test.mjs`, then `npm run build` after changing `web/src` (commit `dist/`).

### Engine

The app links the prebuilt engine in `libs/`. To rebuild it from source (several GB of dependencies, about an hour the first time):

```bash
cd native
./setup-orca.sh all     # clones the pinned OrcaSlicer tag, applies orca-mobile.patch, builds the native deps
./build.sh all          # builds libpocketknife for Android and iOS into ../libs
```

### Crash reporting

Release builds report crashes to Sentry only when they're built with a DSN: env `SENTRY_DSN_ANDROID` / `SENTRY_DSN_IOS`
(or Gradle properties `sentryDsnAndroid` / `sentryDsnIos`). Without one, crash reporting stays off.

## License

PocketKnife is licensed under the [GNU Affero General Public License v3.0](LICENSE), like OrcaSlicer, which it links.
Third-party components and their licenses are listed in the app (Settings → Licenses), generated from the Gradle dependencies and
`shared/src/licenses/components.json`.
