# Leakage-Free Drive Partitioning & Holdout Policy (`ml/src/data/splits/`)

Deliverables for **Issue `#21` (`[20/70 P0] Partition drives before generating sequences`)** under Milestone **M2**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-008`, `AN-021`, `M2`
- **Related:** [docs/RESEARCH_FEASIBILITY_RISKS.md](../../../../docs/RESEARCH_FEASIBILITY_RISKS.md) · [datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md](../../../../datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md)

## 1. Partitioning Guarantees

1. **Pre-window grouping**: Drives are linked into connected components across `driver_group`, `route_group`, `device_id`, `lineage_id`, and `content_hash` *before* any sliding windows are generated.
2. **Duplicate clip detection**: Duplicate content hashes or shared lineage IDs (even under renamed filenames) are detected and prevented from crossing split boundaries.
3. **Fail-closed independence**: If fewer than 3 independent connected components exist (`train`, `calibration`, `sealed_test`), `InsufficientIndependenceError` is raised rather than silently weakening separation.

## 2. Holdout Access Policy

- **`train`**: Used for model fitting and feature normalization statistics.
- **`calibration`**: Used for ES-EKF noise tuning, uncertainty bound calibration, and hyperparameter selection.
- **`sealed_test`**: Strictly **sealed** until model/filter parameters are frozen. Never tune thresholds, normalization stats, or architecture on `sealed_test`.

## 3. Verification Command

```bash
python3 -m unittest discover -s ml/tests/splits -v
```
