# LiteRT Float32 & INT8 Export (`ml/scripts/export/`)

Deliverables for **Issue `#40` (`[P2 · 44/47] Export and compare float and INT8 LiteRT models`)** under Milestone **M4**.

- **Owner:** `@rudraabhishek-collab` · **Reviewer:** `@shahkhushi0307`
- **Requirements:** `FR-008`, `NFR-002`, `AN-038`, `M4`
- **Contract:** [PREPROCESSING_AND_MODEL_CONTRACT.md](../../../docs/contracts/motion/PREPROCESSING_AND_MODEL_CONTRACT.md) (`schema_version = 1.0.0`, `preprocessing_version = 1.0.0`)
- **Config (pre-declared tolerances & op allowlist):** [ml/configs/export_litert_v1.json](../../configs/export_litert_v1.json)
- **Measured results:** [EXPORT_COMPARISON_REPORT.md](EXPORT_COMPARISON_REPORT.md)

## Artifacts Policy

Binary `.tflite` artifacts and generated outputs are written to gitignored `ml/outputs/export/` and are **never committed to Git**. Share approved artifacts only via the agreed private location after passing all gates and `#53` review.

## Reproduce Export & Real LiteRT Verification

Use Python 3.12 with `tensorflow==2.22.1`, `ai-edge-litert==2.5.0`, and `numpy`:

```sh
python ml/scripts/export/export_litert.py \
  --config ml/configs/export_litert_v1.json \
  --output-dir ml/outputs/export
```

This deterministically:
1. Replays synthetic head training with seed 42 and checks agreement with `ml/configs/synthetic_head_issue39.json` (relative tolerance 1e-12, absolute tolerance 1e-14 for floating-point reduction differences). Exports the reference head only after verifying its exact little-endian float64 weight and bias SHA-256 (`18a619f1dd57199898db872a4edc480ecd7381a4ca8be7303f6f6b7a7a19ec0b`).
2. Builds disjoint synthetic `train`, `calibration`, and `sealed_test` splits (`verify_no_holdout_leakage()` blocks `sealed_test`; normalization and INT8 representative calibration use `train` windows only).
3. Exports `tcn_speed_change_v1_float32.tflite` first (`TFLITE_BUILTINS`), then `tcn_speed_change_v1_int8.tflite` (`TFLITE_BUILTINS_INT8`, INT8 input/output) calibrated strictly on `train` windows.
4. Loads both artifacts in `ai_edge_litert.interpreter.Interpreter`:
   - Extracts true graph operators using `OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES` (excluding runtime-inserted default XNNPACK delegate wrapper nodes).
   - Evaluates source float64, LiteRT float32, and LiteRT INT8 on identical validation windows plus the `#5` contract golden window.
   - Emits sidecar compatibility manifests (`*.manifest.json`) and `comparison_report.json`.
5. Applies fail-closed compatibility and pre-declared tolerance gates (`validate_compatibility_manifest`, `evaluate_numerical_comparison`, `decide_promotion`).

## Portable Unit & Rejection Tests (No TensorFlow Required)

```sh
python3 -m unittest discover -s ml/tests/export -v
```

When run inside an environment containing `tensorflow` and `ai_edge_litert`, the test suite also executes `test_end_to_end_real_litert_export_and_gate`.
