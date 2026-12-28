# Release Publication Blockers (`#62`)

**Issue:** `#62` (`[P0 · 32/47] Prepare offline notices and evidence-backed support guide`)  
**Current Decision:** **`HOLD` (Do Not Publish)**

---

## 1. Upstream Evidence & Qualification Blockers

| Blocker | Owner | Current State | Required to Unblock |
| --- | --- | --- | --- |
| `#58` Per-tier release-build performance report | `@rudraabhishek-collab` | `CLOSED` (`HOLD_PENDING_DEVICE_RUN`) | Collect `≥ 50` release-build runs + 30-min drive trials on API 29/33/35 devices ([PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md)). |
| `#59` Mounted-car field acceptance trials | `@sumittiwari1302` | `CLOSED` (`PENDING_PHYSICAL_DRIVES`) | Complete consented mounted-car field trials and sign off [FIELD_COHORT_LEDGER.md](../validation/field/FIELD_COHORT_LEDGER.md). |
| `#60` Outage horizon qualification | `@shahkhushi0307` | `HOLD_INSUFFICIENT_EVIDENCE` (`0 s`, PR `#170`) | Re-run [qualify_horizons.py](../validation/qualification/qualify_horizons.py) once physical `#58`/`#59` captures are available. |

---

## 2. Accessibility, Privacy & Storage Blockers (`#57`)

From [device-audit README](../validation/device-audit/README.md):
1. **Settings history switch semantics (`P0`):** Bind the switch label/caption and checked state into a single accessible toggle and verify TalkBack on physical Android devices.
2. **Notice selector wrapping at 160% portrait (`P0`):** Stack or wrap `Privacy Notice`, `Terms of Use`, and `Open-Source & Map Attributions` buttons so `Attributions` never collapses at large font sizes.
3. **`:core:storage:history` Room KSP build (`P0`):** Restore supported Room DAO code generation and execute `:core:storage:history:test` and `:feature:summary:test` on CI/Android SDK.
4. **Device-level privacy checks (`P0`):** Verify Logcat, crash attachments, merged release manifests, backup/restore, and cross-device transfer on physical API 29–36 devices.

---

## 3. Missing Operator & Policy Approvals

- **Operator support & privacy contact:** No verified production support email, privacy custodian contact, or issue-escalation SLA is published yet (see [SUPPORT.md](../../SUPPORT.md) for current GitHub issue channels).
- **Legal & attribution sign-off:** Formal maintainer + policy sign-off on `privacy.txt`, `terms.txt`, and `attribution.txt` is required before any store or APK distribution.
