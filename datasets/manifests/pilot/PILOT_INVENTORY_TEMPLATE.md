# Redacted Car Pilot Inventory & Quality Report (Template)

> **Status:** `PENDING_COLLECTION` — No physical pilot drives have been collected yet (blocked on `#13` and `#16`). Do **not** commit raw drives, coordinates, or participant identities.

## 1. Pre-Collection Sign-Off

| Check | Requirement | Owner | Status |
|---|---|---|---|
| **Passenger Operator** | Approved passenger operator; driver never touches phone | `@sumittiwari1302` | `[ ]` |
| **Rigid Mount** | Dashboard/windshield mount, zero swivel/flex | `@rudraabhishek-collab` | `[ ]` |
| **Reference Truth** | Independent RTK-GNSS/INS + lever-arm offset measured (`#7`) | `@sumittiwari1302` | `[ ]` |
| **Consent & Custody** | Blank checklist signed offline; `retention_expiry_utc` set (`#2`) | `@shahkhushi0307` | `[ ]` |
| **Target Pilot Scope** | Bounded ~10 hours (`36,000 s`) across urban, arterial, highway, tunnel/flyover | Team | `[ ]` |

## 2. Redacted Drive Inventory (Fill After Collection)

| `drive_id` | `driver_group` | `route_group` | `device_tier` | Collected (s) | Accepted (s) | Excluded (s) | Exclusion Category | Independent Ref? | Certifiable? |
|---|---|---|---|---:|---:|---:|---|---|---|
| *(none yet)* | — | — | — | 0 | 0 | 0 | — | — | — |

## 3. Duration Reconciliation & Coverage Summary

- **Target Pilot Duration:** `36,000 s` (`10.00 h`)
- **Total Collected:** `0 s` (`PENDING`)
- **Usable (Accepted + Independent Reference):** `0 s` (`PENDING`)
- **Shortfall vs. Target:** `36,000 s` (`10.00 h` remaining)

## 4. Pilot Variance & Pre-Registered Evaluation Cohort Size

Compute from pilot outage error variance $\sigma^2$ before opening the held-out test set:

$$N \ge \max\!\left(5,\ \left\lceil \left(\frac{z_{\alpha/2} \cdot \sigma}{E}\right)^2 \right\rceil\right)$$

- **Selected Confidence / Margin ($z_{\alpha/2}$, $E$):** *Record before unblinding holdout*
- **Estimated Required Independent Trips ($N$):** *Pending pilot collection*
