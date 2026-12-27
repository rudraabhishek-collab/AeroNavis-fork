# Reference Equipment & Field Trial Protocol

**Version:** `1.0.0`  
**Issue:** `#7` (`[06/70 P0] Set reference equipment and field trial protocol`)  
**Requirements:** `FR-007`, `SM-1`, `SM-2`, `SM-3`, `AN-007`, `M0`  
**Scope:** Car MVP qualification only. No live driving, raw collection, store publication, or unverified performance promises.

---

## 1. Equipment Checklist & Roles

| Item | Specification / Requirement | Sign-Off |
| :--- | :--- | :--- |
| **Pilot Phone(s)** | Android 10+ (API 29+), 100 Hz Accel/Gyro, `GnssMeasurement` | `[ ]` |
| **Mount** | Rigid dashboard/windshield mount (zero swivel/flex during drive) | `[ ]` |
| **Reference Truth** | Independent RTK-GNSS/INS or surveyed ground-control markers. **A second consumer phone alone CANNOT qualify an outage.** | `[ ]` |
| **Lever-Arm Offset** | Measured 3D offset ($\Delta x, \Delta y, \Delta z$ in cm) from reference antenna to phone IMU | `[ ]` |
| **Clock Alignment** | `elapsedRealtimeNanos()` aligned to reference PPS/UTC at trip start & end | `[ ]` |
| **Operator Role** | **Passenger operator only.** Driver MUST NOT touch or view the phone while moving. | `[ ]` |

---

## 2. Test Conditions, Outage Policy & Sample Size

- **Speed Bands**: Urban (`15–40 km/h`), Arterial (`40–70 km/h`), Highway (`70–90 km/h`).
- **Predefined Outage Lengths**: `30 s`, `60 s`, `120 s` (both real tunnels and software-masked GNSS).
- **Paired Network Conditions**: Airplane Mode (offline-first baseline) vs. Cellular enabled.
- **Reference-Gap Treatment**: Any interval where reference truth drops out (`accuracy > 0.5 m` or fix lost) MUST be flagged as **`UNSCORED`** and excluded from RMSE/drift metrics.
- **Minimum Sample Policy**: Independent trip count $N$ is determined from pilot variance $\sigma^2$ using $N \ge \left(\frac{z_{\alpha/2} \cdot \sigma}{E}\right)^2$ (minimum 5 independent trips per scenario before final freeze).
- **Safety Rule**: Unsafe maneuvers or high-speed distractions are removed or moved to a controlled closed course.

---

## 3. Calibration vs. Holdout & Release Thresholds

- **Split Freeze**: Calibration trips (for ES-EKF noise tuning & TCN training) are strictly separated by **trip ID and date** from Holdout acceptance trips before final testing.
- **Proposed Release Thresholds (Unverified Targets)**:
  - `SM-1`: GNSS recovery handover discontinuity `< 2.0 m`.
  - `SM-2`: 60-second outage drift `< 5%` of distance traveled.
  - `SM-3`: Zero crashes across 30-minute continuous offline sessions.

### Two-Wheeler Prerequisites (Excluded from Car Qualification)
Any future motorcycle/scooter study requires separate: (1) lean-angle-aware dynamics (apparent gravity compensation), (2) handlebar high-frequency vibration isolation, and (3) dedicated two-wheeler reference truth.

---

## 4. Mock 60-Second Tunnel Dropout Example

- **Scenario**: 60s tunnel (`t = 120s..180s`). Reference RTK-GNSS drops out during `t = 140s..155s`.
- **Expected Result**: Metrics report `t = 120s..140s` and `t = 155s..180s` as scored, and explicitly report `t = 140s..155s` (`15s`) as **`UNSCORED (Reference Dropout)`**.

---

## 5. Blank Run Sheet & Approval Decision

| Field | Entry |
| :--- | :--- |
| **Trip ID / Date** | `____________________` |
| **Pilot Phone / OS** | `____________________` |
| **Reference Equipment** | `____________________` |
| **Passenger Operator** | `____________________` |
| **Outage Intervals (s)** | `____________________` |
| **Unscored Reference Gaps (s)** | `____________________` |

**Decision**: `[ ] APPROVE FOR PILOT` / `[ ] HOLD (List Equipment Gaps: ____________________)`
