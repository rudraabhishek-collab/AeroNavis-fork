# Bounded Car-Model Experiments (`ml/scripts/car-experiments/`)

Partial scaffolding for **Issue `#39` (`[P2 · 43/47] Train and compare bounded car-model candidates`)** under Milestone **M4**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Status:** **Partial (Reproducibility Runner & Ledger Ready)** — Full training/comparison on real pilot drives awaits `#38` merge (PR `#115`) and consented pilot collection (`#19`).

## 1. Run Ledger & Artifact Policy

- **Config:** [ml/configs/car_experiment_ledger_v1.json](../../configs/car_experiment_ledger_v1.json)
- **Holdout Isolation:** `sealed_test` drives are strictly blocked by `verify_no_holdout_leakage()`.
- **Baseline Preservation:** If no candidate beats `baseline_esekf_only` across device/route calibration masks within the tuning budget, the selector preserves a **baseline-only** result.
- **Private Artifacts:** Large `.pt`/`.tflite` checkpoints and raw drives stay in private storage; only redacted metrics and SHA-256 digests are recorded in Git.

## 2. Verification Command

```bash
python3 -m unittest discover -s ml/tests/car_experiments -v
```
