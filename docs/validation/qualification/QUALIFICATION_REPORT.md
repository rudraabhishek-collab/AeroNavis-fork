# Outage Horizon Qualification & Release Limits (`#60`)

**Issue:** `#60` (`[P0 · 30/47] Qualify outage horizons and release limits`)  
**Owner:** `@shahkhushi0307` · **Reviewer:** `@rudraabhishek-collab`  
**Schema Version:** `1.0.0`  
**Overall Qualification Decision:** **`HOLD` (`0 s` qualified across all tiers — `#58` and `#59` closed with pending physical device/field drives)**

> [!IMPORTANT]
> Both `#58` ([PERFORMANCE_EVALUATION_REPORT.md](../performance/PERFORMANCE_EVALUATION_REPORT.md), `HOLD_PENDING_DEVICE_RUN`) and `#59` ([FIELD_COHORT_LEDGER.md](../field/FIELD_COHORT_LEDGER.md), `PENDING_PHYSICAL_DRIVES`) are now closed with zero physical Android release-build captures or mounted-car field trials. Per `#60` acceptance rules, insufficient physical evidence sets the qualified estimate horizon to **`0 s`** for every tier and condition (`HOLD`).

---

## 1. Versioned Eligibility Table

Machine-readable table: [eligibility_table.json](eligibility_table.json)

| Device Tier | Conditions | Independent Trips | Samples | Max Qualified Horizon (s) | Status |
| --- | --- | ---: | ---: | ---: | --- |
| `api29_entry_tier` | `open_sky`, `urban_tunnel`, `urban_fork` | `0` | `0` | **`0`** | `HOLD_INSUFFICIENT_EVIDENCE` |
| `mid_tier_android` | `open_sky`, `urban_tunnel`, `urban_fork` | `0` | `0` | **`0`** | `HOLD_INSUFFICIENT_EVIDENCE` |
| `flagship_android` | `open_sky`, `urban_tunnel`, `urban_fork` | `0` | `0` | **`0`** | `HOLD_INSUFFICIENT_EVIDENCE` |

---

## 2. Calculation Methods & Acceptance Rules

Implemented in [qualify_horizons.py](qualify_horizons.py):

1. **Per-sample error metrics:**
   - **Pre-animation recovery discontinuity:** $\lVert \hat{p}_{\text{pre-anim}} - p_{\text{post-recovery}} \rVert_2$
   - **Drift vector:** $(\hat{e} - e_{\text{truth}}, \hat{n} - n_{\text{truth}})$
   - **Endpoint error:** $\lVert (\Delta e, \Delta n) \rVert_2$
   - **Along-track & cross-track errors:** Projection onto unit heading vector $(\sin \psi, \cos \psi)$ and its orthogonal normal.
2. **Grouping:** Independent `trip_id`, `device_tier`, `condition`, and `mask_duration_s`.
3. **Accuracy thresholds:**
   - **Routine recovery (`0 s`):** `p95 < 2.0 m`
   - **Outage (`60 s`, `travel_m >= 100 m`):** `p95 < min(0.05 * route_length_m, 20.0 m)`
   - **Short or stationary (`travel_m < 100 m` or stationary):** `p95 < 5.0 m`
4. **Trip-level bootstrap confidence limits & denominators:**
   - Bootstrap resampling is performed strictly by independent `trip_id` (5th percentile of trip-mean rates for the **95% lower confidence bound**).
   - **Pauses and missing estimates are included in denominators** for both containment and availability.
   - **SM-1 / SM-2 / SM-3 targets:** `≥ 95%` containment lower bound, `≥ 95%` healthy availability, `≥ 90%` early-outage availability.
5. **Fail-closed horizon extension:**
   - All shorter durations must pass before extending to a longer horizon.
   - Any wrong instruction during ambiguity or insufficient evidence sets the qualified horizon to `0 s`.

---

## 3. SM-1 through SM-3 Decision Report

| Gate | Target | Observed | Decision |
| --- | --- | --- | --- |
| **SM-1** (Routine recovery & healthy availability) | `p95 < 2.0 m`, healthy availability `≥ 95%` | `0` physical field trips (`#59` pending) | `HOLD` |
| **SM-2** (Early-outage availability & containment) | `≥ 90%` early-outage availability, `≥ 95%` containment LB | `0` physical field trips (`#59` pending) | `HOLD` |
| **SM-3** (Horizon accuracy & ambiguity safety) | `p95 < min(5%, 20 m)` at 60 s, `0` wrong instructions | `0` physical field trips (`#58`/`#59` pending) | `HOLD` |

---

## 4. Verification & Reproducible Evidence

Verified in [test_qualify_horizons.py](test_qualify_horizons.py):
- **300 m route case:** `5%` relative limit = `15.0 m` at `60 s`; a `16.0 m` p95 fails (`P95_EXCEEDS_LIMIT`) even though `< 20.0 m`.
- **Ambiguity safety:** Any wrong instruction during ambiguity forces the qualified horizon to `0 s`.
- **Shorter-interval prerequisite:** A failing `30 s` interval blocks extending to `60 s` even if `60 s` passes.
- **Denominators:** Pauses and missing estimates are counted in availability/containment denominators.
- **Insufficient evidence:** Sets `0 s` (`INSUFFICIENT_TRIPS`).
