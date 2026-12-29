# AeroNavis engineering audit

## Remediation update · 29 December 2026 · local changes only

**HOLD · production readiness 4/10, up from 3/10.** This is a conservative engineering judgment. The Android build, SQLite migration and controlled offline pilot are now executable. Release provisioning, trusted geographic guidance and mounted fusion remain critical constraints. Confidence is high in the reported host results, moderate for this emulator configuration, and insufficient to infer vehicle accuracy. Zero of eleven core requirements have independently passed every product exit criterion.

**Scope.** Began at 8366b43 on feature/issue-176-field-trials with no tracked edits, 127 untracked bin entries, one untracked Room v1 schema and five untracked reports. Read the reports before edits. Upstream develop led by six commits with no local divergence. Its changes include Mayura empty or unchanged response handling and ML environment documentation and requirements. Created remediation/navigation-core from origin/develop at cc1857a without tracking or rewriting the prior branch. The fetched base compares 0/0 against that remote-tracking ref. No unresolved index entries, staging, commits, pushes or GitHub changes. The edits are local only. The original untracked assets remain. A generated bin copy of HistoryDatabaseTest appeared separately. Exclude bin output from future staging.

**Register.** 26 findings confirmed by execution or code inspection and one reclassified after tracing the offline translation path. Of 17 addressed findings, 15 have behavior tests or integration runs, two have discovery or static verification. Nine remain open, including D01, D03 and D12 at P0. Six original risks are tracked separately. The [register](AERONAVIS_BUG_AND_DEFECT_REGISTER.md) retains reproduction, owning symbol, root cause, issue mapping and disposition. The [matrix](AERONAVIS_ROADMAP_IMPLEMENTATION_MATRIX.md) separates product acceptance from component evidence.

| Gate | Evidence level | Release decision |
|---|---|---|
| A · Build | INTEGRATION TESTED | Debug, unsigned release, lint, migration and Android history smoke passed. Signed distribution pending. |
| B · Core | INTEGRATION TESTED | GNSS, covariance, routing and recovery regressions passed. IMU events reach the owner. Mounted fusion cannot authorize guidance. |
| C · Offline | INTEGRATION TESTED | Recovery and pilot navigation passed on an offline emulator. Real pack and release map integration BLOCKED. |
| D · ML | BLOCKED | No qualified real drives. Synthetic INT8 failed. No model deployed. |
| E · Voice | IMPLEMENTED | Local contracts and mocked proxy tested. No live gateway, complete language matrix, mic or audio focus qualification. |
| F · Quality | BLOCKED | Automated regressions passed. Production profiling, Android dependency review, accessibility and physical device coverage incomplete. |
| G · Field | BLOCKED | No physical drives or independent accuracy observations. No qualified outage horizon. |

See [measurements and commands](AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md), [architecture](../SYSTEM_DESIGN.md), [filter assumptions](../../android/core/fusion/covariance/COVARIANCE_DESIGN.md), [ML](../../ml/README.md), [voice security](../security/SARVAM_API_KEY_MANAGEMENT.md) and [next steps](AERONAVIS_REMEDIATION_AND_NEXT_STEPS.md).


## Working-tree files changed (97)

- `android/TRIP_SERVICE.md`
- `android/app/build.gradle.kts`
- `android/app/release/README.md`
- `android/app/release/release.gradle`
- `android/app/release/remediation-inputs.sha256`
- `android/app/src/androidTest/kotlin/org/aeronavis/app/TripServiceDeviceTest.kt`
- `android/app/src/debug/AndroidManifest.xml`
- `android/app/src/debug/kotlin/org/aeronavis/app/PilotGraph.kt`
- `android/app/src/debug/kotlin/org/aeronavis/app/PreviewActivity.kt`
- `android/app/src/debug/kotlin/org/aeronavis/app/SpokenGuidance.kt`
- `android/app/src/debug/kotlin/org/aeronavis/app/VoiceQuery.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/ActiveDrive.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/LocalHistory.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/MainActivity.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/TripController.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/TripService.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapter.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/trip/coordinator/TripCoordinator.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/trip/estimator/TripEstimatorOwner.kt`
- `android/app/src/main/kotlin/org/aeronavis/app/trip/estimator/TripMotion.kt`
- `android/app/src/test/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapterTest.kt`
- `android/app/src/test/kotlin/org/aeronavis/app/trip/estimator/TripEstimatorOwnerTest.kt`
- `android/app/trip/coordinator/build.gradle.kts`
- `android/app/trip/coordinator/src/test/kotlin/org/aeronavis/app/trip/coordinator/TripCoordinatorTest.kt`
- `android/core/fusion/covariance/COVARIANCE_DESIGN.md`
- `android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/covariance/CovarianceModels.kt`
- `android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/measurements/GnssMeasurementFuser.kt`
- `android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/nominal/NominalPoseModels.kt`
- `android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/nominal/NominalPosePropagator.kt`
- `android/core/fusion/src/test/kotlin/com/aeronavis/core/fusion/measurements/GnssMeasurementFuserTest.kt`
- `android/core/fusion/src/test/kotlin/com/aeronavis/core/fusion/nominal/NominalPosePropagatorTest.kt`
- `android/core/maps/router/src/main/kotlin/com/aeronavis/core/maps/router/LocalCarRouter.kt`
- `android/core/maps/router/src/main/kotlin/com/aeronavis/core/maps/router/RouterModels.kt`
- `android/core/maps/router/src/test/kotlin/com/aeronavis/core/maps/router/LocalCarRouterTest.kt`
- `android/core/maps/search/build.gradle.kts`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/guidance/GuidancePolicyEngine.kt`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/guidance/GuidancePolicyModels.kt`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/limits/GuidanceLimits.kt`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/matching/RoadHypothesisScorer.kt`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/matching/RoadMatchingModels.kt`
- `android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/quality/GnssQualityStateMachine.kt`
- `android/core/navigation/src/test/kotlin/com/aeronavis/core/navigation/limits/GuidanceLimitsTest.kt`
- `android/core/navigation/src/test/kotlin/com/aeronavis/core/navigation/matching/RoadHypothesisScorerTest.kt`
- `android/core/navigation/src/test/kotlin/com/aeronavis/core/navigation/quality/GnssQualityStateMachineTest.kt`
- `android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/capabilities/AndroidCapabilityAdapter.kt`
- `android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/capture/SensorCaptureAdapter.kt`
- `android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/timeline/SensorTimeline.kt`
- `android/core/sensors/src/test/kotlin/com/aeronavis/core/sensors/timeline/SensorTimelineTest.kt`
- `android/core/storage/history/schemas/org.aeronavis.storage.history.HistoryDatabase/2.json`
- `android/core/storage/history/src/main/kotlin/org/aeronavis/storage/history/HistoryEntities.kt`
- `android/core/storage/history/src/main/kotlin/org/aeronavis/storage/history/TripHistoryRepository.kt`
- `android/core/storage/history/src/test/kotlin/org/aeronavis/storage/history/HistoryDatabaseTest.kt`
- `android/core/storage/history/src/test/kotlin/org/aeronavis/storage/history/TripHistoryRepositoryTest.kt`
- `android/core/voice/src/main/kotlin/com/aeronavis/core/voice/BulbulClient.kt`
- `android/core/voice/src/main/kotlin/com/aeronavis/core/voice/SaarasTranscribeClient.kt`
- `android/core/voice/src/test/kotlin/com/aeronavis/core/voice/SaarasDestinationSearchTest.kt`
- `android/feature/driving/build.gradle.kts`
- `android/feature/preview/build.gradle.kts`
- `android/feature/region-manager/build.gradle.kts`
- `android/feature/summary/src/main/kotlin/org/aeronavis/summary/SummaryController.kt`
- `android/feature/summary/src/main/kotlin/org/aeronavis/summary/SummaryScreens.kt`
- `android/feature/summary/src/main/resources/notices/privacy.txt`
- `android/feature/summary/src/test/kotlin/org/aeronavis/summary/SummaryControllerTest.kt`
- `backend/sarvam_proxy/.env.example`
- `backend/sarvam_proxy/app.py`
- `backend/sarvam_proxy/test_matrix.py`
- `backend/sarvam_proxy/test_sarvam_proxy.py`
- `backend/sarvam_proxy/verify_matrix.py`
- `docs/SYSTEM_DESIGN.md`
- `docs/api/SARVAM_API_INTEGRATION.md`
- `docs/reports/AERONAVIS_BUG_AND_DEFECT_REGISTER.md`
- `docs/reports/AERONAVIS_COMPREHENSIVE_CODEBASE_AUDIT.md`
- `docs/reports/AERONAVIS_REMEDIATION_AND_NEXT_STEPS.md`
- `docs/reports/AERONAVIS_ROADMAP_IMPLEMENTATION_MATRIX.md`
- `docs/reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md`
- `docs/security/SARVAM_API_KEY_MANAGEMENT.md`
- `docs/validation/device-audit/build.gradle.kts`
- `docs/validation/device-audit/src/test/kotlin/PrivacyAudit.kt`
- `docs/validation/field/FIELD_COHORT_LEDGER.md`
- `docs/validation/performance/PERFORMANCE_EVALUATION_REPORT.md`
- `docs/validation/performance/evaluate_performance.py`
- `ml/README.md`
- `ml/scripts/car-experiments/run_ledger.py`
- `ml/src/data/archive/intake.py`
- `ml/src/evaluation/promotion/promotion_gate.py`
- `ml/src/models/tcn/training.py`
- `ml/tests/archive/test_archive_reader.py`
- `ml/tests/evaluation/test_promotion_gate.py`
- `ml/tests/tcn/test_training.py`
- `pytest.ini`
- `sarvam_test.py`
- `tools/pack-builder/pack_builder.py`
- `tools/replay/baselines/replay.py`
- `tools/replay/baselines/test_replay_baselines.py`
- `tools/replay/trip/test_trip_replay.py`
- `tools/replay/trip/trip_replay.py`
- `tools/routing-evaluation/evaluate_routing.py`

## Original audit snapshot


**29 December 2026 · HOLD · 3/10 production readiness.** Proceed with controlled integration and verification work. Do not certify offline car guidance, enable outage estimates or ship a model. No physical accuracy claim is supportable.

[Requirements and tickets](AERONAVIS_ROADMAP_IMPLEMENTATION_MATRIX.md) · [Reproductions and tests](AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md) · [Defect register](AERONAVIS_BUG_AND_DEFECT_REGISTER.md) · [Dependency order](AERONAVIS_REMEDIATION_AND_NEXT_STEPS.md)

## Decision and evidence

**0/11 core car functional requirements meet every product exit criterion.** Seven are partial (FR-001–004 and FR-008–010), three contain demonstrated errors (005–007), and one is blocked (011). The first blocker is directly visible in [`MainActivity.kt:116`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/MainActivity.kt#L116). Only a debuggable application offers region management, preview or the sample start. Release shows the empty state. The second is correctness. A four-node example defeats restricted routing. The estimator and replay have independent time, gating and covariance errors. The third is evidence. The field ledger contains no signed runs and the only supported outage limit is zero.

| Denominator | Verified | Partial | Incorrect | Blocked | Missing | Implemented unverified | N/A |
|---|---:|---:|---:|---:|---:|---:|---:|
| Core FR-001–011 | 0 | 7 | 3 | 1 | 0 | 0 | 0 |
| All 23 FR + 6 NFR + 3 SM | 0 | 10 | 3 | 7 | 8 | 0 | 4 |
| 82 GitHub tickets including epics and follow-ups | 8 | 47 | 11 | 14 | 1 | 1 | 0 |

**0/28 applicable roadmap IDs fully verified, 8/82 narrowly scoped tickets verified (9.8%).** These are evidence ratios, not estimates of effort or percentages of source written. FR-012–017, 022 and 023 are later or optional tracks. Their absence does not block core release. FR-018–021 are explicit exclusions. The verified component scopes are #10 archive checks, #20 clock alignment fixtures, #21 partitioner, #22 causal Python windows, #31 snapshot activation, #32 local search and pin validation, #38 causal experiment and #175 upstream test environment. They do not establish the phone workflow. Issue counts include overlapping work and do not weight priorities.

**27 confirmed findings, including 11 P0, 6 further risks and 8 blocked local validation groups.** Confidence is high for source reachability, observed test failures and host counterexamples, medium for static integration risks and insufficient for actual road performance. No observed credential breach or vehicle incident. Scores reflect readiness of this snapshot, not contributor performance.

## Basis and scope

The local tree was read at `8366b43`. Implementation and test baseline is upstream [cc1857a](https://github.com/sumittiwari1302/AeroNavis-/commit/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3), downloaded separately. All 112 pre-audit Markdown documents were inventoried and processed as text before tracing code. The primary contract is [PRD revision 2](../PRD.md) with [technical requirements](../TRD.md), [traceability](../REQUIREMENT_TRACEABILITY_MATRIX.md), [phases 0–8](../IMPLEMENTATION_PLAN.md), topic contracts and issue acceptance criteria. Both named AERONAVIS_DEVELOPMENT_AUDIT.md and AERONAVIS_IMPLEMENTATION_ROADMAP.md are absent. No earlier docs/reports directory or ratified successor was found. The plan labels itself proposed. No formal approval inferred. The 112-document inventory covers both pull request templates, the root policies and every tracked Markdown path. I did not manually verify every statement in the 56,000-word corpus or every non-checklist paragraph in the 82 issue descriptions. Full-text extraction, targeted source review, graph and symbol searches and tests are not an independent line-by-line certification of every document, dependency or code path.

### Conflicts requiring decisions

- [Earlier audit](../development/REPOSITORY_AUDIT.md) describes a small pre-implementation tree. [Traceability](../REQUIREMENT_TRACEABILITY_MATRIX.md) still refers to it. Current code supersedes that inventory. [README](../../README.md) correctly warns of the shell but lists candidate engines and PyTorch. Executed paths are fixture Dijkstra and NumPy.
- [EPIC-06 review](../validation/epics/EPIC-06_OFFLINE_REGIONS_AND_ROAD_MATCHING.md) says open. GitHub #69 is closed. #70 and #176 closed despite [#63 HOLD](../../android/app/release/README.md), [publication blockers](../release/PUBLICATION_BLOCKERS.md) and zero drives. The release record refers to an older base, not the current APK.
- [Sensor timing](../../android/core/sensors/capture/DEVICE_TIMING_REPORT.md) lists 99.4 and 99.6 Hz and zero loss. No build-linked raw timing distribution or reproducible device trace accompanied those figures. [Estimator report](../../android/app/trip/estimator/ESTIMATOR_INTEGRATION_REPORT.md) addresses submitted events. It does not establish callback delivery into the filter.
- [Voice API guide](../api/SARVAM_API_INTEGRATION.md) describes Android consumption. Only selected adapters are present. [Offline fallback](../../android/core/voice/OFFLINE_FALLBACK.md) allows a cache hit, while [`TranslationOption.kt:36`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/debug/kotlin/org/aeronavis/app/TranslationOption.kt#L36) promises English offline. [Compatibility](../api/SARVAM_COMPATIBILITY.md) marks live checks pending despite #145 closure.
- [Privacy notice](../../android/feature/summary/src/main/resources/notices/privacy.txt) describes automatic expiration and settings. [`TripHistoryRepository.kt:105`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/history/src/main/kotlin/org/aeronavis/storage/history/TripHistoryRepository.kt#L105) purges at list time and the release app has no such settings route. Do not promise immediate physical deletion or automatic cleanup until proven.

## Architecture and actual flows

The upstream inventory has 477 paths including 125 Kotlin files and 70 Python scripts/modules. Android has 17 included Gradle projects. [`android/settings.gradle.kts:22`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/settings.gradle.kts#L22) registers the following. Inclusion alone never establishes release reachability.

| Boundary | Projects | Observed integration |
|---|---|---|
| Entry | `:app`, `:trip-coordinator-tests` | Compose activity, service, controller and separate JVM source-reuse harness. [`android/app/build.gradle.kts:19`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/build.gradle.kts#L19) brings UI source directories into variants. |
| Acquisition | `:core:sensors`, `:core:fusion`, `:core:navigation` | Android libraries. Selected Kotlin logic compiled into host tests. Capture, calibration and estimator owners are separate. |
| Maps | `:core:maps:renderer`, `:core:maps:router`, `:core:maps:search` | Separate Android renderer application, Android routing library, JVM search module. No shared release renderer. |
| Storage | `:core:storage:transfer`, `:core:storage:regions`, `:core:storage:history` | Java archive pipeline, JVM Room region and history stores. Only region store builds here. |
| Journey | `:feature:region-manager`, `:feature:preview`, `:feature:driving` | JVM controllers, selected shared Compose sources. First two depend on debug inclusion. |
| Other presentation | `:feature:diagnostics`, `:feature:summary`, `:feature:voice-search` | Standalone Compose/JVM modules. No navigation route from app dependencies. |
| Voice | `:core:voice` | Android library with HTTP adapters, coordinator, fallback logic and fake gateway coverage. |

### Entry, ownership and lifecycle

[`MainActivity.kt:63`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/MainActivity.kt#L63) samples permission and activity state, starts a location service from the visible preview and handles failure. Approximate or denied location leads to rationale and settings. Notification permission is handled separately. [`TripController.kt:32`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/TripController.kt#L32) distinguishes plan-bearing startGuidance from the sample start at 61. [`TripService.kt:25`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/TripService.kt#L25) attaches a session, keeps a Stop notification, checks permission during outages and removes updates on cleanup. [`TripCoordinator.kt:244`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/trip/coordinator/TripCoordinator.kt#L244) dispatches work off the control context and validates replies against pending tickets before publishing. Stop cancels workers and releases the pinned lease after join. Check the detached IO scope at 316 against noncooperative calculators. No measured resource leak is asserted.

Controllers and StateFlow are the effective presentation model. Dependencies are constructed or passed explicitly. No requirement to introduce a DI framework. The process-wide trip owner and Activity state need lifecycle tests for recreation, process loss and multiple start requests. MainActivity:98 collects with collectAsState, so verify inactive collection and consider lifecycle-aware subscriptions. Main-looper location work includes filesystem checks, scoring and state publication. Avoid moving callbacks to uncoordinated coroutines. A single serialized trip owner should own ordering and cancellation.

### Sensor to cue

1. [`SensorCaptureAdapter.kt:40`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/capture/SensorCaptureAdapter.kt#L40) requests accel/gyro at 10,000 μs and GPS at 1 s, registers satellite status and separates measurement and delivery. [`CaptureModels.kt:47`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/capture/CaptureModels.kt#L47) bounds queue length. [`SensorTimeline.kt:29`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/timeline/SensorTimeline.kt#L29) orders by elapsed ns, has a 50 ms watermark, 100 ms gap and 1,024-item default. D11 shows why a bounded heap alone does not bound total memory or ensure progress. Explicit reset on boot is useful. Verify independently missing gyro even while accel continues.
2. [`RestAlignmentEstimator.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/alignment/rest/RestAlignmentEstimator.kt) and [`VehicleYawVerifier.kt:14`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/alignment/motion/VehicleYawVerifier.kt#L14) separately treat gravity, motion excitation and mount slip. Yaw needs motion, and quiet constant velocity alone cannot establish rest. [`SensorHealthMonitor.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/src/main/kotlin/com/aeronavis/core/sensors/health/SensorHealthMonitor.kt) tracks cadence, thermal and degraded states. They have tests. Search of main/debug Kotlin found declarations but no live construction of SensorCaptureAdapter, SensorTimeline, MotionWindowAdapter or GuidanceLimitTable. TripService:41 delivers only GPS with elapsedRealtimeNanos, latitude, longitude and accuracy. No evidence of a service-owned consumer synchronizing IMU pairs, status and masks.
3. [`TripCoordinator.kt:121`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/trip/coordinator/TripCoordinator.kt#L121) screens time, order, precision, permission and coverage. It explicitly sets both mount flags false at 136. [`TripEstimatorOwner.kt:297`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/trip/estimator/TripEstimatorOwner.kt#L297) therefore reseeds from every admissible GPS fix. The separately tested fused branch is not reached by this path. No sensor-derived outage navigation should be claimed. At 147, ambiguity or no single segment pauses. Consecutive evidence and a leased plan drive routing. [`TripCoordinator.kt:282`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/trip/coordinator/TripCoordinator.kt#L282) expires observations on a periodic tick, without driving the estimator's own quality tick on this path.
4. [`RoadHypothesisScorer.kt:14`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/matching/RoadHypothesisScorer.kt#L14) scores distance relative to radius and heading. [`PilotGraph.kt:84`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/debug/kotlin/org/aeronavis/app/PilotGraph.kt#L84) supplies nodes instead of segments, invariant heading and legality. The coordinator passes a single cue and fixed valid flags to [`GuidancePolicyEngine.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/guidance/GuidancePolicyEngine.kt). Disagreement checks cannot recover information lost upstream. [`DrivingScreen.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/driving/src/ui/kotlin/org/aeronavis/driving/DrivingScreen.kt) presents the resulting state. The combined blocked-network fixture proves a small pilot journey only.

### Mathematics

- Nominal ENU and vehicle forward-left-up, Hamilton body-to-world quaternion, elapsed ns converted to seconds. [`NominalPosePropagator.kt:21`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/nominal/NominalPosePropagator.kt#L21) rejects nonpositive and >0.2 s steps, subtracts biases, integrates angular increments, rotates specific force and subtracts 9.80665 m/s². Identity rest and constant acceleration are consistent. Verify varying rotation against midpoint integration, finite sensor bias perturbations and a turntable before asserting stability. Local helper TripCoordinator:325 uses a spherical differential scaling by cos(latitude), not full ECEF. Limit to small pilot geometry or use consistent WGS84 transformation. Rebase needs frame rotation (D10).
- [`ErrorStateCovariance.kt:24`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/covariance/ErrorStateCovariance.kt#L24) orders δp, δv, δθ, δba, δbg. First-order position/velocity coupling, negative R[f]× and −R bias terms and negative angular-rate skew correspond to local small-angle propagation. Diagonal noise density squared × seconds is a first-order approximation. Verify bias-corrected inputs because owner:222 supplies raw arrays. Run finite-difference Jacobians and Monte Carlo consistency at measured dt. Symmetrization does not establish PSD (D09).
- [`GnssMeasurementFuser.kt:33`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/measurements/GnssMeasurementFuser.kt#L33) assumes diagonal horizontal innovation, squared χ² threshold 9.21 and a 1 m noise floor. Speed/course east = v sin(course), north = v cos(course) assumes clockwise radians from north. Heading speed floor suppresses unreliable course. A fixed half blend has no derived velocity gain. No full cross-covariance measurement correction or proof of observation-time replay (D06–07). [`CarMotionConstraint.kt:199`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/car/CarMotionConstraint.kt#L199) uses Joseph form on gated lateral/vertical constraints. Verify consistency where only velocity and covariance are carried into the nominal owner.
- [`HorizontalConfidence.kt:93`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/src/main/kotlin/com/aeronavis/core/fusion/confidence/HorizontalConfidence.kt#L93) uses the largest eigenvalue of the symmetric EN block and √(χ²₂ λmax) times inflation. With identity covariance the nominal 95% circular radius is approximately 2.448 m. Actual GNSS error calibration, correlation and empirical containment remain unknown. [`GnssQualityModels.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/navigation/src/main/kotlin/com/aeronavis/core/navigation/quality/GnssQualityModels.kt) uses WAITING, GOOD, DEGRADED, OUTAGE, RECOVERY, 3 s timeout, ≤10 m and three fixes. Repeated timestamps defeat recovery counting. No measured hysteresis or drift limit follows from those constants.

### Offline data and navigation

[`RegionManager.kt:138`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/region-manager/src/main/kotlin/org/aeronavis/regions/RegionManager.kt#L138) stages an ArchiveSource. [`RegionTransfer.java`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/transfer/src/main/java/org/aeronavis/storage/transfer/RegionTransfer.java) and [`PackVerifier.java:43`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/transfer/src/main/java/org/aeronavis/storage/transfer/PackVerifier.java#L43) enforce archive inventory, signed manifest callbacks, limits and hashes. [`RegionRepository.kt:140`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/regions/src/main/kotlin/org/aeronavis/storage/regions/RegionRepository.kt#L140) recovers, activates transactionally, pins leases and defers removal. Actual process death and damaged snapshot recovery pass host tests. [`PilotCatalog.kt:15`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/region-manager/src/main/kotlin/org/aeronavis/regions/PilotCatalog.kt#L15) matches pinned demonstration hashes and signatures. [`pack_builder.py`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/pack-builder/pack_builder.py) supplies test HMAC. Neither proves a production signing service, distribution authorization or trust rotation.

[`LocalMap.kt:48`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/region-manager/src/main/kotlin/org/aeronavis/regions/LocalMap.kt#L48) reads synthetic JSON tiles. [`RendererActivity.kt:118`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/maps/renderer/src/main/kotlin/org/aeronavis/renderer/RendererActivity.kt#L118) loads an asset style in a different application. Its build pins MapLibre Android SDK 11.13.0 and Compose 0.11.0. [`LocalSearch.kt:53`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/maps/search/src/main/kotlin/org/aeronavis/maps/search/LocalSearch.kt#L53) checks snapshot and local index, normalized names and coverage. [`PreviewController.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/preview/src/main/kotlin/org/aeronavis/preview/PreviewController.kt) handles manual starts, pins, stale requests and route previews. [`PilotGraph.kt:35`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/debug/kotlin/org/aeronavis/app/PilotGraph.kt#L35) hard-codes labels and node IDs. [`LocalCarRouter.kt:18`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/maps/router/src/main/kotlin/com/aeronavis/core/maps/router/LocalCarRouter.kt#L18) performs cancellable Dijkstra over directed edges with request ID supersession. The offline proof covers only a small synthetic graph. D04–05 demonstrate incorrect results. With no plan or degraded inputs, prefer unavailable or paused over instructions. The existing app does not provide live traffic or cloud positioning by design.

### Data, training and deployment

[`reader.py`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/archive/reader.py) checks archive identity, consent, stream files and hashes. [`alignment.py:115`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/sync/alignment.py#L115) separates reference spans from IMU sampling with clock and epoch checks. [`partitioner.py:51`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/splits/partitioner.py#L51) groups protected identities before windows and detects duplicates. [`sequences.py:91`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/windows/sequences.py#L91) uses a causal 10 ms grid, 200×6 inputs, 25 ms maximum gap and separate speed label. fit_normalization:220 confines fitting to train windows from one manifest. Recheck split hashes against real route/day/device overlap before accepting absence of leakage.

[`causal_tcn.py:125`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/models/tcn/causal_tcn.py#L125) implements causal sequence prediction and uncertainty in NumPy. train_step_head updates the head. [`run_ledger.py:67`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/car-experiments/run_ledger.py#L67) records synthetic trials, no full trained pilot model. Torch is declared but no direct import in the inspected pipeline. [`export_litert.py:167`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/export/export_litert.py#L167) builds a frozen TensorFlow graph and quantization checks. [`compatibility.py`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/export/compatibility.py) checks conversion metadata. No tracked production .tflite, Android interpreter invocation or delegate timing found. [`MotionWindowAdapter.kt:128`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapter.kt#L128) assembles windows and decodes quantization. Metadata and cadence parity need independent proof. [`PerDeviceAssistancePolicy.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/com/aeronavis/app/trip/assistance/PerDeviceAssistancePolicy.kt) defines guards without a scheduler. D14–16 block evidence-based promotion. Holdout and consent preconditions remain outstanding.

### Voice, backend and security

[`backend/sarvam_proxy/app.py:14`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/backend/sarvam_proxy/app.py#L14) uses environment configuration, 15 s default httpx timeout and new clients per operation. The server reads its upstream subscription key at request time and rejects missing configuration. The Android app should never ship provider credentials. No explicit server retry/backoff found. Preserve bounded request lifetimes and avoid repeated paid calls. A fresh client per call prevents connection reuse. Measure before tuning. No verified deployment, gateway, retention contract or account backend.

| Route | Contract seen | Handoff and gaps |
|---|---|---|
| GET /api/v1/voice/languages | [`languages.py`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/backend/sarvam_proxy/languages.py) declares 11 codes including od-IN and shubh_enhi_ads | Tests compare two Kotlin enums. No observed release catalog refresh or persistent preference. |
| POST /api/v1/voice/transcribe | Multipart audio to /speech-to-text, saaras:v4 | [`SaarasTranscribeClient.kt:97`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/src/main/kotlin/com/aeronavis/core/voice/SaarasTranscribeClient.kt#L97) and [`VoiceDestinationSearchBridge.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/src/main/kotlin/com/aeronavis/core/voice/VoiceDestinationSearchBridge.kt) separate transcription from confirmation. [`VoiceSearchController.kt:76`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/voice-search/src/main/kotlin/org/aeronavis/voicesearch/VoiceSearchController.kt#L76) handles editable results. No RECORD_AUDIO or microphone capture in shipping manifest. |
| POST /api/v1/voice/translate | /translate, mayura:v1, text mapped to input, 1,000-character limit | [`MayuraTranslator.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/src/main/kotlin/com/aeronavis/core/voice/MayuraTranslator.kt) uses OkHttp and [`TranslationOption.kt`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/debug/kotlin/org/aeronavis/app/TranslationOption.kt) configures opt-in debug proxy. Cached exact hits remain available offline. Breaker limits failures. No release Internet permission. |
| POST /api/v1/voice/synthesize | /text-to-speech, bulbul:v4-flash, WAV 16 kHz request | [`VoiceNavigationCoordinator.kt:120`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/src/main/kotlin/com/aeronavis/core/voice/VoiceNavigationCoordinator.kt#L120) suppresses duplicate steps and models fallback. No concrete production synthesis-to-player, audio focus, cancellation or native speaker implementation shown. Test uses four RIFF bytes. |

Compared against provider docs for [Saaras](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/overview), [Mayura](https://docs.sarvam.ai/api/api-guides-tutorials/models/mayura), [Bulbul](https://docs.sarvam.ai/api/api-guides-tutorials/models/bulbul), [language](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/how-to/set-the-language) and [sample rate](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/how-to/set-the-sample-rate). SaarasTranscribeClient.kt:53 sets 15 s connect and read timeouts. MayuraTranslator.kt:22 sets a 2 s overall timeout, disables redirects and automatic retries and caps responses at 16 KiB. Its deadline can expire before the 15 s server deadline, so verify cancellation under load. Model families, declared Odia REST code, default speaker and 16 kHz request have documentation support. Exact account availability, every codec and speaker-language pairing, Odia output, latency and semantic correctness remain UNVERIFIED. No live calls. Route and guidance calculations require no cloud service in the tested pilot. That does not certify the full voice chain or the release app.

Security findings and limits:

- Inspected both tracked path sets and scanned upstream nonbinary text for likely long literal assignments, common provider-token signatures and private-key markers. Three hits, all placeholders or tests in .env.example, test_sarvam_proxy.py and SARVAM_API_KEY_MANAGEMENT.md. No confirmed tracked secret. Local backend/sarvam_proxy/.env ignored at .gitignore:69. Did not read its contents. No tracked .env history found by path in local refs. No full-history entropy, binary, secrets-manager or APK scan. Rotate and revoke on any confirmed exposure.
- [`android/app/src/main/AndroidManifest.xml:1`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/AndroidManifest.xml#L1) requests coarse/fine location, foreground location service and notifications. Launcher exported, service not exported. allowBackup and fullBackupContent false with extraction exclusions. Internet and network-state permissions in debug. Inspect merged manifest and actual backup/transfer behavior before accepting privacy. [`ResearchRecorder.kt:89`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/src/main/kotlin/org/aeronavis/app/research/recorder/ResearchRecorder.kt#L89) uses private staging, consent and encrypted streams, but accumulates raw lists until finalization. Bound memory and audit explicit export, expiry, withdrawal and key custody before collection. No raw audio retention proof from provider.
- FastAPI checks upstream key, MIME, language and length but lacks proven caller authorization, rate control, strict response parsing and pre-read bounds (D17–18). Guest navigation must stay independent. Use a separate, metered voice capability. Confirm proxy and provider logs exclude location strings, transcripts, bodies and keys. No active security probing of remote services.
- Python advisory scan reported no known issues for the two host environments. Gradle dependency advisories, native SDKs, container images, deployed packages and repository alerts UNVERIFIED. CI security-checks.yml runs dependency review for PRs at high severity, not a full runtime scan. Workflows request read permissions and reference major action tags. Pin reviewed SHAs and retain dependency evidence.

## Maintainability

AGP 9.0.0, Kotlin Compose plugin 2.2.10, JVM target 17, compile/target 36, min 29. A mixture of Android, plain JVM and Compose Desktop is reasonable for pure controllers but desktop artifacts cannot establish Android UI integration. Explicit source reuse in [`android/app/trip/coordinator/build.gradle.kts`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/trip/coordinator/build.gradle.kts) and variant-specific paths permit a green harness while release lacks destinations. Split only shared logic or UI that needs a real Android consumer. Align org.aeronavis.app versus com.aeronavis.app paths when wiring assistance so test globs include both. Favor one owner of the safety state, typed adapter contracts and lifecycle cancellation over new frameworks.

The trip estimator owns physics, validation, reseeding, mode and publication. Separate the pure posterior transition so timing and covariance assertions are independent of UI. Model and transport inputs cross loosely typed Python dictionaries and Kotlin arrays. Validate on both sides. Avoid duplicating contracts between Kotlin language enums, standalone replay policy, Python grid and device adapter. The two PR templates and issue forms cover governance but cannot enforce acceptance. No actionable production TODO/FIXME marker was found in the targeted Kotlin/Java/Python search. Unreachable features are detected by call-site inspection. No exhaustive dead-code, recomposition, leak, dependency-usage or race proof.

## Git and GitHub synchronization

Read-only audit using `git status --short --branch`, `git branch -vv`, `git remote -v`, `git log -10 --oneline --decorate`, `git diff`, `git diff --cached`, `git ls-files -u`, `git rev-list --count --branches --not --remotes` and `git ls-remote --heads origin` and `fork`. GitHub REST pagination covered issues and pulls with state=all, recent workflow runs, Android jobs and comparisons. No checkout, pull, fetch into local refs, stash, commit, push or GitHub edit during audit.

| Change | Local status | Commit | Remote status | Evidence |
|---|---|---|---|---|
| Field audit | feature/issue-176-field-trials tracks fork, equal tip | 8366b43 | Pushed and merged to develop | [#179](https://github.com/sumittiwari1302/AeroNavis-/pull/179). Ledger HOLD remains |
| Mayura correction | Absent upstream delta in checkout | 0a1ec26 PR head | Merged | [#177](https://github.com/sumittiwari1302/AeroNavis-/pull/177) |
| ML environment | No local ml/requirements.txt | c061af7 PR head | Merged | [#178](https://github.com/sumittiwari1302/AeroNavis-/pull/178) |
| Upstream develop | Local tracking ref 450fbd2, local develop 7f86f3d behind its cached ref by 26 | Live cc1857a | Default branch 6 ahead and 0 behind current feature | [Compare](https://github.com/sumittiwari1302/AeroNavis-/compare/8366b43...cc1857a) |
| Release audit | Local feature/issue-63-release at 450fbd2 ahead of fork tracking branch by 3 | 99df32d PR head | Feature already merged, later commits belong to upstream | [#172](https://github.com/sumittiwari1302/AeroNavis-/pull/172) |
| Main and fork | Local main d5c18e1 | Same main tip on both remotes | Fork develop 0055911 differs. Upstream develop 167 ahead, 0 behind upstream main | [Compare](https://github.com/sumittiwari1302/AeroNavis-/compare/main...develop) |
| Working files | Tracked diffs empty, index empty, no unresolved entries | No local-only branch commits versus cached remote refs | Untracked Android outputs and these five reports are outside history | Initial status below |

The checkout is synchronized with the fork feature, not current upstream. Four upstream file differences are MayuraTranslator.kt, MayuraTranslatorTest.kt, ml/README.md and ml/requirements.txt. No claim of an unpushed implementation based solely on a stale fork branch. The initial tree contained 125 untracked files under bin directories and one untracked Room schema. These were left unchanged. No product changes in this audit.

    ## feature/issue-176-field-trials...fork/feature/issue-176-field-trials
    ?? android/app/trip/coordinator/bin/
    ?? android/core/maps/search/bin/
    ?? android/core/storage/history/bin/
    ?? android/core/storage/history/schemas/
    ?? android/core/storage/regions/bin/
    ?? android/core/storage/transfer/bin/
    ?? android/feature/diagnostics/bin/
    ?? android/feature/driving/bin/
    ?? android/feature/preview/bin/
    ?? android/feature/region-manager/bin/
    ?? android/feature/summary/bin/
    ?? android/feature/voice-search/bin/

### Local branch comparison

[Origin](https://github.com/sumittiwari1302/AeroNavis-) · [fork](https://github.com/rudraabhishek-collab/AeroNavis-fork). A differing branch tip alone does not imply unpushed work. Merged topic branches are candidates for owner review only.

| Local branch | Tip | Tracking at start | Live tracking tip | Merged topic PR |
|---|---|---|---|---|
| develop | 7f86f3d | origin/develop: behind 26 | cc1857a2 | — |
| docs/issue-3-coverage | ac657ff | fork/docs/issue-3-coverage | ac657ff3 | #80 |
| docs/issue-6-trip | 4786706 | fork/docs/issue-6-trip | 4786706b | #81 |
| docs/issue-69-epic-06-review | 421080d | fork/docs/issue-69-epic-06-review | 421080d9 | #169 |
| feature/issue-11-service | c9339fe | fork/feature/issue-11-service | c9339fe6 | #86 |
| feature/issue-139-mayura | 5dce278 | fork/feature/issue-139-mayura | 5dce278c | #158 |
| feature/issue-142-voice-fallback | 68571ec | fork/feature/issue-142-voice-fallback | 68571ec6 | #162 |
| feature/issue-176-field-trials | 8366b43 | fork/feature/issue-176-field-trials | 8366b43f | #179 |
| feature/issue-20-sync | 1b4ad8b | fork/feature/issue-20-sync | 1b4ad8b2 | #91 |
| feature/issue-22-windows | 5110a22 | fork/feature/issue-22-windows | 5110a22d | #102 |
| feature/issue-24-transfer | 397ab59 | fork/feature/issue-24-transfer | 397ab596 | #104 |
| feature/issue-31-regions | 22ca676 | fork/feature/issue-31-regions | 22ca6760 | #107 |
| feature/issue-32-search | b2598d9 | fork/feature/issue-32-search | b2598d9c | #109 |
| feature/issue-35-region-manager | dcd667f | fork/feature/issue-35-region-manager | dcd667fe | #112 |
| feature/issue-40-export | de7b3fb | fork/feature/issue-40-export | de7b3fb6 | #121 |
| feature/issue-45-preview | 6aecd6d | fork/feature/issue-45-preview | 6aecd6d4 | #123 |
| feature/issue-47-health | 1c1dd55 | fork/feature/issue-47-health | 1c1dd559 | #124 |
| feature/issue-48-estimator | d19994b | fork/feature/issue-48-estimator | d19994b0 | #125 |
| feature/issue-49-coordinator | eebc989 | fork/feature/issue-49-coordinator | eebc989b | #151 |
| feature/issue-50-driving | 9038e9a | fork/feature/issue-50-driving | 9038e9a7 | #152 |
| feature/issue-63-release | 450fbd2 | fork/feature/issue-63-release: ahead 3 | 99df32d3 | #172 |
| feature/issue-8-android-build | ee2bb24 | fork/feature/issue-8-android-build | ee2bb240 | #85 |
| main | d5c18e1 | origin/main | d5c18e1c | — |
| test/issue-145-sarvam-matrix | 2b3101f | fork/test/issue-145-sarvam-matrix | 2b3101fb | #168 |
| test/issue-15-renderer | 4837e3e | fork/test/issue-15-renderer | 4837e3e1 | #87 |
| test/issue-26-pack-delivery | 4e9be15 | fork/test/issue-26-pack-delivery | 4e9be157 | #105 |
| test/issue-57-device-audit | 266fd9f | fork/test/issue-57-device-audit | 266fd9f2 | #161 |
| test/issue-58-performance | 0557c51 | fork/test/issue-58-performance | 0557c513 | #163 |

Recent local commits at audit start

    8366b43 (HEAD -> feature/issue-176-field-trials, fork/feature/issue-176-field-trials) test(field): audit mounted-car cohort coverage and reference gaps (#176)
    450fbd2 (origin/develop, feature/issue-63-release) Merge pull request #173 from sumittiwari1302/chore/sarvam-sdk-smoke-test
    0f22d24 chore(voice): add Sarvam AI SDK smoke test script
    55706c2 Merge pull request #172 from rudraabhishek-collab/feature/issue-63-release
    99df32d (fork/feature/issue-63-release) test(release): verify offline journey and record rollback and release hold (#63)
    20f37ec Merge pull request #171 from sumittiwari1302/docs/issue-62-release-final
    c989c62 Merge pull request #170 from sumittiwari1302/test/issue-60-qualification-final
    4acf218 docs(release): finalize #62 support guide and blocker record for #63 handoff
    0538c14 test(validation): finalize #60 hold decision from closed #58 and #59 inputs
    355e36c Merge pull request #169 from rudraabhishek-collab/docs/issue-69-epic-06-review


All 82 returned non-PR issues were closed, with no open PRs among 86 returned. Merge and closure are workflow events. [GitHub Actions](https://github.com/sumittiwari1302/AeroNavis-/actions) results at collection time follow. The Android workflow paths filter out ML-only changes. PR Validation checks metadata. Documentation checks cover file/link hygiene. Scheduled checks verify repository health. None is evidence for the field or the complete Android product.
| Recent run | Head | Conclusion |
|---|---|---|
| [Graph Update: pip in /ml #1831301010](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356728936) | cc1857a | success |
| [Documentation Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356719902) | cc1857a | success |
| [Documentation Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356570263) | 4269d5b | success |
| [PR Validation](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356544540) | 8366b43 | success |
| [Documentation Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356544488) | 8366b43 | success |
| [Security Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356544485) | 8366b43 | success |
| [Android](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356318620) | 9d38c91 | success |
| [Documentation Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356318516) | 9d38c91 | success |
| [PR Validation](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52355781167) | 0a1ec26 | success |
| [Security Checks](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52355780985) | 0a1ec26 | success |

## Engineering scorecard

Scores are judgments on a 0–10 scale. 0 means absent evidence, 5 substantial tested component work, 8 integrated and repeatably demonstrated, 10 measured across the supported release envelope with no unresolved safety issues. The overall 3 is capped by the unreachable guest path and invalid safety decisions. A numerical average would hide both.

| Area | /10 | Evidence and main weakness |
|---|---:|---|
| Architecture | 5 | Useful storage and trip boundaries. Variant-specific wiring separates shipping app from pilot. |
| Code quality | 5 | Typed session states and cancellation. Duplicated contracts, missing invariants and clean-build failures. |
| Android implementation | 3 | Foreground shell works in scoped CI. Production stops at empty state. |
| Sensor integration | 2 | Testable adapters without live ordered fusion, overflow hazard. |
| Sensor fusion correctness | 3 | Kinematics and Joseph constraint present. Invalid PSD, time and posterior handling. |
| GNSS handling | 3 | Useful freshness checks. Satellite reseeding and duplicate recovery. |
| Navigation accuracy evidence | 1 | Synthetic checks only, no qualified horizon. |
| Offline maps and routing | 4 | Resilient host pack recovery and search. Fixture map and reproducible wrong routes. |
| Navigation guidance | 3 | Stale ticket defenses. No true road progress, missing ambiguity inputs. |
| ML pipeline | 5 | Deterministic preprocessing and conversion tests. Promotion can accept invalid data. |
| Backend and API integration | 4 | Four working mocked routes. Admission, response validation and mobile handoff gaps. |
| Security | 4 | Backup and key boundaries. Proxy controls and device verification outstanding. |
| Testing | 6 | Broad deterministic fixtures. Root discovery, clean task and device gaps. |
| Documentation | 6 | Detailed contracts and explicit holds. Stale status and unverified claims. |
| GitHub and CI/CD | 4 | Traceable PRs and scoped checks. Closure disconnected from evidence. |

## Documentation inventory

All pre-audit Markdown paths below are pinned to upstream. Local and upstream Markdown differed only in ml/README.md. The counts cover the full file contents. Review type indicates use, not approval. The four most consequential competing sources are the proposed PRD, module reports, closed trackers and release blockers. Prefer observable behavior and dated execution records over historical claims.

| File | Review use | Lines | vs local |
|---|---|---|---|
| [`.github/PULL_REQUEST_TEMPLATE/contributor.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/.github/PULL_REQUEST_TEMPLATE/contributor.md) | Governance | 30 | = |
| [`.github/pull_request_template.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/.github/pull_request_template.md) | Governance | 77 | = |
| [`CODE_OF_CONDUCT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/CODE_OF_CONDUCT.md) | Governance | 56 | = |
| [`CONTRIBUTING.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/CONTRIBUTING.md) | Governance | 241 | = |
| [`README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/routing-evaluation/README.md) | Design or scope | 65 | = |
| [`SECURITY.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/SECURITY.md) | Governance | 55 | = |
| [`SUPPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/SUPPORT.md) | Governance | 26 | = |
| [`android/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/README.md) | Module or data contract | 50 | = |
| [`android/TRIP_SERVICE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/TRIP_SERVICE.md) | Module or data contract | 72 | = |
| [`android/app/motion/adapter/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/motion/adapter/README.md) | Module or data contract | 25 | = |
| [`android/app/release/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/release/README.md) | Module or data contract | 61 | = |
| [`android/app/research/recorder/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/research/recorder/README.md) | Module or data contract | 23 | = |
| [`android/app/trip/coordinator/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/trip/coordinator/README.md) | Module or data contract | 58 | = |
| [`android/app/trip/estimator/ESTIMATOR_INTEGRATION_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/app/trip/estimator/ESTIMATOR_INTEGRATION_REPORT.md) | Evidence or protocol | 34 | = |
| [`android/core/fusion/alignment/motion/MOTION_ALIGNMENT_EVIDENCE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/alignment/motion/MOTION_ALIGNMENT_EVIDENCE.md) | Evidence or protocol | 10 | = |
| [`android/core/fusion/alignment/rest/REST_CALIBRATION_FIXTURES.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/alignment/rest/REST_CALIBRATION_FIXTURES.md) | Evidence or protocol | 10 | = |
| [`android/core/fusion/car/CAR_NHC_DESIGN.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/car/CAR_NHC_DESIGN.md) | Module or data contract | 26 | = |
| [`android/core/fusion/confidence/CONFIDENCE_CALIBRATION.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/confidence/CONFIDENCE_CALIBRATION.md) | Module or data contract | 21 | = |
| [`android/core/fusion/covariance/COVARIANCE_DESIGN.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/fusion/covariance/COVARIANCE_DESIGN.md) | Module or data contract | 33 | = |
| [`android/core/maps/renderer/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/maps/renderer/README.md) | Module or data contract | 63 | = |
| [`android/core/maps/search/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/maps/search/README.md) | Module or data contract | 78 | = |
| [`android/core/sensors/capabilities/CAPABILITY_COMPARISON.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/capabilities/CAPABILITY_COMPARISON.md) | Module or data contract | 9 | = |
| [`android/core/sensors/capture/DEVICE_TIMING_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/capture/DEVICE_TIMING_REPORT.md) | Evidence or protocol | 10 | = |
| [`android/core/sensors/health/HEALTH_TRANSITION_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/health/HEALTH_TRANSITION_REPORT.md) | Evidence or protocol | 47 | = |
| [`android/core/sensors/timeline/TIMELINE_FIXTURES.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/sensors/timeline/TIMELINE_FIXTURES.md) | Evidence or protocol | 10 | = |
| [`android/core/storage/history/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/history/README.md) | Module or data contract | 15 | = |
| [`android/core/storage/regions/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/regions/README.md) | Module or data contract | 100 | = |
| [`android/core/storage/transfer/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/storage/transfer/README.md) | Module or data contract | 85 | = |
| [`android/core/voice/MAYURA.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/MAYURA.md) | Module or data contract | 33 | = |
| [`android/core/voice/OFFLINE_FALLBACK.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/core/voice/OFFLINE_FALLBACK.md) | Module or data contract | 25 | = |
| [`android/feature/diagnostics/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/diagnostics/README.md) | Module or data contract | 14 | = |
| [`android/feature/driving/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/driving/README.md) | Module or data contract | 46 | = |
| [`android/feature/preview/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/preview/README.md) | Module or data contract | 83 | = |
| [`android/feature/region-manager/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/region-manager/README.md) | Module or data contract | 85 | = |
| [`android/feature/summary/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/summary/README.md) | Module or data contract | 8 | = |
| [`android/feature/voice-search/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/android/feature/voice-search/README.md) | Module or data contract | 8 | = |
| [`datasets/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/README.md) | Module or data contract | 10 | = |
| [`datasets/manifests/holdout/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/manifests/holdout/README.md) | Module or data contract | 20 | = |
| [`datasets/manifests/holdout/SEALED_HOLDOUT_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/manifests/holdout/SEALED_HOLDOUT_REPORT.md) | Evidence or protocol | 20 | = |
| [`datasets/manifests/pilot/PILOT_INVENTORY_TEMPLATE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/manifests/pilot/PILOT_INVENTORY_TEMPLATE.md) | Module or data contract | 35 | = |
| [`datasets/manifests/pilot/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/manifests/pilot/README.md) | Module or data contract | 19 | = |
| [`datasets/schemas/archive/TRIP_ARCHIVE_SCHEMA.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/schemas/archive/TRIP_ARCHIVE_SCHEMA.md) | Module or data contract | 61 | = |
| [`datasets/schemas/consent/CONSENT_VERIFICATION_CASES.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/schemas/consent/CONSENT_VERIFICATION_CASES.md) | Module or data contract | 49 | = |
| [`datasets/schemas/consent/DATA_SOURCE_DECISION_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/schemas/consent/DATA_SOURCE_DECISION_MATRIX.md) | Module or data contract | 47 | = |
| [`datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md) | Module or data contract | 85 | = |
| [`datasets/schemas/consent/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/datasets/schemas/consent/README.md) | Module or data contract | 22 | = |
| [`docs/APP_FLOW.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/APP_FLOW.md) | Design or scope | 32 | = |
| [`docs/BACKEND_DATABASE_SCHEMA.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/BACKEND_DATABASE_SCHEMA.md) | Design or scope | 32 | = |
| [`docs/DEVELOPMENT_QUALITY_GUIDE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/DEVELOPMENT_QUALITY_GUIDE.md) | Design or scope | 37 | = |
| [`docs/DOCUMENTATION_INDEX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/DOCUMENTATION_INDEX.md) | Design or scope | 33 | = |
| [`docs/IMPLEMENTATION_PLAN.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/IMPLEMENTATION_PLAN.md) | Design or scope | 23 | = |
| [`docs/PRD.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/PRD.md) | Design or scope | 55 | = |
| [`docs/REPOSITORY_STRUCTURE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/REPOSITORY_STRUCTURE.md) | Design or scope | 52 | = |
| [`docs/REQUIREMENT_TRACEABILITY_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/REQUIREMENT_TRACEABILITY_MATRIX.md) | Design or scope | 33 | = |
| [`docs/RESEARCH_FEASIBILITY_RISKS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/RESEARCH_FEASIBILITY_RISKS.md) | Design or scope | 41 | = |
| [`docs/SYSTEM_DESIGN.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/SYSTEM_DESIGN.md) | Design or scope | 47 | = |
| [`docs/TECH_STACK_DECISION_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/TECH_STACK_DECISION_MATRIX.md) | Design or scope | 19 | = |
| [`docs/TRD.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/TRD.md) | Design or scope | 47 | = |
| [`docs/UI_UX_DESIGN_BRIEF.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/UI_UX_DESIGN_BRIEF.md) | Design or scope | 72 | = |
| [`docs/api/SARVAM_API_INTEGRATION.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/api/SARVAM_API_INTEGRATION.md) | Design or scope | 109 | = |
| [`docs/api/SARVAM_COMPATIBILITY.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/api/SARVAM_COMPATIBILITY.md) | Design or scope | 41 | = |
| [`docs/architecture/DATABASE_ARCHITECTURE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/architecture/DATABASE_ARCHITECTURE.md) | Design or scope | 34 | = |
| [`docs/architecture/OFFLINE_SYNC_ARCHITECTURE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/architecture/OFFLINE_SYNC_ARCHITECTURE.md) | Design or scope | 18 | = |
| [`docs/architecture/SARVAM_AI_INTEGRATION_ARCHITECTURE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/architecture/SARVAM_AI_INTEGRATION_ARCHITECTURE.md) | Design or scope | 57 | = |
| [`docs/authentication/AUTH_FLOW.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/authentication/AUTH_FLOW.md) | Design or scope | 24 | = |
| [`docs/authentication/GOOGLE_AUTHENTICATION.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/authentication/GOOGLE_AUTHENTICATION.md) | Design or scope | 23 | = |
| [`docs/contracts/motion/PREPROCESSING_AND_MODEL_CONTRACT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/contracts/motion/PREPROCESSING_AND_MODEL_CONTRACT.md) | Design or scope | 90 | = |
| [`docs/contracts/navigation/POSE_MEASUREMENT_AND_GUIDANCE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/contracts/navigation/POSE_MEASUREMENT_AND_GUIDANCE.md) | Design or scope | 94 | = |
| [`docs/contracts/sensors/SENSOR_TIMESTAMPS_AND_COORDINATES.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/contracts/sensors/SENSOR_TIMESTAMPS_AND_COORDINATES.md) | Design or scope | 131 | = |
| [`docs/contracts/trip/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/contracts/trip/README.md) | Design or scope | 94 | = |
| [`docs/contracts/trip/REVIEW.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/contracts/trip/REVIEW.md) | Design or scope | 26 | = |
| [`docs/coverage/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/coverage/README.md) | Design or scope | 32 | = |
| [`docs/coverage/REVIEW.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/coverage/REVIEW.md) | Design or scope | 40 | = |
| [`docs/coverage/RIGHTS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/coverage/RIGHTS.md) | Design or scope | 32 | = |
| [`docs/database/DATABASE_DESIGN.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/database/DATABASE_DESIGN.md) | Design or scope | 27 | = |
| [`docs/database/DATABASE_SCHEMA.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/database/DATABASE_SCHEMA.md) | Design or scope | 21 | = |
| [`docs/database/DATA_DICTIONARY.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/database/DATA_DICTIONARY.md) | Design or scope | 26 | = |
| [`docs/database/DATA_LIFECYCLE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/database/DATA_LIFECYCLE.md) | Design or scope | 19 | = |
| [`docs/database/ER_DIAGRAM.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/database/ER_DIAGRAM.md) | Design or scope | 51 | = |
| [`docs/development/DATABASE_SETUP.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/development/DATABASE_SETUP.md) | Planning history | 32 | = |
| [`docs/development/ISSUE_PROPOSALS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/development/ISSUE_PROPOSALS.md) | Planning history | 111 | = |
| [`docs/development/REPOSITORY_AUDIT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/development/REPOSITORY_AUDIT.md) | Planning history | 77 | = |
| [`docs/field/FIELD_TRIAL_PROTOCOL.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/field/FIELD_TRIAL_PROTOCOL.md) | Evidence or protocol | 65 | = |
| [`docs/release/OFFLINE_NOTICES_AND_ATTRIBUTIONS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/release/OFFLINE_NOTICES_AND_ATTRIBUTIONS.md) | Evidence or protocol | 35 | = |
| [`docs/release/PUBLICATION_BLOCKERS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/release/PUBLICATION_BLOCKERS.md) | Evidence or protocol | 31 | = |
| [`docs/release/SUPPORT_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/release/SUPPORT_MATRIX.md) | Evidence or protocol | 44 | = |
| [`docs/security/DATA_SECURITY.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/security/DATA_SECURITY.md) | Design or scope | 16 | = |
| [`docs/security/SARVAM_API_KEY_MANAGEMENT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/security/SARVAM_API_KEY_MANAGEMENT.md) | Design or scope | 35 | = |
| [`docs/validation/device-audit/DEVICE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/device-audit/DEVICE.md) | Evidence or protocol | 23 | = |
| [`docs/validation/device-audit/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/device-audit/README.md) | Evidence or protocol | 66 | = |
| [`docs/validation/epics/EPIC-06_OFFLINE_REGIONS_AND_ROAD_MATCHING.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/epics/EPIC-06_OFFLINE_REGIONS_AND_ROAD_MATCHING.md) | Evidence or protocol | 72 | = |
| [`docs/validation/field/FIELD_COHORT_LEDGER.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/field/FIELD_COHORT_LEDGER.md) | Evidence or protocol | 43 | = |
| [`docs/validation/performance/PERFORMANCE_EVALUATION_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/performance/PERFORMANCE_EVALUATION_REPORT.md) | Evidence or protocol | 72 | = |
| [`docs/validation/performance/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/performance/README.md) | Evidence or protocol | 36 | = |
| [`docs/validation/qualification/QUALIFICATION_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/docs/validation/qualification/QUALIFICATION_REPORT.md) | Evidence or protocol | 66 | = |
| [`ml/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/README.md) | Module or data contract | 34 | Δ |
| [`ml/scripts/car-experiments/COMPARISON_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/car-experiments/COMPARISON_REPORT.md) | Evidence or protocol | 32 | = |
| [`ml/scripts/car-experiments/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/car-experiments/README.md) | Module or data contract | 20 | = |
| [`ml/scripts/export/EXPORT_COMPARISON_REPORT.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/export/EXPORT_COMPARISON_REPORT.md) | Evidence or protocol | 109 | = |
| [`ml/scripts/export/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/scripts/export/README.md) | Module or data contract | 41 | = |
| [`ml/src/data/splits/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/splits/README.md) | Module or data contract | 26 | = |
| [`ml/src/data/sync/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/sync/README.md) | Module or data contract | 87 | = |
| [`ml/src/data/windows/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/data/windows/README.md) | Module or data contract | 59 | = |
| [`ml/src/evaluation/promotion/PROMOTION_DECISION_TABLE.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/evaluation/promotion/PROMOTION_DECISION_TABLE.md) | Module or data contract | 39 | = |
| [`ml/src/models/tcn/MODEL_CARD.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/ml/src/models/tcn/MODEL_CARD.md) | Module or data contract | 22 | = |
| [`tools/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/README.md) | Module or data contract | 9 | = |
| [`tools/pack-builder/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/pack-builder/README.md) | Module or data contract | 42 | = |
| [`tools/pack-delivery/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/pack-delivery/README.md) | Module or data contract | 101 | = |
| [`tools/replay/baselines/BASELINE_RESULTS.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/replay/baselines/BASELINE_RESULTS.md) | Evidence or protocol | 17 | = |
| [`tools/replay/trip/TRIP_REPLAY_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/replay/trip/TRIP_REPLAY_MATRIX.md) | Module or data contract | 11 | = |
| [`tools/routing-evaluation/README.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/routing-evaluation/README.md) | Module or data contract | 24 | = |
| [`tools/routing-evaluation/ROUTING_BENCHMARK_MATRIX.md`](https://github.com/sumittiwari1302/AeroNavis-/blob/cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3/tools/routing-evaluation/ROUTING_BENCHMARK_MATRIX.md) | Module or data contract | 42 | = |
