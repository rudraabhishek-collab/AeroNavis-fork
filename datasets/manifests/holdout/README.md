# Sealed Independent Evaluation Cohorts (`datasets/manifests/holdout/`)

Deliverables for **Issue `#36` (`[43/70 P1] Seal independent evaluation cohorts and audit reference quality`)** under Milestone **M3**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@sumittiwari1302`
- **Requirements:** `FR-008`, `AN-061`, `M3`
- **Related:** [ml/src/data/splits/README.md](../../../ml/src/data/splits/README.md) · [docs/field/FIELD_TRIAL_PROTOCOL.md](../../../docs/field/FIELD_TRIAL_PROTOCOL.md) · [datasets/manifests/pilot/README.md](../pilot/README.md)

## 1. Holdout Authorization & Access Policy

1. **No tuning on held-out drives**: Model hyperparameters, ES-EKF noise tuning, and confidence inflation factors must be frozen *before* opening `sealed_test`.
2. **Operator authorization**: Only the designated evaluation operator (`@shahkhushi0307`) with peer verification (`@sumittiwari1302`) may unseal the local private evaluation inventory for `#53` / `#59`.
3. **Zero PII in Git**: Identifiable raw drives, coordinates, and access paths remain strictly outside the repository.

## 2. Verification Command

```bash
python3 -m unittest discover -s datasets/manifests/holdout -v
```
