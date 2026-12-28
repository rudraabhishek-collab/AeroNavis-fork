# Offline Routing Candidate Evaluation (`tools/routing-evaluation/`)

Deliverables for **Issue `#14` (`[10/70 P0] Benchmark offline routing candidates on Android`)** under Milestone **M1**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-005`, `NFR-003`, `NFR-006`, `AN-014`, `M1`
- **Related:** [docs/TECH_STACK_DECISION_MATRIX.md](../../docs/TECH_STACK_DECISION_MATRIX.md) · [docs/coverage/RIGHTS.md](../../docs/coverage/RIGHTS.md) · [docs/contracts/trip/README.md](../../docs/contracts/trip/README.md)

## Decision Status: `HOLD` (Pending Physical Device Benchmark)

Per [docs/TECH_STACK_DECISION_MATRIX.md](../../docs/TECH_STACK_DECISION_MATRIX.md) and Issue `#14`, neither GraphHopper nor Valhalla has been benchmarked on a physical lowest-supported Android device (API 29) with a real regional extract yet. **Pack generation (`#23`) remains on HOLD until the smallest device experiment in [ROUTING_BENCHMARK_MATRIX.md](ROUTING_BENCHMARK_MATRIX.md) completes.**

## Contents

1. [ROUTING_BENCHMARK_MATRIX.md](ROUTING_BENCHMARK_MATRIX.md) — Candidate comparison (GraphHopper reader vs. Valhalla native), license/ABI/memory trade-offs, blockers, and physical device benchmark protocol.
2. [evaluate_routing.py](evaluate_routing.py) — Deterministic turn-restricted car-graph evaluator verifying one-way streets, forbidden turns, roundabouts, disconnected roads, cancellation, and cold offline restart.
3. [test_routing_evaluation.py](test_routing_evaluation.py) — Unit tests validating `docs/coverage/cases.json` and Issue `#14` acceptance criteria.

## Verification Command

```bash
python3 -m unittest discover -s tools/routing-evaluation -v
```
