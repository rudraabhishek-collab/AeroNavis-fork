# Consented Car Pilot Manifests & Reconciliation (`datasets/manifests/pilot/`)

Partial scaffolding for **Issue `#19` (`[17/70 P0] Collect and inspect a consented car pilot`)** under Milestone **M2**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@sumittiwari1302`
- **Status:** **Partial (Tooling & Templates Ready)** — Full completion requires `#13`, `#16`, and physical ~10-hour consented pilot collection with independent RTK/INS reference equipment.

## Contents

1. [PILOT_INVENTORY_TEMPLATE.md](PILOT_INVENTORY_TEMPLATE.md) — Redacted drive inventory, quality report, exclusion categories, and cohort pre-registration template.
2. [reconcile_pilot.py](reconcile_pilot.py) — Deterministic reconciliation of collected vs. accepted/excluded durations (no double counting), independent-reference certification check, shortfall reporting, and sample-size estimation.
3. [test_reconcile_pilot.py](test_reconcile_pilot.py) — Unit tests verifying reconciliation, missing-reference blocking, shortfall reporting, and cohort sizing.

## Verification Command

```bash
python3 -m unittest discover -s datasets/manifests/pilot -v
```
