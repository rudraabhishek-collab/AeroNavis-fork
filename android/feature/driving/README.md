# Driving and paused guidance · #50

Preview and foreground notification re-entry display the same service-owned journey. Stop targets the displayed trip ID. No location prompts or settings actions appear in this view.

## Display contract

`DriveFrame.present` resolves one snapshot against monotonic time. The coordinator publishes the matched fix, maneuver and next edge distance together. The pinned pack supplies road endpoints, local east/north coordinates and attribution. The debug pilot uses a schematic graph and synthetic edge distances. Its GPS feed provides no bearing, so the live point is a dot. The arrow requires an explicit bearing.

Only fresh, reliable guidance with a complete path and approved instruction may show the next distance. A weak observation keeps the last reliable point. Loss of freshness, ambiguity or rerouting removes the countdown and live marker. The estimate path requires an explicitly authorized `BoundedEstimate`, a previous fix and a finite positive radius. The map projects its hatched outline using the route's metres-to-pixels scale. Expiry returns to the last reliable point. The GPS-only service cannot authorize extrapolation.

## Synthetic journey review

The following renders use 160% text at 412 × 864 and 864 × 412. The synthetic road diagram contains no private trip data. The fixture provides a bearing and a separate approved estimate to exercise both visuals.

| Input | Expected | Observed | Portrait | Landscape |
|---|---|---|---|---|
| Reliable | Show maneuver and distance | Turn right, 120 m, live arrow | [View](evidence/good-portrait.png) | [View](evidence/good-landscape.png) |
| Weak | Withhold exact cues | Last reliable point, age 1 s | [View](evidence/weak-portrait.png) | [View](evidence/weak-landscape.png) |
| Bounded estimate | Show uncertainty at route scale | Outlined hatching, radius 64 m, age 7 s | [View](evidence/estimated-portrait.png) | [View](evidence/estimated-landscape.png) |
| Ambiguous fork | Pause without arrow or countdown | Road unclear, hollow point, age 9 s | [View](evidence/paused-portrait.png) | [View](evidence/paused-landscape.png) |
| Recovery | Restore fresh guidance | Turn right, 120 m, age 0 s | [View](evidence/recovery-portrait.png) | [View](evidence/recovery-landscape.png) |

Stop received exactly one click in each render. A separate coordinator test verifies the pilot credits, weak fix handling, recovery and outage.

## Accessibility sequence

The screen uses a single polite live region for changes in status or maneuver. Time, distance and uncertainty radius remain individually readable outside it. The expected and observed sequence of distinct live-region values with repeated frames and changing distances was

1. GPS reliable. Turn right
2. Weak GPS. Waiting for GPS
3. Position estimated. Exact turns unavailable.
4. Guidance paused. Road unclear
5. GPS reliable. Turn right

The test checks live-region text changes. Actual TalkBack speech, rotation on Android, system insets and notification re-entry still require device verification.

## Reproduce

From `android/` with dependencies cached, run

```sh
./gradlew --offline --configure-on-demand :feature:driving:test --rerun :trip-coordinator-tests:test :feature:preview:test
./gradlew --offline --configure-on-demand :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :feature:preview:offlineTest
```

The second command uses macOS sandbox-exec to deny network access to JUnit. Screenshots regenerate in `feature/driving/build/evidence/`. Verified with OpenJDK 25.0.3, Gradle 9.1.0, Kotlin 2.2.10 and Compose Desktop 1.8.2. The Android SDK was unavailable. No emulator or physical device run was performed.
