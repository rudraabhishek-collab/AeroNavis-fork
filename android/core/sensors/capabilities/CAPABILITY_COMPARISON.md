# Capability Comparison: Physical Device vs. Missing-Hardware Fixtures

**Issue:** `#9` (`[12/70 P1] Report observed GNSS and inertial capabilities`)

| Scenario | Accel | Gyro | Pressure | GNSS | IRNSS Observed / Used | Eligibility | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Full Physical Device (Redacted)** | `OBSERVED` | `OBSERVED` | `OBSERVED` | `OBSERVED` | `4 / 3` (`OBSERVED`) | `MOUNTED_INERTIAL_ELIGIBLE` | Full Car MVP dead-reckoning eligible |
| **Missing Gyro Fixture** | `OBSERVED` | `UNAVAILABLE` | `UNAVAILABLE` | `OBSERVED` | `0 / 0` (`OBSERVED`) | `SATELLITE_ONLY` | Inertial assistance disabled; satellite guidance stays active |
| **No Satellite Callback** | `OBSERVED` | `OBSERVED` | `UNAVAILABLE` | `UNKNOWN` | `UNKNOWN` | `MANUAL_PLANNING` | Distinct from `UNAVAILABLE` (hardware absent) |
