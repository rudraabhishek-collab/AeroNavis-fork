# Thermal Limits & Stalled Sensor Health Monitor (#47)

FR-007 · NFR-004 · AN-062 · M4

Implements `com.aeronavis.core.sensors.health` inside `:core:sensors`:
- [HealthModels.kt](../src/main/kotlin/com/aeronavis/core/sensors/health/HealthModels.kt) — `ThermalLevel` (with explicit `UNAVAILABLE`), `TrackingValidity`, `HealthReason`, `SensorHealthPolicy`, `HealthInputSnapshot`, and redacted `HealthEvent`.
- [SensorHealthMonitor.kt](../src/main/kotlin/com/aeronavis/core/sensors/health/SensorHealthMonitor.kt) — Non-blocking `CadenceTracker` (timestamps only) and `SensorHealthMonitor` state machine with separate rendering & tracking flags, sustained cooling hysteresis (`5 s`), sustained recovery (`2 s`) + fresh sample count (`10`) + alignment check, and bounded redacted transition log (200 entries).
- [AndroidThermalAdapter.kt](../src/main/kotlin/com/aeronavis/core/sensors/health/AndroidThermalAdapter.kt) — Thin Android API 29+ wrapper over `PowerManager` thermal status listeners.
- [SensorHealthMonitorTest.kt](../src/test/kotlin/com/aeronavis/core/sensors/health/SensorHealthMonitorTest.kt) — Deterministic transition tests covering every acceptance criterion.

## Policy Thresholds & State Matrix

| Condition | Target FPS | `renderingDegraded` | `optionalInferenceSuspended` | `trackingValidity` | `trackingInvalid` |
| --- | ---: | :---: | :---: | --- | :---: |
| Healthy (`NONE`/`LIGHT`, 100 Hz, aligned) | `60` | `false` | `false` | `VALID` | `false` |
| `MODERATE` heat, healthy timing | `30` | `true` | `false` | `VALID` | `false` |
| `SEVERE` heat, healthy timing | `15` | `true` | `true` | `VALID` | `false` |
| `CRITICAL` / `EMERGENCY` / `SHUTDOWN` | `15` | `true` | `true` | `INVALID_THERMAL` | `true` |
| Accel/gyro age `> 100 ms` or rate `< 50 Hz` | by heat | by heat | `true` | `INVALID_STALLED` | `true` |
| Capture or timeline overflow delta `> 0` | by heat | by heat | `true` | `INVALID_OVERFLOW` | `true` |
| Cooling `< 5 s` below prior thermal level | held | `true` | `true` | by timing/recovery | by timing |
| Post-fault healthy `< 2 s`, `< 10` fresh, or unaligned | by heat | by heat | `true` | `RECOVERING` | `true` |
| `ThermalLevel.UNAVAILABLE` | held / `60` | held / `false` | held / `false` | explicit `THERMAL_UNAVAILABLE` | by timing |

## Redacted Transition Log Format (No Raw Motion Samples)

Example status transitions emitted by `HealthEvent.toRedactedLogLine()` (timestamps, flags, counters, and reason codes only — zero IMU values or coordinates):

```text
t_ns=10000000000 thermal=NONE fps=60 render_degraded=false ml_suspended=false tracking=VALID invalid=false cap_drop_d=0 tl_drop_d=0 tl_gap_d=0 reasons=[NONE]
t_ns=11000000000 thermal=SEVERE fps=15 render_degraded=true ml_suspended=true tracking=VALID invalid=false cap_drop_d=0 tl_drop_d=0 tl_gap_d=0 reasons=[THERMAL_SEVERE_OR_HIGHER]
t_ns=12000000000 thermal=SEVERE fps=15 render_degraded=true ml_suspended=true tracking=INVALID_STALLED invalid=true cap_drop_d=0 tl_drop_d=0 tl_gap_d=0 reasons=[GYRO_STALLED,THERMAL_SEVERE_OR_HIGHER]
t_ns=13000000000 thermal=NONE fps=15 render_degraded=true ml_suspended=true tracking=RECOVERING invalid=true cap_drop_d=0 tl_drop_d=0 tl_gap_d=0 reasons=[AWAITING_FRESH_HEALTH_CHECKS,COOLING_HYSTERESIS,THERMAL_SEVERE_OR_HIGHER]
t_ns=20000000000 thermal=LIGHT fps=60 render_degraded=false ml_suspended=false tracking=VALID invalid=false cap_drop_d=0 tl_drop_d=0 tl_gap_d=0 reasons=[NONE]
```

## Handoff to #48

For `#48` (connecting Android sensor events to ordered fusion):
1. Record incoming measurement timestamps into `CadenceTracker` instances outside blocking capture callbacks.
2. Read `BoundedCaptureQueue.droppedOverflowCount`, `TimelineCounters.overflowCount`, `TimelineCounters.gapCount`, and `AndroidThermalAdapter.currentLevel()` on a health ticker.
3. Evaluate `SensorHealthMonitor.evaluate(snapshot)` and route the emitted typed `HealthEvent` to the renderer (`targetRenderFps`, `renderingDegraded`), optional ML runtime (`optionalInferenceSuspended`), and estimator (`trackingInvalid`).

## Limitations

- The Android SDK is unavailable on this host, so physical device thermal throttling captures (`PowerManager.OnThermalStatusChangedListener`) and `:core:sensors:lintDebug` remain to be verified by GitHub Actions `Android/debug` CI and physical device testing.
- `HealthModels.kt`, `SensorHealthMonitor.kt`, and `SensorHealthMonitorTest.kt` have zero Android imports and are tested on the JVM directly.
