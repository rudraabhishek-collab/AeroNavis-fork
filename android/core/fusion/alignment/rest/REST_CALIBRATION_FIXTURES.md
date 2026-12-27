# Rest Calibration Variance Criteria & Fixtures

**Issue:** `#17` (`[19/70 P1] Estimate stationary alignment and gyro bias`)

| Fixture | Parked Confirmed | Duration / Samples | Expected Status | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Tilted Stationary (30° roll)** | `true` | `5.0 s / 501` | `SUCCESS` | Recovers `gUnit`, `gyroBias`, `yawResolved = false` |
| **Mid-Window Bump** | `true` | `5.0 s / 501` | `REJECTED_MOTION_VARIANCE` | `accelVar > 0.05 (m/s²)²` |
| **Quiet Constant-Speed** | `false` | `5.0 s / 501` | `REJECTED_NOT_PARKED` | Never infers parked from low variance alone |
| **Incomplete Window** | `true` | `2.0 s / 200` | `REJECTED_INCOMPLETE_WINDOW` | `< 5.0 s` or `< 400` samples |
