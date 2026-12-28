# AeroNavis for Android

The Compose shell opens without requesting location or starting a service. Debug builds include a sample preview for the [permission and trip service walkthrough](TRIP_SERVICE.md). It follows the [trip contract](../docs/contracts/trip/README.md). The [debug region manager](feature/region-manager/README.md) installs synthetic local packs and displays a labelled offline map. Production region distribution, routing and live guidance remain future work.

## Build from a clean checkout

Use JDK 21 and the Android SDK command-line tools. Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to the SDK directory. Install the packages below after reviewing the SDK terms. Open `android/` as the Gradle root in Android Studio or use a terminal.

```sh
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36" "build-tools;36.0.0"
cd android
./gradlew --version
./gradlew clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./gradlew :app:testDebugUnitTest --tests 'org.aeronavis.app.ManifestTest'
```

On Windows use `gradlew.bat`. The first build downloads tools and dependencies. No private keys, map packs, model files or drive data are needed. Android generates a local debug key. Keep any machine-specific `sdk.dir` in ignored `android/local.properties`.

- APK lives at `app/build/outputs/apk/debug/app-debug.apk`.
- Open `app/build/reports/tests/testDebugUnitTest/index.html` and `app/build/reports/lint-results-debug.html` for results.
- To smoke test on an API 29+ device or emulator, run `./gradlew :app:installDebug`, switch to airplane mode and launch AeroNavis with location permission ungranted. Expect the empty region message without a permission dialog.

## Build boundaries

The wrapper pins Gradle 9.1.0 and its distribution checksum. Android Gradle Plugin 9.0.0 supplies built-in Kotlin 2.2.10. The Compose compiler uses 2.2.10, with Compose BOM 2025.08.01 and Activity Compose 1.10.1. The app compiles and targets API 36 with Build Tools 36.0.0, JVM target 17 and a proposed device floor of API 29.

The trip shell is `:app`. The [offline renderer lab](core/maps/renderer/README.md) is a separate experiment with its own application ID and no dependency from the shell. Add modules in `settings.gradle.kts` when they have code. The Android shell owner coordinates registration, shared manifest changes and Android CI. The app will assemble features and core implementations. Features depend on core interfaces and shared UI. Core code must stay independent of features and the app.

## Planned responsibilities

- `app/` — Application entry point, DI wiring, foreground location service, and app-level navigation
- `core/sensors/` — `SensorManager`, `LocationManager`, timestamp ordering, and capability reporting (`@sumittiwari1302`)
- `core/fusion/` — 15-DOF error-state EKF, alignment, Mahalanobis gating, and car constraints (`@sumittiwari1302`)
- `core/navigation/` — Road candidate matching, outage/pause policy, and guidance state machine (`@sumittiwari1302`)
- `core/maps/` — MapLibre rendering, local search, and offline routing adapter (`@rudraabhishek-collab`)
- `core/storage/` — Room database, pack verification, and atomic snapshot activation (`@rudraabhishek-collab`)
- `core/ui/` — Shared Compose theme, WCAG 2.2 AA components, and uncertainty overlays (`@rudraabhishek-collab`)
- `feature/` — Feature screens (Home, Region Manager, Preview, Setup, Driving, Diagnostics, Summary) (`@rudraabhishek-collab`)

See [docs/TRD.md](../docs/TRD.md), [docs/SYSTEM_DESIGN.md](../docs/SYSTEM_DESIGN.md), [docs/UI_UX_DESIGN_BRIEF.md](../docs/UI_UX_DESIGN_BRIEF.md), and [docs/REPOSITORY_STRUCTURE.md](../docs/REPOSITORY_STRUCTURE.md).

## Issue #8 verification

On 27 December 2026, a clean source copy on macOS arm64 with Adoptium JDK 21.0.11 and the versions above passed `./gradlew --no-daemon clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Both tests passed. Lint reported zero errors and three update suggestions for Gradle, the Compose BOM and Activity Compose.

In a disposable copy, changing the expected service type from `location` to `invalid` and running `./gradlew --offline :app:testDebugUnitTest --tests org.aeronavis.app.ManifestTest` produced one failed test out of two and exit code 1. Restoring the assertion and repeating the command passed both tests.

With cached dependencies, `./gradlew --offline :app:assembleDebug :app:testDebugUnitTest --tests org.aeronavis.app.ManifestTest :app:lintDebug` also passed. Build Tools 36.0.0 `apksigner verify --verbose app/build/outputs/apk/debug/app-debug.apk` verified the debug signature.

The merged manifest had no internet or background location permission. Inspection of the launch source and compiled activity found no permission request or service start. The device smoke test and hosted GitHub Actions run remain unverified.
