# Offline MapLibre experiment · #15

**Recommendation for #23 and #35** — Keep the local XYZ vector layout as a test input for the pack builder. Hold production selection until the Android checks below pass. MapLibre Compose 0.11.0 with Android SDK 11.13.0 compiles against the existing Kotlin and Compose toolchain. It accepts a local style URI and exposes rendered-feature queries. A separate native MapView would add lifecycle management and would still use the same resource loader. Try that fallback only if the wrapper fails on this fixture. Neither MBTiles nor a writable file-backed pack has been tested.

This application has its own process and package, `org.aeronavis.renderer`. The trip app has no dependency on it. It renders synthetic geometry inside the [proposed Delhi envelope](../../../../docs/coverage/pilot.geojson). It offers no navigation or real-world coverage.

## Evidence from 27 December 2026

The following captures show the same four vector tiles in MapLibre Native on macOS ARM64. These offscreen renders contain only generated data. The Android interface adds a persistent credit line below the map.

![Four synthetic tiles with labels वन, नगर, Park and Town](evidence/center@1x.png)

AeroNavis synthetic map and markers · [MIT](src/main/assets/pilot-v1/LICENSE.txt). Modified Noto glyphs · [Latin OFL](src/main/assets/pilot-v1/NotoSans-OFL.txt) and [Devanagari OFL](src/main/assets/pilot-v1/NotoSansDevanagari-OFL.txt).

| Host render | First labelled image | Peak process RSS through three views | Local requests |
| --- | ---: | ---: | --- |
| [1× center](evidence/center@1x.png), [west](evidence/west@1x.png), [east](evidence/east@1x.png) | 117 ms | 76,096 KiB | [8 distinct paths](evidence/host-1x.txt) |
| [2× center](evidence/center@2x.png), [west](evidence/west@2x.png), [east](evidence/east@2x.png) | 68 ms | 94,160 KiB | [8 distinct paths](evidence/host-2x.txt) |

Each density ran once in a fresh Node process. The timer begins before loading the native module and ends after the first rendered image passes pixel checks. RSS includes Node and PNG encoding. Device and OS caches may be warm. These samples cannot establish Android performance or comparative speed. The host loads the style directly and services only inventoried asset URLs from memory. Both runs requested four MVT files, two glyph ranges and the correct sprite pair. No external request was needed. The Hindi labels exercise plain letters only. Test matras, conjuncts and longer names before selecting a shaping strategy.

**Android build verified, device results pending.** The combined clean build, JVM tests and lint passed on JDK 21 with Android SDK 36. All three renderer tests passed, including missing Hindi glyphs and corruption or omission of every file. The packaged bytes matched the source fixture. The final manifest has network-state visibility but no Internet, Wi-Fi state or location permissions. The SDK HTTP interceptor counts attempted remote requests and rejects them. No connected device or local emulator was available. Cold restart, actual Android requests, credit visibility, screenshots, label timing and peak RSS remain unmeasured on Android.

## Android reproduction

From the [Android Gradle root](../../../README.md) run

```sh
./gradlew :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug
./gradlew :core:maps:renderer:installDebug
```

Use a dedicated, unlocked portrait emulator with no accounts or notifications. Select it using `ANDROID_SERIAL`, enable airplane mode and switch Wi-Fi off. With adb on PATH, run `python3 core/maps/renderer/device_check.py`. The script clears **all data of the lab package only**, including MapLibre caches, while the installed APK retains the immutable fixture. It saves full emulator screenshots and app-only text under ignored `build/device/`. Inspect and redact before sharing. The report parser was checked with synthetic input only.

1. Initial launch and a second cold launch must show four markers and the four labels at zoom 14 on a sufficiently large display. Confirm the MIT and OFL line stays visible and HTTP stays at zero. Inspect the actual lettering, since feature counts alone cannot establish readability.
2. West and East move across the central seam and zoom to 15. Expect वन and Town respectively. Reset returns to the four-way intersection. Pan manually across both axes and pinch through zoom 16. Outside the fixture, expect only the background.
3. Record Android API, device class, density, first label and peak RSS. First label measures process start to the first nonempty text-layer query sampled every 50 ms. It approximates presentation time. Peak RSS reads the process high-water mark from `/proc/self/status`. Missing metrics or an empty map fail the check.
4. The final cold launch injects a missing Devanagari range at the asset reader. Expect `Incomplete pack · fonts/Pilot/2304-2559.pbf` before MapLibre starts. A normal relaunch restores the unchanged fixture.

## Snapshot inventory

[Inventory](src/main/assets/pilot-v1/inventory.sha256) lists 14 payload hashes. The app pins the inventory digest in [Snapshot.kt](src/main/kotlin/org/aeronavis/renderer/Snapshot.kt) and verifies all bytes before loading [style.json](src/main/assets/pilot-v1/style.json). The APK supplies one immutable `pilot-v1` namespace across every camera change. External packs will additionally require a signed manifest and a lease for the [trip's pinned version](../../../../docs/contracts/trip/README.md).

| Path within pilot-v1 | Contents |
| --- | --- |
| style.json | Style v8, asset-only references, source bounds and attribution |
| tiles/14/{11706,11707}/{6831,6832}.pbf | Four hand-authored XYZ tiles, extent 4096, with blocks, parks, roads and places. Zoom 15–16 overzooms level 14. |
| fonts/Pilot/{0-255,2304-2559}.pbf | Sparse 24 px signed-distance glyphs for exactly the fixture labels |
| marker and marker@2x, each JSON and PNG | Original blue stop icon at both densities |
| LICENSE.txt and two matching OFL notices | Required credits under the [rights register](../../../../docs/coverage/RIGHTS.md) |

## Reproduce the host evidence

Use Node 22.14.0 and install `@maplibre/maplibre-gl-native@6.4.1` and `pngjs@7.0.0` in a temporary directory. Point `NODE_PATH` at its node_modules. Run `node render.cjs 1` and `node render.cjs 2` from this directory with graphics access. Compare `build/evidence/` against the captures above. The script fails on missing resources, unexpected requests, transparent frames or absent label and marker colors.

Regeneration is optional. With Python 3.12 use Pillow 11.3.0, NumPy 2.5.5, SciPy 1.16.1 and mapbox-vector-tile 2.2.0. From [Google Fonts revision d50d12f162efc7bde4ce60f64b03949c56c9f317](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl), use the following source pairs in a temporary directory.

| Source under ofl | Local names for font and OFL.txt |
| --- | --- |
| notosans/NotoSans[wdth,wght].ttf | NotoSans.ttf and NotoSans.txt |
| notosansdevanagari/NotoSansDevanagari[wdth,wght].ttf | NotoSansDevanagari.ttf and NotoSansDevanagari.txt |

Run `python generate.py /path/to/inputs` from this directory. It checks the source font hashes, writes glyphs under the new name Pilot, copies the notices and regenerates the inventory. Review any digest changes before updating the pin. No original font binaries, public tiles, imagery or drive data are needed at runtime.
