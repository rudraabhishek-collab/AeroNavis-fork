# Android Motion Window & Output Adapter (`android/app/motion/adapter/`)

Deliverables for **Issue `#43` (`[P2 · 47/47] Match Android motion windows and output units to training`)** under Milestone **M4**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Gradle Implementation:** [MotionWindowAdapter.kt](../../src/main/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapter.kt)
- **JUnit Tests:** [MotionWindowAdapterTest.kt](../../src/test/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapterTest.kt)
- **Python Golden Parity Check:** [verify_parity.py](verify_parity.py)

## Golden Parity & Tolerance Summary

| Check | Python Golden (`docs/contracts/motion/golden_vectors.json`) | Android Adapter (`MotionWindowAdapter.kt`) | Tolerance |
|---|---|---|---|
| **Input Window** | `[1, 200, 6]` `VEHICLE_FLU` (`1,200` values) | `FloatArray(1200)` / `ByteArray(1200)` | Exact channel order |
| **Input INT8 (`scale=0.1, zp=0`)** | `[12, 0, 98, 0, 0, 0]` | `[12, 0, 98, 0, 0, 0]` | `0` (exact) |
| **Output INT8 (`scale=0.05, zp=0`)** | `[48, 7]` → `(2.40 m/s, 0.35 m/s)` | `(2.40 m/s, 0.35 m/s)` (`std_mps`) | `<= 0.025 m/s` |
| **Gap at Sample 199 (`> 25 ms`)** | Rejected (`missing_interval_gap`) | `WindowBuildResult.Invalid` + clears buffer | Fail-closed |
| **Late Output (`> 150 ms`)** | N/A | `AdapterOutputResult.Dropped("STALE_OUTPUT")` | Baseline preserved |

## Verification Command

```bash
python3 android/app/motion/adapter/verify_parity.py
```
