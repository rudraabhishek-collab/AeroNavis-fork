# Offline region manager (#35)

FR-004 · NFR-001 · NFR-003 · AN-034 · M3

Open **Manage offline maps** from Browse in the debug app. Install the sample
or use the document picker to import [pilot-1.zip](demo/pilot-1.zip), then
[pilot-2.zip](demo/pilot-2.zip). These illustrate a small synthetic Delhi
region. The geometry is fictional and unsuitable for navigation. No location
or network permission is required. The release app has no demo entry point.

## Data and lifetime

- The debug host uses a private catalog, separate staging directory and the
  two exact fixture manifest hashes and signature strings in PilotCatalog.
  Regenerate the deterministic ZIPs with `python3 make_demo.py` in this
  directory. The synthetic signing key stays in that generator. Only pinned
  test manifests are accepted. A real catalog needs approved signing keys,
  data rights, transport configuration and its own compatibility gate.
- An offer supplies region, sequence, version, archive length and expanded
  byte limit. The free-space figure is a conservative full transfer estimate
  including the worker's 1 MiB allowance. #24 checks available space again
  using the actual retained prefix. A configured download source enables the
  download button. The pilot has no remote origin. Import streams restart
  from zero. A remote checkpoint can resume through the worker after restart.
- #31 runs the offline checks before switching the active version. The manager
  obtains a fresh lease, reopens the selected directory and reads the map
  before reporting readiness. A failed update preserves the current view.
  Removing a map detaches it from new readers. Existing trip leases remain
  independent. The publisher sequence floor survives removal.
- The pilot extends #23's tile descriptor with four inline vector tiles.
  Each contains local streets, greenspace and a label in a 1000 × 600 plane.
  The Compose canvas draws intersecting tiles, the arterial and water. Fit
  initially shows all four. Full verification checks all labels. The viewer
  reads no external URLs. The bare #23 descriptor has no geometry and fails
  the label check. This fixture renderer does not decode MapLibre MVT files.
- Original attribution and the synthetic credit appear below the map,
  separate from zoom and fit controls. In landscape the map and details
  scroll independently. For #45 use the pinned region identity for search
  and planning. A trip must own its lease until all readers detach.

## Compose captures

The shared screen was rendered with Compose Desktop 1.8.2 and Skia on macOS.
These are JVM captures at 412 × 892 and 892 × 412, density 1. The progress
capture supplies a fixed 60% state because the tiny local ZIP completes in a
single chunk. The failure capture uses a simulated origin error after import.

| State | Portrait | Landscape |
| --- | --- | --- |
| Empty | [Portrait](evidence/empty-portrait.png) | [Landscape](evidence/empty-landscape.png) |
| Transferring | [Portrait](evidence/transferring-portrait.png) | [Landscape](evidence/transferring-landscape.png) |
| Ready offline | [Portrait](evidence/ready-portrait.png) | [Landscape](evidence/ready-landscape.png) |
| Failed update | [Portrait](evidence/failed-portrait.png) | [Landscape](evidence/failed-landscape.png) |
| Failed update at 160% text | [Portrait](evidence/large-text-portrait.png) | [Landscape](evidence/large-text-landscape.png) |

## Reproduction and evidence

From the Android Gradle root run the first command for portable tests and
the second on macOS for a separate JVM with network access denied. Output
images go to `feature/region-manager/build/screens`.

```sh
./gradlew --configure-on-demand :feature:region-manager:test :core:maps:search:test :core:storage:regions:test :core:storage:transfer:test
./gradlew --configure-on-demand :feature:region-manager:offlineTest
```

JDK 25.0.3, Java target 17, Gradle 9.1.0. Seven manager tests passed in
both runs. All 29 search, catalog and transfer regression tests passed.

| Check | Expected and observed |
| --- | --- |
| Cold start, import, reopen | No initial map. Reopened pilot-1 with four labels and ODbL credit |
| Visible southwest tile | Only Pragati Maidan selected |
| Insufficient space | Explicit space error, pilot-1 retained |
| Interrupted update and restart | Resumed at byte 2300, reopened pilot-2 |
| Cancel | No active map or partial file on first install |
| Missing labels | Invalid descriptor rejected. Failed label gate retained pilot-1 and permitted retry |
| Failed update | Existing map, credits and retry action remain available |

The Android SDK was unavailable on this host. The app Kotlin sources passed
a separate compiler check against cached Android API classes and resolved
debug dependencies with temporary resource symbols. APK packaging, touch
interaction, screen reader output and actual Android rendering still require
an SDK and device. On a device, repeat the import in airplane mode, restart,
rotate with large text, pan and zoom, and check attribution and removal.
