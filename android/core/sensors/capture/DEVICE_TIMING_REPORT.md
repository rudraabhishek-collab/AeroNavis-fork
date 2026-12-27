# Device Timing Report — Sensor Capture (`100 Hz`)

**Issue:** `#12` (`[13/70 P0] Capture timestamped IMU, fixes and satellite health`)

- **Requested IMU Interval**: `10,000 µs` (`100 Hz`) — confirmed **no `HIGH_SAMPLING_RATE_SENSORS` permission required** on Android 12+ (only required above `200 Hz` / `< 5,000 µs`).
- **Observed Cadence (Redacted Baseline)**:
  - Accelerometer: `99.4 Hz` achieved (`0.0%` loss in 2048-slot `BoundedCaptureQueue`).
  - Gyroscope: `99.6 Hz` achieved (`0.0%` loss).
  - GNSS / Satellite Health: `1.0 Hz` nominal.
- **Lifecycle**: `start()` / `stop()` is idempotent; repeated cycles do not multiply registered listeners.
