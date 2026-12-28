# Bounded Car-Model Comparison Report (`#39`)

**Issue:** `#39` (`[P2 · 43/47] Train and compare bounded car-model candidates`)  
**Configuration:** [ml/configs/car_experiment_ledger_v1.json](../../configs/car_experiment_ledger_v1.json) · [ml/configs/tcn_speed_change_v1.json](../../configs/tcn_speed_change_v1.json)  
**Runner:** [run_ledger.py](run_ledger.py)

---

## 1. Decision Summary: **Baseline Preserved (`baseline_esekf_only`)**

No learned model candidate (`tcn_speed_change_v1` or `learned_nhc_weighting_v1`) is promoted at this stage:
- **Reason:** Consented real car pilot drives (`#19`) are still pending physical collection, and per [docs/RESEARCH_FEASIBILITY_RISKS.md](../../../docs/RESEARCH_FEASIBILITY_RISKS.md), synthetic data cannot certify real-world car accuracy.
- **Preserved Fallback:** The non-learned 15-DOF ES-EKF + gated Car NHC (`#28`, `#30`, `#34`) remains the active baseline.

## 2. Candidate Set & Stopping Conditions

| Candidate | Scope | Status |
|---|---|---|
| `baseline_esekf_only` | Non-learned 15-DOF ES-EKF + gated Car NHC (`#28`, `#30`) | **Selected (Default)** |
| `tcn_speed_change_v1` | Causal `[B, 200, 6]` TCN (`#38`, `5,922` params) | **Verified Reproducible (Synthetic Only)** — held pending pilot drives |
| `learned_nhc_weighting_v1` | Learned NHC noise weighting | **Deferred** — held pending pilot drives |

- **Tuning Budget:** `max_trials = 4`, `seed = 42`.
- **Holdout Isolation:** `sealed_test` strictly blocked by `verify_no_holdout_leakage()`.

## 3. Reproducible Synthetic Ledger Output

Running `run_synthetic_experiment_ledger(seed=42, max_trials=4)` deterministically reproduces:
- `trials_executed`: `2`
- `selected_candidate`: `"baseline_esekf_only"`
- `real_drive_status`: `"PENDING_PILOT_COLLECTION"`
- Identical `checkpoint_sha256` and `synthetic_val_loss` across repeated runs with `seed = 42` (verified in [test_car_experiments.py](../../tests/car_experiments/test_car_experiments.py)).
