# Manual route preview (#45)

FR-005 · NFR-003 · AN-043 · M4

Connects pinned [#31 region leases](../../core/storage/regions/README.md),
[#32 local search](../../core/maps/search/README.md), and the
[#33 offline car router](../../core/maps/router/) to a Compose manual route
preview screen (`PreviewScreen`). Debug builds open it from **Preview routes**
in Browse (`PreviewActivity`). The release app has no demo entry point and
requests no new manifest permissions.

## Behavior and boundaries

- **Offline, no location permission required:** Manual planning works with
  location denied and networking blocked. The screen pins one `#31` snapshot
  for search, routing, coverage polygon display, and attribution credits.
- **Ambiguous names & invalid choices:** Duplicate place names stay distinct
  with locality and `PlaceId` key (e.g. `Central Park · East` vs `West`).
  Unresolved places, outside-coverage pins, polygon holes, and disconnected
  roads explain why they cannot be routed while preserving the accepted manual
  start and last valid route.
- **Stale work cancelled:** Both `SearchSession` (revision) and route
  calculation (atomic `requestId` + coroutine cancellation + `regionVersion`
  check) discard delayed responses so an old result cannot overwrite a newer
  destination.
- **Rotation resilience:** `SavedPreviewState` preserves query, manual start,
  and destination only when the active `manifestDigest` still matches.
- **Preview vs Start guidance:** `Preview route` and `Start guidance` are
  separate actions. `PreviewController.requestStartGuidance()` rejects
  `DENIED`, `APPROXIMATE`, `DISABLED`, and `READY_NO_LIVE_FIX` — a manual start
  point can never authorize live guidance.

## Compose captures

Rendered with Compose Desktop 1.8.2 and Skia on macOS (`412 × 892` and
`892 × 412`, density 1).

| State | Portrait | Landscape |
| --- | --- | --- |
| Empty | [Portrait](evidence/empty-portrait.png) | [Landscape](evidence/empty-landscape.png) |
| Ambiguous names | [Portrait](evidence/ambiguous-portrait.png) | [Landscape](evidence/ambiguous-landscape.png) |
| Loading | [Portrait](evidence/loading-portrait.png) | [Landscape](evidence/loading-landscape.png) |
| Valid route | [Portrait](evidence/valid-portrait.png) | [Landscape](evidence/valid-landscape.png) |
| Failed pin (hole) | [Portrait](evidence/failed-portrait.png) | [Landscape](evidence/failed-landscape.png) |
| Guidance gate (denied) | [Portrait](evidence/guidance-gate-portrait.png) | [Landscape](evidence/guidance-gate-landscape.png) |
| Failed at 160% text | [Portrait](evidence/large-text-portrait.png) | [Landscape](evidence/large-text-landscape.png) |

## Verification

From the Android Gradle root (`android/`):

```sh
./gradlew --offline --configure-on-demand :feature:preview:test :feature:preview:offlineTest :core:maps:search:test :feature:region-manager:test
```

Verified on macOS arm64 with Adoptium JDK 25.0.3 (JVM target 17) and Gradle
9.1.0. All **9/9** `PreviewControllerTest` checks passed in both standard and
macOS `sandbox-exec (deny network*)` offline runs, along with existing
`:core:maps:search` and `:feature:region-manager` regression suites.

| Scenario | Expected and observed |
| --- | --- |
| Ambiguous `"Central Park"` search + manual route | Distinct `east`/`west` rows; routed `A → B` (`180 m`, `Pack v1`) |
| Hole & outside-region dropped pins | Rejected (`OUTSIDE_COVERAGE`); manual start & prior route kept |
| Unresolved place (`"Pragati Maidan"`) | Rejected with drop-pin guidance; manual start kept |
| Disconnected road (`Z`) | Offline `DISCONNECTED` explanation; manual start kept |
| Delayed old route (`B`) vs newer (`C`) | Old response discarded; destination `C` (`320 m`) kept |
| Guidance gate (`DENIED`, `APPROXIMATE`, `DISABLED`, `READY_NO_LIVE_FIX`) | All blocked; manual start cannot authorize live guidance |
| Route version mismatch (`v99`) | Failed closed with `"Route version mismatch"` |
| Rotation restore / stale manifest digest | Same digest restored; mismatched digest rejected |

## Limitations

- The Android SDK was unavailable on this host, so APK packaging, Android
  device touch/TalkBack checks, and airplane-mode device walkthroughs remain
  unverified on hardware.
- `PreviewActivity` in `:app` (`debug`) wires `:core:maps:router`'s
  `LocalCarRouter` directly; `:feature:preview` stays pure JVM using the
  `RoutePlanner` interface (matching `:core:maps:search` and
  `:feature:region-manager`) because `:core:maps:router` is configured as an
  Android library module.
- Handoff to **#49** (active trip guidance & rerouting) uses the same pinned
  `RegionLease` and `GuidanceGate` boundary.
