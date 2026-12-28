# Model Promotion Decision Table (`#53` → `#54`)

**Issue:** `#53` (`[P0 · 23/47] Decide model promotion on unseen drives`)  
**Handoff:** `#54` (`Apply the per-device model decision to guidance`)  
**Requirements:** `FR-008`, `NFR-002`, `SM-1`, `SM-2`, `SM-3`, `M5`  
**Evaluator:** [promotion_gate.py](promotion_gate.py) · [test_promotion_gate.py](../../../tests/evaluation/test_promotion_gate.py)

---

## 1. Current Promotion Decision: **Baseline-Only (`OMIT_BASELINE_ONLY`)**

Until consented unseen car pilot drives (`#19` / `#36` / `#59`) are collected and evaluated on the sealed holdout split, **all optional TCN candidates remain omitted (`OMIT_BASELINE_ONLY`)** and `#54` must run **non-learned baseline ES-EKF + Car NHC (`baseline_esekf_only`)** across all devices.

| Model Artifact | Device Tier | Condition | Paired p95 95% CI | Bound Coverage | False Turns | CPU p95 (ms) | Decision for `#54` |
|---|---|---|---|---|---|---|---|
| `baseline_esekf_only` | `entry` / `mid` / `high` | All | Reference | Reference | `0` | N/A | **ACTIVE BASELINE** |
| `tcn_speed_change_v1` (`float32`) | `entry` / `mid` / `high` | `urban` / `arterial` / `highway` / `tunnel` | *Pending pilot holdout* | *Pending* | *Pending* | *Pending (`<= 15 ms` gate)* | **`OMIT_BASELINE_ONLY`** |
| `tcn_speed_change_v1` (`int8`) | `entry` / `mid` / `high` | `urban` / `arterial` / `highway` / `tunnel` | *Pending pilot holdout* | *Pending* | *Pending* | *Pending (`<= 15 ms` gate)* | **`OMIT_BASELINE_ONLY`** |

## 2. Reproducible Promotion Gate Rules (`evaluate_promotion_gate`)

A candidate is promoted (`PROMOTE`) **only if all** conditions hold:
1. `holdout_certifiable == True` and `len(trips) >= 5` independent unseen trips.
2. Trip-clustered bootstrap 95% CI lower bound for `(baseline_p95_m - candidate_p95_m)` is strictly `> 0.0 m`.
3. Empirical 95% bound coverage `>= baseline_coverage` and `>= 0.95`.
4. `candidate_false_turns == 0` and `candidate_availability >= baseline_availability`.
5. On-device `p95_cpu_latency_ms <= 15.0 ms` (`NFR-002`).

## 3. Referenced Artifact Specs

- Model config: [ml/configs/tcn_speed_change_v1.json](../../../configs/tcn_speed_change_v1.json)
- Export & quantization manifest spec: [ml/configs/export_litert_v1.json](../../../configs/export_litert_v1.json)
- Sealed holdout report: [datasets/manifests/holdout/SEALED_HOLDOUT_REPORT.md](../../../../datasets/manifests/holdout/SEALED_HOLDOUT_REPORT.md)

## 4. Verification Command

```bash
python3 -m unittest discover -s ml/tests/evaluation -v
```
