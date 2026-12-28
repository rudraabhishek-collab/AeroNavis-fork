# Sealed Holdout Eligibility Report & Exclusion Ledger

> **Status:** `SEALED_TOOLING_READY / PENDING_PILOT_COLLECTION` — No real held-out drives have been unsealed or scored. All counts below reflect the pre-collection baseline; synthetic fixture verification is automated in [test_seal_holdout.py](test_seal_holdout.py).

## 1. Cohort Reconciliation by Condition

| Condition | Registered Minimum ($N$) | Eligible Drives | Excluded (`UNSCORED`) | Status |
|---|---:|---:|---:|---|
| `urban` | 5 | 0 | 0 | `UNDERPOWERED (Pending collection)` |
| `arterial` | 5 | 0 | 0 | `UNDERPOWERED (Pending collection)` |
| `highway` | 5 | 0 | 0 | `UNDERPOWERED (Pending collection)` |
| `tunnel` | 5 | 0 | 0 | `UNDERPOWERED (Pending collection)` |

## 2. Exclusion Ledger Rules

Any held-out drive failing any gate below is moved to `exclusion_ledger` and **cannot** support an accuracy claim:
- `LEAKAGE_REJECTED`: Shares `drive_id`, `content_hash`, `driver_group`, `route_group`, or `device_id` with `train` or `calibration`.
- `UNSCORED_NO_VERIFIED_REFERENCE`: Missing independent RTK/INS reference or (for tunnels) missing surveyed control-point verification.
- `CLOCK_RESIDUAL_EXCEEDED`: Timestamp alignment residual exceeds `max_clock_residual_ms`.
- `UNDERPOWERED_COHORT`: Eligible trip count `< 5` for the condition (denies release claim).
