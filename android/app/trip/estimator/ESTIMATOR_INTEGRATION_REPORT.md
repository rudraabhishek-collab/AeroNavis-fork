# Ordered Trip Estimator Integration Report (#48)

FR-007 · NFR-004 · AN-045 · M5

- **Module:** `:app` (`org.aeronavis.app.trip.estimator`)
- **Owner (issue metadata):** `@sumittiwari1302` · **Reviewer:** `@shahkhushi0307`
- **Dependencies integrated:** `#16` (gap/epoch semantics), `#27` (`NominalPosePropagator`), `#28` (`ErrorStateCovariance`), `#29` (`GnssMeasurementFuser`), `#30` (`CarMotionConstraint`), `#34` (`HorizontalConfidenceCalculator`), `#37` (`GnssQualityStateMachine`), `#47` (`HealthEvent`).

## Architecture & Boundaries

- **One owner per active trip (`TripEstimatorOwner`):** Rejects events carrying any foreign/old `sessionId` (`rejectedStaleSession++`).
- **Ordered event pipeline:** Processes `ImuPair`, `GnssFix`, `HealthUpdate`, `MountStatus`, `Gap`, and `EpochReset` events in order, accounting for every single submitted event (`counters.allEventsAccounted == true`).
- **Conflated UI stream only:** `uiPoseFlow: StateFlow<PublishedPose>` conflates for slow UI consumers without blocking or dropping estimator events.
- **Fail-closed modes:**
  - `FUSED_CAR` — GNSS-seeded + healthy IMU + stable mount/alignment.
  - `SATELLITE_ONLY` — when IMU/health is invalid or mount/alignment is lost and GNSS fixes remain `GOOD`.
  - `PAUSED_UNSAFE` / `RESET_REQUIRED` — on sensor gaps, reboot/boot-epoch change, non-finite inputs, or missing GNSS fix during unsafe IMU state.
  - `authorizesExactManeuver` is strictly `false` whenever position is invalid, uncalibrated, or not `GOOD`.
- **Disabled assistance:** `optionalAssistanceEnabled = false` by default (`ASSISTANCE_DISABLED`), keeping mapping, persistence, and ML inference outside the timing-critical loop.

## Verification Summary

| Scenario | Expected & Observed |
| --- | --- |
| 52-event fused car trace (seed + 50 IMU + fix) | `allEventsAccounted = true`, `consumedImu = 50`, `nhcApplied = 50`, finite poses & bounds, `authorizesExactManeuver = true` only when `GOOD` |
| 200-event burst with 15 ms delayed UI collector | `totalSubmitted = 200`, `allEventsAccounted = true`, zero dropped estimator samples; UI stream conflates safely |
| Foreign session + boot epoch change | Old session rejected (`rejectedStaleSession = 1`), reboot resets to `RESET_REQUIRED` (`poseValid = false`, `positionEnu = null`) |
| `#47` `INVALID_STALLED` + mount loss | Enters `SATELLITE_ONLY`, skips inertial propagation on stalled IMU, accepts fresh GNSS fixes, emits `MOUNT_OR_ALIGNMENT_LOST` |
| Multipath spike, sensor gap, `NaN` IMU | Spike Mahalanobis-rejected, gap & `NaN` reset safely with `poseValid = false` and `authorizesExactManeuver = false` |

## Limitations & Handoff

- Physical on-device trace replay parity against the Python reference harness (`tools/replay/`) remains pending real consented pilot drives (`#19`) and Android hardware.
- Ready for handoff to **`#49`** (trip guidance/rerouting binding), **`#51`** (parked calibration & sensor diagnostics), and **`#53`** (model promotion gate).
