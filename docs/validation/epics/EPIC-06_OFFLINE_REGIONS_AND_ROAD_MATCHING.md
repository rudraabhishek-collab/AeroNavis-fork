## EPIC-06 Decision Record — Offline Regions & Road Matching (`#69`)

**Status:** **All 11/11 child PRs merged and locally/CI verified on synthetic fixtures; tracker kept `OPEN` pending physical Android release-build blockers and second-maintainer confirmation.**  
**Reviewed against `origin/develop`:** `337f45c` (28 Dec 2026)  
**Coordinator:** `@rudraabhishek-collab` · **Second maintainer confirmation needed:** `@sumittiwari1302` or `@shahkhushi0307`

---

### 1. Child Issue & Merged PR Reconciliation (Review Order)

| Order | Issue | Title | Owner | State | Merged PR | Merge Commit | Verified Scope / Key Evidence |
| ---: | --- | --- | --- | :---: | --- | --- | --- |
| 1 | `#3` | Select pilot region & verify offline map rights | `@rudraabhishek-collab` | `CLOSED` | PR `#80` | `aa398d0` | `in-del-pragati-v1`, `docs/coverage/RIGHTS.md` (ODbL 1.0, OFL 1.1, MIT, Indian geospatial review gate) |
| 2 | `#14` | Benchmark offline routing candidates on Android | `@shahkhushi0307` | `CLOSED` | PR `#97` | `308ee22` | `tools/routing-evaluation/` (`4/4` tests pass); **decision: `HOLD`** pending physical API 29 benchmark (GraphHopper vs Valhalla) |
| 3 | `#15` | Prove local MapLibre rendering without remote assets | `@rudraabhishek-collab` | `CLOSED` | PR `#87` | `fd7a0fe` | Standalone `:core:maps:renderer` lab; host offscreen 1×/2× captures with 0 remote requests; Android device run pending |
| 4 | `#23` | Prepare versioned regional pack & signed manifest | `@shahkhushi0307` | `CLOSED` | PR `#99` | `298220e` | `tools/pack-builder/` (`4/4` tests pass); 9-asset contract, `schema_version = 1.0.0`, `synthetic-car-graph-v1` |
| 5 | `#24` | Stage resumable region downloads & local imports | `@rudraabhishek-collab` | `CLOSED` | PR `#104` | `94a5e64` | `:core:storage:transfer` Java 17 worker; Range/ETag resume, space/size/signature/floor checks |
| 6 | `#26` | Verify static pack distribution & offline recovery | `@rudraabhishek-collab` | `CLOSED` | PR `#105` | `05fc1b4` | `tools/pack-delivery/` loopback HTTPS + isolated audit-hook offline check; key rotation & 503 recovery matrix |
| 7 | `#31` | Activate verified region snapshots atomically | `@rudraabhishek-collab` | `CLOSED` | PR `#107` | `b110aa8` | `:core:storage:regions` Room v1→v2 monotonic `region_floor`, UUID dirs, lease isolation, quarantine/fallback |
| 8 | `#33` | Calculate local car maneuvers & cancel stale routes | `@sumittiwari1302` | `CLOSED` | PR `#108` | `f149bd2` | `:core:maps:router` `LocalCarRouter`; one-way, turn restrictions, atomic `requestId` cancellation |
| 9 | `#32` | Search local names & validate destination pins | `@rudraabhishek-collab` | `CLOSED` | PR `#109` | `cbb6c8e` | `:core:maps:search` `LocalSearch` / `SearchSession`; primary + `name:en`/`name:hi`, glyph flag, polygon/hole gate |
| 10 | `#44` | Score competing road hypotheses without forced snapping | `@sumittiwari1302` | `CLOSED` | PR `#119` | `9793f6d` | `:core:navigation` `RoadHypothesisScorer`; retains ambiguous competing hypotheses, `rawPoseUnmodified = true` |
| 11 | `#35` | Connect region manager & labelled offline map | `@rudraabhishek-collab` | `CLOSED` | PR `#112` | `0d9874d` | `:feature:region-manager` Compose UI + `PilotCatalog` (`pilot-1`/`pilot-2`), 10 Desktop Skia captures, macOS `offlineTest` |

**External inputs (all `CLOSED`):** `#6` (trip contract), `#8` (Android build boundaries), `#34` (horizontal uncertainty bounds), `#37` (fix degradation/recovery state machine).  
**Downstream integration already merged:** `#45` manual route preview (PR `#123`), `#47` thermal/stall health (PR `#124`), `#48` ordered trip estimator (PR `#125`).

---

### 2. Requirements Reconciliation

| Req ID | Coverage | Result |
| --- | --- | --- |
| `FR-004` | `#3`, `#23`, `#24`, `#26`, `#31`, `#35` | Implemented & tested on synthetic signed packs; real `.osm.pbf` pack pending `#14` |
| `FR-005` | `#14`, `#32`, `#33`, `#45` | Search, hole/coverage rejection, turn restrictions, and stale cancellation verified offline |
| `FR-009` | `#44` | Ambiguous road hypotheses retained unsnapped (`rawPoseUnmodified = true`); field validation pending |
| `NFR-001` | `#15`, `#26`, `#32`, `#35`, `#45` | Zero remote requests verified via host audit hook / macOS `sandbox-exec (deny network*)` |
| `NFR-003` | `#23`, `#24`, `#26`, `#31` | Monotonic `region_floor`, detached signatures, atomic Room commit, trip leases |
| `NFR-006` | `#3`, `#15`, `#35`, `#58` | Rights register & offline attribution complete; device latency/memory still `HOLD` |

---

### 3. Expected vs Observed Walkthrough Results

| Check | Expected | Observed (Synthetic / Host / CI) |
| --- | --- | --- |
| Fresh install, blocked egress | No remote calls; offline empty state | Verified in `:core:storage:regions`, `:core:maps:search`, `:feature:region-manager`, `:feature:preview` `offlineTest` and `tools/pack-delivery` audit hook |
| Duplicate place names | Distinct rows with locality & stable IDs | Verified (`Central Park · East`/`West`, `name:hi` fallback, missing-glyph flag) |
| Restricted route & stale cancel | Legal detour around banned turn; old result discarded | Verified (`A–B–D–C` avoiding `A–B–C`; atomic `requestId` cancellation) |
| Missing coverage / hole pin | Explicit rejection; prior manual start kept | Verified (`OUTSIDE_COVERAGE` on exterior and hole interior/edges) |
| Interrupted update (staging & activation) | Prior snapshot readable; resume or quarantine bad version | Verified in `#24` (resume at synced offset), `#26` (503 / key rotation), `#31` (JVM termination before/after commit) |
| Pinned trip version isolation | Never mixes graphs or asset versions | Verified via `RegionLease` + `manifestDigest` checks across search, routing, and preview |
| Ambiguous competing roads | Never forced-snap; raw pose untouched | Verified in `RoadHypothesisScorer` (`isAmbiguous = true`, `rawPoseUnmodified = true`) |
| Labels, glyphs & attribution | Visible offline alongside notices | Verified in `#15` host captures (1×/2×) and `#35` Compose Desktop captures; real Devanagari shaping pending device check |

---

### 4. Unresolved Release Blockers & Retest Owners

| Blocker | Impact | Owner |
| --- | --- | --- |
| **Offline routing engine `HOLD` (`#14`)** — GraphHopper vs Valhalla not yet benchmarked on physical API 29 with a real dated `.osm.pbf` extract | Blocks production pack format beyond `synthetic-car-graph-v1` | `@shahkhushi0307` / `@rudraabhishek-collab` |
| **Real pack rights, ODbL offer & production signing keys (`#3`, `#23`)** — Geofabrik extract, matching release-specific ODbL download offer, OFL font-subset review, Indian geospatial review, and KMS/external signing keys not provisioned | Blocks public/release distribution of real regional packs | `@rudraabhishek-collab` / `@shahkhushi0307` |
| **Physical Android device checks (`#15`, `#26`, `#35`, `#58`)** — APK airplane-mode walkthrough, real MapLibre MVT + complex Devanagari matras/conjuncts, TalkBack/rotation/large-text, cold-start/20 km route p95, peak RSS | Blocks `GO` on device-tier performance & rendering | `@rudraabhishek-collab` |
| **Field road-matching & missed-turn trials (`#44`, `#59`)** — Hypothesis scorer tested on unit fixtures only; no mounted-car urban-canyon/flyover drives yet | Blocks field accuracy claims | `@sumittiwari1302` |

---

### 5. Recommended Action

- **Do not close `#69` yet** until a second maintainer (`@sumittiwari1302` or `@shahkhushi0307`) confirms this record and the release blockers above are explicitly carried into `#58`/`#59`/`#60` (or resolved).
- **No separate implementation PR is required for `#69`.**
