# Precise location and trip service

## Disposable emulator regression

On a test-only API 30 emulator with pilot-1 installed, grant the mock-location app-op and pass syntheticPilot=true to the instrumentation runner. See the [exact steps](../docs/reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md). The provider is removed in a finally block. PreviewActivity shows historyPanel after stop. The test targets the synthetic journey and does not run a physical drive.


## Current debug pilot and release boundary

The sample trip below exercises service ownership only. Preview routes opens the synthetic local journey. TripService starts one location listener and an IMU-only SensorCaptureAdapter using a HandlerThread. The IMU interval request is 10 ms. Observed rates come from elapsed-realtime measurement timestamps. TripMotion uses a 50 ms reorder window, single-use accel/gyro pairs at most 10 ms apart, a 100 ms gap boundary and a 200 ms admission age limit. Invalid samples interrupt pairing. SensorHealthMonitor receives per-stream cadence, loss counters and Android thermal state. ActiveDrive shows measured pair cadence or unavailability. Absolute rates, delivery latency, accuracy transitions and listener shutdown require hardware verification.

Location callback age is measured under the estimator lock. Timely accepted fixes enter TripCoordinator. Heading is unavailable below 1.5 m/s. Unknown mount and yaw keep car constraints disabled. Device rotation uses the Android rotation vector adjusted for geomagnetic declination. Device-frame predictions stay outside guidance. They cannot extend a maneuver or bridge an outage. The parked check below leaves vehicle yaw unresolved. Require qualified rest and motion alignment, bias and clock verification, validated covariance and device decision before changing that boundary.

### Optional parked gyro check

In the debug pilot, first grant precise location and prepare a route. With the vehicle safely parked and phone mounted, the operator can choose the parked start in preview. Stay still until the check finishes. Ordinary Start guidance skips this step. ActiveDrive reports whether the check is running, unavailable or has estimated a diagnostic bias.

The start action supplies a monotonic confirmation timestamp for this trip only. TripMotion takes five seconds of ordered pairs after confirmation, with a ten-second total deadline and at most 1,251 pairs. RestAlignmentEstimator requires at least 400 pairs and applies gravity, variance, continuity and mean rotation checks. A reported speed ≥0.5 m/s during collection vetoes calibration. This conservative pilot threshold has not been tuned on hardware. Missing speed cannot establish rest, and constant-velocity motion may pass inertial checks. Explicit parked confirmation is essential.

The window clears on completion, failure or stop. An interruption or invalid health discards the bias. The diagnostic predictor uses the device-frame bias when GNSS and orientation are available. Neither samples nor bias are saved to trip history. No calibration result can change the selected road, authorize a maneuver or enable mounted fusion.

The service watchdog advances GNSS freshness even in the absence of IMU callbacks. Each continuous sensor interruption counts once until a fresh pair arrives. A missing road heading cannot decide between competing roads. Before display, each route must match the pinned graph, access rules, turn restrictions and costs. A skipped junction or backward progress beyond the current position bound pauses guidance for three consistent matched fixes. The position bound is compared with projected metres in the diagram, never with fixture route costs.

On stop, the coordinator freezes aggregate totals before clearing the visible route. Service cleanup reads those totals without retaining coordinates in the receipt. A settings retry reads history without replaying the save. LocalHistory captures consent and saves on IO. Tracked distance sums accepted matched position chords over short intervals. It includes possible GNSS jitter. Unknown time excludes covered intervals. Outage totals measure time beyond the freshness limit since a previous acceptable observation. They are operational counters, not independently measured GNSS outage durations. End stops on user action after arrival. Force-kill durability and process recovery are unverified. Read the Android instrumentation test alongside the JVM migration test before rollout.


Issue #11 · FR-002 · NFR-005 · NFR-006

Open **Preview sample trip** in a debug build. The fixed A → B example lets a tester exercise service ownership while the local router is under development. It has no map, verified region or maneuvers. Release builds omit this shortcut. A future real Start must use the matching verified preview and lease from the [trip contract](../docs/contracts/trip/README.md).

## Permission and service states

```mermaid
stateDiagram-v2
    [*] --> Browse
    Browse --> Preview: Select sample without permission
    Preview --> Rationale: Start
    Rationale --> Preview: Keep manual preview
    Rationale --> Rationale: Denied, approximate or GPS disabled
    Rationale --> Ready: Precise access and GPS enabled
    Ready --> Rationale: Access changes before confirmation
    Ready --> Starting: Explicit confirmation while resumed
    Starting --> Active: Service rechecks access and takes ownership
    Starting --> Preview: Launch or registration fails
    Active --> Active: Screen off or activity recreation
    Active --> Preview: Permission or provider lost
    Active --> Browse: Stop from screen or notification
    Starting --> Browse: Stop
```

Rationale and Ready are screen states within Preview. Returning from Settings refreshes eligibility without starting a trip. Android 13+ notification permission is separate. When notices are blocked, Stop remains available in the app. A foreground notification is still posted. No background location permission is requested.

The activity and non-exported service share one in-memory controller on the main thread. Rotation reads its latest state. Only the current trip ID can attach a listener, accept a callback or stop the service. The service checks access on each callback and polls once per second while scheduled, including during GPS outages. A sleeping device can delay polling. Provider loss, revocation and Stop invalidate the ID before removing the check, GPS listener and notification. Android may terminate the process on revocation. A fresh process returns to Browse and never resumes tracking automatically.

Active means the service owns the session. A GPS callback only sets an in-memory flag. No coordinates are logged, stored or sent. Issue #12 can attach acquisition to this ownership and cleanup path. Issue #49 must validate position and route independently before issuing guidance.

## Reproduce the checks

From `android/` with the [build prerequisites](README.md), run

```sh
./gradlew --no-daemon clean :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
```

For each of API 29 and 36, use an isolated test device with GPS enabled. Run the manual denial cases on a fresh install before the instrumented test, which grants foreground location and applicable notification permissions.

```sh
./gradlew :app:installDebug
# Complete the manual cases below, then start the automated device test.
./gradlew :app:connectedDebugAndroidTest
```

The device test taps through the sample, recreates the activity, checks the same trip ID and one trip notification, sends its Stop action and waits for Browse and notification removal.

## Redacted walkthrough

Record only API level, case, counts and outcome. Do not attach device identifiers, coordinates, notification contents or raw system dumps. Run while parked or use simulated positions.

| Case | Action and expected result | API 29 | API 36 |
| --- | --- | --- | --- |
| Denied | Launch without a prompt. Preview the sample, tap Start, request location and deny. Keep manual preview and confirm zero services. | Pending | Pending |
| Approximate | Choose approximate only. The preview stays visible and explains how to enable Precise. | No precision selector | Pending |
| Disabled | Grant precise access, disable location and return. Open Location settings and enable it. Returning never starts tracking. | Pending | Pending |
| Start and rotate | Allow notices, confirm Start GPS test twice quickly and rotate. Expect one service and one listener. | Pending | Pending |
| Screen off | Lock and unlock. Expect the same trip, with no second registration. | Pending | Pending |
| Notification Stop | Expand the trip notification and press Stop twice if possible. Expect zero services and listeners and no subsequent update. | Pending | Pending |
| Revoke | Start again, revoke location in Settings and simulate another fix. Expect zero registrations and no update. Require explicit Start again. | Pending | Pending |
| Notifications blocked | Block notifications in Settings. Confirm the explanation and stop from the screen. | Pending | Pending |

On a dedicated test device, inspect the active records in `adb shell dumpsys activity services org.aeronavis.app` and `adb shell dumpsys location` locally. Count only the current TripService and active GPS registrations for this package. Exclude historical entries. Compare counts before Start, after rotation and after teardown. Where the device does not expose registrations, record the count as unavailable.

## Local evidence

On 27 December 2026 the clean Gradle command above passed on macOS arm64 with JDK 21.0.11, Gradle 9.1.0, SDK 36 and Build Tools 36.0.0. Both APKs built. Two manifest tests and six controller tests passed. Lint reported zero errors and two version suggestions for Gradle and Activity Compose.

The controller tests exercise denied, approximate and disabled access, a hidden activity, repeated Start and Stop, revocation with and without a fix, stale events, failed launch and process loss. They count cleanup invocations using a test callback. Android listener removal, screen-off behavior, the notification action and system permission dialogs still need device evidence. ADB reported zero connected devices and no local emulator was available.
