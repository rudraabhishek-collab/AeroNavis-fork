# AeroNavis Offline Support Matrix (`#62`)

**Issue:** `#62` (`[P0 · 32/47] Prepare offline notices and evidence-backed support guide`)  
**Status:** **`HOLD`** *(evidenced release guide finalized for `#63` handoff; `#58`, `#59`, and `#60` record `0 s` qualified horizon)*

> [!IMPORTANT]
> Every numerical claim and device capability below is traced directly to its verification artifact. Where physical Android or field-trial evidence is pending, the capability is marked **`HOLD` (`0 s` qualified horizon)** with no performance promises made.

---

## 1. Qualified Device & Positioning Support Matrix

| Device Tier | OS API | Qualified Outage Horizon | Status | Evidence Source |
| --- | :---: | :---: | --- | --- |
| `api29_entry_tier` (4 GB RAM target) | 29 | `0 s` | `HOLD_INSUFFICIENT_EVIDENCE` | [eligibility_table.json](../validation/qualification/eligibility_table.json), [PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md) |
| `mid_tier_android` (6–8 GB RAM target) | 33 | `0 s` | `HOLD_INSUFFICIENT_EVIDENCE` | [eligibility_table.json](../validation/qualification/eligibility_table.json), [PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md) |
| `flagship_android` (8+ GB RAM target) | 35 | `0 s` | `HOLD_INSUFFICIENT_EVIDENCE` | [eligibility_table.json](../validation/qualification/eligibility_table.json), [PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md) |

---

## 2. Offline Capabilities & Driver Behavior

| Area | Plain-Language Behavior | Evidence / Source |
| --- | --- | --- |
| **Offline installation & stale maps** | Region packs are installed, verified, and pinned locally via `:core:storage:regions` and `:core:storage:transfer`. When a pack is missing, modified, or stale, local search and routing fail closed without silently switching packs. | [LocalSearch README](../../android/core/maps/search/README.md) |
| **Calibration & first-fix requirements** | Inertial assistance requires a mounted car setup with a working accelerometer and gyroscope (`≥ 50 Hz` cadence), stationary rest calibration, and an initial trusted GNSS fix before relying on outage dead reckoning. | [PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md), [device-audit README](../validation/device-audit/README.md) |
| **Expected pauses during ambiguity** | When GNSS is unavailable beyond the qualified horizon (currently `0 s`), or when an intersection/fork is ambiguous, turn-by-turn guidance enters `PAUSED` rather than issuing speculative maneuvers. | [QUALIFICATION_REPORT.md](../validation/qualification/QUALIFICATION_REPORT.md), [device-audit README](../validation/device-audit/README.md) |
| **Opted-in trip history & deletion** | Trip summary persistence is **off by default**. When opted in, only aggregate metrics (mode, elapsed duration, tracked distance, estimated subset, unknown time, outage time, nullable uncertainty bound) are stored with a random session ID and a **30-day automatic expiry**. Drivers can delete individual summaries or clear all history in Settings; disabling or clearing immediately increments `consentGeneration` to block in-flight writes. | [TripHistoryRepository.kt](../../android/core/storage/history/src/main/kotlin/org/aeronavis/storage/history/TripHistoryRepository.kt), [privacy.txt](../../android/feature/summary/src/main/resources/notices/privacy.txt) |
| **Backup exclusion** | Application backup and device transfer rules exclude trip history databases from cloud backups and cross-device transfers. | [data_extraction_rules.xml](../../android/app/src/main/res/xml/data_extraction_rules.xml), [device-audit README](../validation/device-audit/README.md) |
| **Research export** | Optional research recording is separate from trip summary history, requires explicit opt-in consent, and is excluded from public repositories. | [SUPPORT.md](../../SUPPORT.md) |
| **Optional voice assistance** | Core map rendering, local search, and offline routing require no network. Optional Sarvam AI voice features (`Saaras`, `Mayura`, `Bulbul`) fall back to Android native TTS or text-only guidance when offline. | [SARVAM_AI_INTEGRATION_ARCHITECTURE.md](../architecture/SARVAM_AI_INTEGRATION_ARCHITECTURE.md) |

---

## 3. Unsupported Configurations (Explicit Exclusions)

AeroNavis **does not** promise or support:
- **Lane-level guidance** or multi-lane positioning guarantees.
- **Floor-level / multi-story indoor or parking-deck elevation** resolution.
- **Untested outage durations** (all horizons above `0 s` remain unqualified until `#58` and `#59` pass `#60`).
- **Two-wheeler / motorcycle or pedestrian** inertial validation (car-mounted scope only).
- **Offline Google imagery** or proprietary satellite/street imagery caching.
- **Devices below Android API 29** or without `≥ 50 Hz` accelerometer + gyroscope hardware.
- **Full-integer INT8 `tcn_speed_change_v1` inference** (rejected in `#40`; optional ML inference remains disabled by default).
