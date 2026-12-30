# Release Publication Blockers (`#62`)

**Issue:** `#62` (`[P0 · 32/47] Prepare offline notices and evidence-backed support guide`)  
**Current Decision:** **`HOLD` (Do Not Publish)**

---

## Release build boundary

The launch screen in `android/app/src/main/kotlin/org/aeronavis/app/MainActivity.kt` exposes history and privacy in release. Offline map installation and route preview are debug-only. `PilotCatalog` pins two synthetic packs and `PilotGraph` derives junctions from diagram labels. Neither is eligible for use on roads.

Before enabling navigation in release, supply an approved pack with licensed, surveyed geometry, directed access and turn data, local search, offline rendering resources and attribution. Configure the production verification key and test the exact release package with download interruption, rollback, network loss, ambiguous roads, rerouting, arrival and process restart. Keep the demo verifier out of that build.

The unsigned APK content check does not verify a release signer. The release owner must sign the candidate using the approved signing service, verify the expected signer and APK digest, and retain that exact build for the trials below. Keep the zero-second outage horizon and baseline-only ML policy until evidence supports a different decision. Optional provider voice also requires independent privacy and service qualification before inclusion.

## 1. Upstream Evidence & Qualification Blockers

| Blocker | Owner | Current State | Required to Unblock |
| --- | --- | --- | --- |
| `#58` Per-tier release-build performance report | `@rudraabhishek-collab` | `CLOSED` (`HOLD_PENDING_DEVICE_RUN`) | Collect `≥ 50` release-build runs + 30-min drive trials on API 29/33/35 devices ([PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md)). |
| `#59` Mounted-car field acceptance trials | `@sumittiwari1302` | `CLOSED` (`PENDING_PHYSICAL_DRIVES`) | Complete consented mounted-car field trials and sign off [FIELD_COHORT_LEDGER.md](../validation/field/FIELD_COHORT_LEDGER.md). |
| `#60` Outage horizon qualification | `@shahkhushi0307` | `HOLD_INSUFFICIENT_EVIDENCE` (`0 s`, PR `#170`) | Re-run [qualify_horizons.py](../validation/qualification/qualify_horizons.py) once physical `#58`/`#59` captures are available. |

---

## 2. Accessibility, Privacy & Storage Blockers (`#57`)

From [device-audit README](../validation/device-audit/README.md):
1. **History consent** — The entire row now exposes one checked switch with its label and retention explanation. The 160% font host interaction passed. Verify focus order, spoken state and activation with TalkBack.
2. **Notice selector** — Three vertically stacked full-width buttons passed the host visibility and callback checks. Verify on physical portrait and landscape screens with large fonts.
3. **Room history** — Local clean Android compilation, KSP generation, history and summary host tests passed. Device migration and retention checks still require signed-build evidence.
4. **Device-level privacy checks (`P0`):** Verify Logcat, crash attachments, merged release manifests, backup/restore, and cross-device transfer on physical API 29–36 devices.

---

## 3. Missing Operator & Policy Approvals

- **Operator support & privacy contact:** No verified production support email, privacy custodian contact, or issue-escalation SLA is published yet (see [SUPPORT.md](../../SUPPORT.md) for current GitHub issue channels).
- **Legal & attribution sign-off:** Formal maintainer + policy sign-off on `privacy.txt`, `terms.txt`, and `attribution.txt` is required before any store or APK distribution.
