# Test and accuracy validation

## Remediation update · 29 December 2026 · local changes only

All results in this section refer to the local remediation tree, not GitHub. Earlier logs below describe the unmodified baseline. Gradle ran in a private disposable copy populated from tracked and new source files, excluding bin directories, reports and the pre-existing generated v1 Room schema. Gradle clean ran there only. Java 25, Gradle 9.1.0, Android platform 36 and build tools 36.0.0. A fresh run needs the Android SDK and a populated Gradle cache or an online dependency resolution pass. The auxiliary host runners use macOS sandbox-exec.

Final comparison found byte-for-byte agreement for 163 Android Kotlin, Java, XML and Gradle files between the workspace and the isolated copy. The 97 paths in the audit inventory match the local edits and additions after excluding generated bin output and the prior Room v1 schema. All ten remediation input checksums passed.

### Executed commands

```sh
cd android
./gradlew --configure-on-demand --continue --max-workers=2 --offline clean
./gradlew --configure-on-demand --continue --max-workers=2 --offline -I app/release/release.gradle -I ../docs/validation/device-audit/audit.gradle :trip-coordinator-tests:releaseJourney :device-audit:audit :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :core:storage:regions:test :core:storage:transfer:test :feature:diagnostics:test :feature:voice-search:test :core:storage:history:test :feature:summary:test testDebugUnitTest assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest lint
./gradlew --configure-on-demand --continue --max-workers=2 --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
cd ..
python -m pytest -q -ra
ruff check .
python -m pip check
python -m pip_audit --path "$VIRTUAL_ENV/lib/python3.12/site-packages" --timeout 8 --progress-spinner off
python -m ml.scripts.export.export_litert --output-dir "$TMPDIR/aeronavis-export"
python docs/validation/device-audit/check.py
python docs/validation/field/audit_field_cohort.py
shasum -a 256 -c android/app/release/remediation-inputs.sha256
git diff --check
```

- Baseline failures included missing SDK, seven Room processor errors and a missing runtime dependency on clean host tests. Later iterations caught four fixture failures after jump gating, a watermark regression and a malformed Kotlin default argument. All were corrected. One temporary platform extraction needed restoring from the verified SDK packages after a session pause.
- Final combined build passed in 2m55s with 637 actionable tasks, 588 executed and 49 up to date. All seven debug lint reports were clean. The debug-only summary return flow and opt-in emulator test were subsequently rebuilt with app lint, 285 actionable tasks, successful. Unsigned release SHA-256 `e0648b665860367eb216350ef877f663a45ba1f72d65e74a42d8f845637f5376`. Final debug SHA-256 `a6d0998f59bc8633f7910575e91c7f7041dc44dc9d4ad8b4cc715157d76e6c60`. No release signing or release device run.
- Gradle XML reports contain 146 passing tests with zero failures, errors or skips. Fusion 28, app 25, voice 18, sensors 15, navigation 12, transfer 11, regions 9, history 7, diagnostics 5, summary 5, router 4, voice search 4 and renderer 3. Separate JUnit invocations passed 15 device-audit host tests, 15 releaseJourney, 7 region manager, 9 search, 9 preview, 4 driving and 13 coordinator tests. These include overlapping suites. Do not sum them as unique tests.
- Warnings remain for host native access by SQLite and Skiko, one Windows-incompatible Kotlin test name and unstripped graphics, MapLibre and SQLite native libraries. Review toolchain and packaging before distribution. Historical checksum mismatch on three changed inputs is documented in [release review](../../android/app/release/README.md). The replacement ten-entry manifest passed.
- Python 3.12 returned 126 passed plus 47 subtests with no skips. Ruff and pip check passed. pip-audit found no known vulnerabilities in the scanned Python environment. Android dependency vulnerability coverage remains unverified. The repository privacy script observed nine excluded domains in each backup mode, no main INTERNET permission, debug INTERNET present and no logging indicators in its scan. Its stored 216 observations still include eight unnamed and two bad callback or hidden cases. The script reads historical captures. It is not a fresh TalkBack run.
- The synthetic export on macOS ARM64 with TensorFlow 2.22.1 and ai-edge-litert 2.5.0 compared 25 windows. Float32 passed. INT8 reached zero sigma, max absolute sigma error 4.618114 m/s vs 0.15, sigma RMSE 0.970037 vs 0.05 and 26.544174 m maximum synthetic trajectory divergence vs 2.0. Result REJECT_INT8_HOLD_BASELINE. These are export residuals, not driving accuracy. The field ledger returned HOLD with zero qualifying trips. The backend tests used ASGI and mocked upstream transport. No live key or provider traffic was required.

### Offline Android emulator verification

Use a disposable ARM64 API 30 AOSP emulator named CoreTest with GPS and sensors enabled. Target only that serial. The test requires the installed debug pilot and expressly enabled mock locations. The emulator has no default network. Before the mock test, use Manage offline maps to install pilot-1. The opt-in test deliberately skips on other devices or without its argument. Restore appops even after failure.

```sh
export ANDROID_SERIAL=emulator-5584
cd android/app/build/outputs/apk
adb install -r debug/app-debug.apk
adb install -r -t androidTest/debug/app-debug-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell am start -W -S -n org.aeronavis.app/.MainActivity
# On a fresh emulator, install the synthetic sample from Manage offline maps.
adb shell appops set org.aeronavis.app android:mock_location allow
adb shell am instrument -w -e syntheticPilot true org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
adb shell appops set org.aeronavis.app android:mock_location default
```

The first two tests passed in 2.267 s. The extended three passed in 14.449 s and again in 15.093 s after corrupt-index rollback. The suite checks opening the history UI, recreation and notification stop, then a GPS test provider with elapsed timestamps. It observes guidance at B, pause without a cue during loss, no resumption on the first two independent fixes and recovery on the third, followed by Stop and the completion screen. The test provider exists only in androidTest. Emulator console geo fix initially reported a timestamp far ahead of elapsed time. Guidance stayed paused. No production gate was relaxed.

Manual emulator checks verified default-off history, persistence of opt-in, an opted-in stop with unknown time, a saved record after cold restart, deletion and an empty list after another restart. Search for Market returned no result, consistent with the one-entry name index. Pragati returned Pragati Maidan and a B–C–A preview with synthetic costs 1 m and 2 m. Artwork spans kilometres. Do not use the distances for navigation. The host-only trip fixture uses compact junctions for physically plausible one-second steps. See [release rollback](../../android/app/release/README.md) and [emulator observations](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md). Neither physical GNSS nor mounted drift was measured.


## Original audit snapshot


29 December 2026 · isolated GitHub source archive of `cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3` (develop). No private environment file or field traces copied. No emulator, adb, configured SDK, physical reference or live provider session. The fork differs as detailed in the [main audit](AERONAVIS_COMPREHENSIVE_CODEBASE_AUDIT.md). All counts below describe invocations. Overlapping suites must not be added.

## Build ledger

macOS, Temurin 25.0.3, Gradle wrapper 9.1.0. From snapshot `android/`, prepend `./gradlew --offline --configure-on-demand --continue` to each argument list in the table. Android cache offline mode only restricts dependency resolution. The six explicit Exec targets use macOS sandbox-exec network denial. A blocked configuration has no executed tests and no inferred skip count.

| Run | Gradle arguments | Observed |
|---|---|---|
| 1 | `testDebugUnitTest` | BLOCKED · SDK location not found before execution |
| 2 | `:app:assembleDebug` | BLOCKED · SDK location not found before execution |
| 3 | `:app:assembleRelease` | BLOCKED · SDK location not found before execution |
| 4 | `:app:lintDebug` | BLOCKED · SDK location not found before execution |
| 5 | `:app:assembleDebugAndroidTest` | BLOCKED · SDK location not found before execution |
| 6 | `-I app/release/release.gradle :trip-coordinator-tests:releaseJourney :trip-coordinator-tests:offlineTest :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest` | FAIL on clean archive. Driving 4 pass, search, region and preview each report one JUnit initialization failure. Journey 13 run / 7 failed, coordinator offline 11 run / 7 failed. Missing transfer classes. |
| 7 | `:core:storage:regions:test :core:storage:transfer:test :core:maps:search:test :feature:region-manager:test :feature:preview:test :feature:driving:test :feature:diagnostics:test :trip-coordinator-tests:test` | PASS · 89 passed, 0 failed, 0 skipped across eight targets. Scoped JVM build produces runtime jars. |
| 8 | `:core:storage:history:test :feature:summary:test` | FAIL · history:kspKotlin rejects seven synchronous Room DAO methods. Unused nowUtcMs and sessionId diagnostics. Neither history nor summary test body ran. |
| 9 | `:feature:voice-search:test` | PASS · 4 passed, 0 failed, 0 skipped. |
| 10 | `-I ../docs/validation/device-audit/audit.gradle :device-audit:audit` | PASS · JUnit OK (15 tests), isolated in-memory audit. |
| 11 | `-I app/release/release.gradle :trip-coordinator-tests:releaseJourney :trip-coordinator-tests:offlineTest :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest` | PASS on warm build. Journey 13, coordinator offline 11, region 7, search 9, preview 9, driving 4. Zero failures. JUnitCore reports no separate skip total. |

Reproduce run 6 on a fresh archive before run 7. In particular `NoClassDefFoundError: org/aeronavis/storage/transfer/RegionTransfer$SignatureVerifier`, `ArchiveSource` and `RegionTransfer$Failure` appear before the transfer JAR is built. Runtime classpaths are read inside doFirst, while explicit dependencies only build testClasses. Verify a task dependency correction from an empty project build directory. Do not rely on the warm result alone.

Kotlin warned of an always-true condition at GnssMeasurementFuser.kt:60 and a deprecated URL constructor at SaarasTranscribeClient.kt:50. SQLite native loading emitted JDK restricted-access warnings. Address the redundant course guard, validate URI before conversion, and test the SQLite driver against the supported JDK. No warning establishes device failure.

[Android CI run 52356318620](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356318620) passed at `9d38c91` using Java 21 and API 36. Its combined step runs `./gradlew --no-daemon clean :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug`. This builds a test APK. It does not run a device or the whole module graph. No CI pass inferred for a different SHA.

### Supplemental Kotlin verification

In an external scratch directory D, used `./gradlew --offline --configure-on-demand -I "$D/host.gradle" :trip-coordinator-tests:test` twice. The temporary init script below expands the existing coordinator harness to compile pure Kotlin tests without Android framework adapters. It changes no repository file. First run added two probes, second added a third. All assertions passed. Inspect the printed values below for failed behavioral invariants. No comparison probe asserts unsafe behavior as correct. XML is the evidence source for the supplemental run. The fixture output values below are redacted and independent of the host path.

```groovy
gradle.beforeProject { p ->
 if(p.path==':trip-coordinator-tests') p.afterEvaluate {
 def k=p.kotlin.sourceSets.test.kotlin
 k.srcDirs('../../../core/fusion/src/test/kotlin','../../../core/sensors/src/test/kotlin','../../../core/maps/router/src/test/kotlin','../../../core/navigation/src/test/kotlin',new File(p.rootDir.parentFile.parentFile,'probe'))
 k.include('com/aeronavis/core/sensors/**','org/aeronavis/app/research/**','org/aeronavis/app/motion/**','org/aeronavis/app/ManifestTest.kt','com/aeronavis/app/trip/assistance/**')
 k.exclude('**/SensorCaptureAdapter.kt','**/AndroidCapabilityAdapter.kt','**/AndroidThermalAdapter.kt')
 p.tasks.test.workingDir=p.rootProject.file('app')
 }
}
```

Put this file at `$D/probe/com/aeronavis/core/fusion/AuditTest.kt`, with snapshot root `$D/up`. Check XML system-out under `android/app/trip/coordinator/build/test-results/test/`.

```kotlin
package com.aeronavis.core.fusion
import com.aeronavis.core.fusion.nominal.*
import com.aeronavis.core.fusion.measurements.*
import com.aeronavis.core.navigation.quality.*
import org.junit.Test
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.fusion.covariance.*
class AuditTest {
 val state=NominalState(0,EnuOrigin(0.0,0.0,0.0),DoubleArray(3),DoubleArray(3),doubleArrayOf(1.0,0.0,0.0,0.0))
 @Test fun checkPhysics(){
  var s=state
  val p=NominalPosePropagator()
  for(i in 1..100) s=p.propagate(s,i*10000000L,doubleArrayOf(2.0,0.0,9.80665),DoubleArray(3))
  println("MOTION "+s.positionEnu.toList()+" "+s.velocityEnu.toList())
  check(kotlin.math.abs(s.positionEnu[0]-1)<1e-10)
 }
 @Test fun inspect(){
  for((t,x) in listOf(1L to 0.0,0L to Double.NaN,0L to 10.0)){
   val result=GnssMeasurementFuser().fuse(state,0,doubleArrayOf(1.0,1.0),GnssCandidate(t,doubleArrayOf(x,0.0),1.0))
   println("GATE "+result.second+" "+result.first.positionEnu.toList())
  }
  val q=GnssQualityStateMachine()
  q.onObservation(0,0,true,1.0)
  q.tick(3000000000L)
  repeat(3){ println("REPEAT "+q.onObservation(4000000000L,4000000000L,true,1.0)) }
 }

 @Test fun routeAndCov(){
   val edges=listOf(GraphEdge("S","A",1.0),GraphEdge("S","B",2.0),GraphEdge("B","A",1.0),GraphEdge("A","T",1.0))
   fun route(es:List<GraphEdge>,b:Set<Pair<String,String>>) = LocalCarRouter(setOf("S","A","B","T"),es,b).submitRequest(RouteRequest("r",1,"v","S","T"))
   println("BAN "+route(edges,setOf("S->A" to "A->T")))
   println("PARALLEL "+route(listOf(GraphEdge("S","T",10.0),GraphEdge("S","T",1.0)),emptySet()))
   val p=CovarianceMatrix15(DoubleArray(225))
   p[0,1]=1.0
   p[1,0]=1.0
   println("PSD "+p.validate())
 }
}
```

The latest XML set contains 161 methods across 38 suites, including the three probes. That gives 158 repository test methods in this JVM selection. The final coordinator XML includes the extra source sets. Other modules are the standard JVM tasks. Counts below are per latest suite file. The three AuditTest methods include observational probes. They are excluded from product tests.
| Class | Run | Failures | Errors | Skipped |
|---|---|---|---|---|
| PerDeviceAssistancePolicyTest | 3 | 0 | 0 | 0 |
| AuditTest | 3 | 0 | 0 | 0 |
| VehicleYawVerifierTest | 3 | 0 | 0 | 0 |
| RestAlignmentEstimatorTest | 3 | 0 | 0 | 0 |
| CarMotionConstraintTest | 4 | 0 | 0 | 0 |
| HorizontalConfidenceTest | 4 | 0 | 0 | 0 |
| ErrorStateCovarianceTest | 4 | 0 | 0 | 0 |
| CorrelatedModelAdapterTest | 2 | 0 | 0 | 0 |
| GnssMeasurementFuserTest | 3 | 0 | 0 | 0 |
| NominalPosePropagatorTest | 3 | 0 | 0 | 0 |
| LocalCarRouterTest | 3 | 0 | 0 | 0 |
| GuidancePolicyEngineTest | 3 | 0 | 0 | 0 |
| GuidanceLimitsTest | 2 | 0 | 0 | 0 |
| RoadHypothesisScorerTest | 2 | 0 | 0 | 0 |
| GnssQualityStateMachineTest | 3 | 0 | 0 | 0 |
| CapabilityEvaluatorTest | 3 | 0 | 0 | 0 |
| SensorCaptureTest | 2 | 0 | 0 | 0 |
| SensorHealthMonitorTest | 6 | 0 | 0 | 0 |
| SensorTimelineTest | 3 | 0 | 0 | 0 |
| MayuraTranslatorTest | 4 | 0 | 0 | 0 |
| SaarasDestinationSearchTest | 3 | 0 | 0 | 0 |
| VoiceEndToEndIntegrationTest | 1 | 0 | 0 | 0 |
| VoiceNavigationCoordinatorTest | 3 | 0 | 0 | 0 |
| VoiceOfflineFallbackTest | 6 | 0 | 0 | 0 |
| ManifestTest | 2 | 0 | 0 | 0 |
| TripControllerTest | 6 | 0 | 0 | 0 |
| MotionWindowAdapterTest | 3 | 0 | 0 | 0 |
| ResearchRecorderTest | 4 | 0 | 0 | 0 |
| TripCoordinatorTest | 7 | 0 | 0 | 0 |
| TripEstimatorOwnerTest | 5 | 0 | 0 | 0 |
| DiagnosticsControllerTest | 5 | 0 | 0 | 0 |
| DrivingTest | 4 | 0 | 0 | 0 |
| LocalSearchTest | 9 | 0 | 0 | 0 |
| PreviewControllerTest | 9 | 0 | 0 | 0 |
| RegionManagerTest | 7 | 0 | 0 | 0 |
| RegionRepositoryTest | 9 | 0 | 0 | 0 |
| RegionTransferTest | 11 | 0 | 0 | 0 |
| VoiceSearchControllerTest | 4 | 0 | 0 | 0 |

### Independent observations

| Input and oracle | Observed | Interpretation |
|---|---|---|
| Identity body-to-ENU, 100 × 10 ms, (2,0,9.80665) m/s², zero gyro. After gravity cancellation x = ½at² = 1 m and v = at = 2 m/s. | x = 1, v = 2.0000000000000013, other components zero | Pass for constant input only. |
| East residual 10 m, unit prior and measurement variances. Squared normalized residual 100/2 = 50 exceeds 9.21 | Rejected with MAHALANOBIS_SPIKE_REJECTED | Correct diagonal case. |
| Observation 1 ns ahead, or NaN east innovation | Accepted with age −1, or accepted with NaN east output | Invalid. Independent fuser. Caller guards limit exposure. |
| Last accepted t=0, tick 3 s, same healthy t=4 s three times | RECOVERY, RECOVERY, GOOD | One observation counted three times. |
| Top-left covariance [[0,1],[1,0]], rest zero. Eigenvalues +1 and −1 | Valid | Invalid. Negative variance along (1,−1). |
| S→A cost 1, S→B 2, B→A 1, A→T 1, prohibit S→A→T | DISCONNECTED | S→B→A→T costs 4 and is legal. |
| Parallel S→T edges 10 then 1 | Total 1 m, maneuver 10 m | Selected edge lost. |

## Python and proxy

From the isolated root, set D to the parent directory. Python 3.12.14 with NumPy 2.5.5, Torch 2.16.0, pytest 9.2.0, FastAPI 0.170.1, httpx 0.29.0 and uvicorn 0.58.0 in the isolated environment. Excluded `sarvam_test.py` from collection because its top-level SDK invocation sends a real chat request. No keys used.

```sh
uv venv --python 3.12 "$D/venv"
uv pip install --python "$D/venv/bin/python" -r ml/requirements.txt -r backend/sarvam_proxy/requirements.txt pytest pip-audit
export PATH="$D/venv/bin:$PATH" PYTHONPATH=.
unset SARVAM_API_KEY
python -m pytest -q -ra -o 'python_files=test_*.py' --junitxml="$D/results.xml"
python -m unittest discover -s ml/tests -v
python -m unittest backend.sarvam_proxy.test_matrix backend.sarvam_proxy.test_sarvam_proxy
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/py.xml"
export PYTHONPATH=.:docs/validation/performance:docs/validation/qualification
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/all.xml"
uv pip install --python "$D/venv/bin/python" tensorflow==2.22.1 ai-edge-litert==2.5.0
PYTHONPATH=. python -m unittest discover -s ml/tests/export -v
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/final.xml"
ruff check . --statistics
ruff check . --output-format concise
pip-audit --path "$D/venv/lib/python3.12/site-packages" --timeout 8 --progress-spinner off
```

- First pytest aborted on a relative import in test_matrix.py:15. Switching to importlib alone hit missing top-level evaluate_performance and qualify_horizons modules. No passing suites credited for these runs. With the two lookup paths, 118 passed and 1 optional export skipped. Final rerun after installing optional dependencies **119 passed, 0 failed, 0 skipped**, 47 additional subtests and one TestHmacSigner collection warning (fixture has an initializer). Rename fixture to avoid discovery.
- ML unittest ran 61, 60 passed and 1 skipped before optional install. Export alone then ran 13/13. The conversion test passing includes enforcing rejection criteria. Backend 8/8 with mocked transports, including eleven language cases, supported uploads, invalid data, and catalog checks. No live calls or end-user language evaluations. Torch installed but source TCN uses NumPy.
- Ruff failed with three F401s at docs/validation/performance/evaluate_performance.py:14, ml/scripts/car-experiments/run_ledger.py:7 and tools/routing-evaluation/evaluate_routing.py:9. Remove unused imports. pip-audit returned no known findings both before (timeout 6) and after optional dependencies. This covers the resolved host packages only.
| Final pytest group | Cases |
|---|---|
| backend.sarvam_proxy.test_matrix | 6 |
| backend.sarvam_proxy.test_sarvam_proxy | 2 |
| datasets.manifests.holdout.test_seal_holdout | 3 |
| datasets.manifests.pilot.test_reconcile_pilot | 3 |
| docs.validation.field.test_audit_field_cohort | 10 |
| docs.validation.performance.test_evaluate_performance | 6 |
| docs.validation.qualification.test_qualify_horizons | 6 |
| ml.tests.archive.test_archive_reader | 7 |
| ml.tests.archive.test_recorder_compat | 2 |
| ml.tests.car_experiments.test_car_experiments | 3 |
| ml.tests.evaluation.test_promotion_gate | 5 |
| ml.tests.export.test_export_litert | 13 |
| ml.tests.splits.test_partitioner | 3 |
| ml.tests.sync.test_alignment | 11 |
| ml.tests.sync.test_archive_sync | 2 |
| ml.tests.tcn.test_causal_tcn | 4 |
| ml.tests.windows.test_sequences | 11 |
| tools.pack-builder.test_pack_builder | 4 |
| tools.replay.baselines.test_replay_baselines | 2 |
| tools.replay.trip.test_trip_replay | 2 |
| tools.routing-evaluation.test_routing_evaluation | 4 |
| validation.database.test_schema | 10 |

### Additional commands and evidence

- `python3 -u tools/pack-delivery/verify.py -v` passed one local HTTPS integration test in 12.947 s. Offline reopen verified release 1, Pragati, A–B–D–C and ODbL after faults. No commercial endpoint or real region involved.
- `python3 docs/validation/field/audit_field_cohort.py` exited 1 HOLD. Offline and connected counts are zero in open sky, tunnel, fork and thermal. Missing data is not a zero-error observation.
- `python docs/validation/device-audit/check.py` initially failed because the tarball lacks a Git index. Repeated in the snapshot with `GIT_DIR=<checkout>/.git GIT_WORK_TREE=$D/up` using the local tracked path list. 104 source/Gradle files scanned, 0 logging/crash indicators by that heuristic, 216 observations, 8 unnamed, 2 hidden or unexpected callback count, 0 touch bounds under 48 dp. The tracked path set differs from upstream by ml/requirements.txt only. No accessibility pass inferred.
- `python -` with local FastAPI ASGITransport (raise_app_exceptions=False), patched _get_api_key returning a dummy and _upstream_client returning httpx.MockTransport. POST /api/v1/voice/translate with text Test and hi-IN. HTTP 200 upstream with {} returned HTTP 200 and Test, malformed content returned HTTP 500, valid translated_text returned HTTP 200 without caller credentials. Expected controlled upstream error for both malformed cases. Direct deployment access controls remain unknown.
- `python -` direct calls below reproduced other counterexamples. The original first baseline exploration also passed a third argument to run_gnss_only and got TypeError. No claim is based on that invalid invocation.

```python
from tools.replay.baselines.replay import run_constant_velocity
from ml.src.evaluation.promotion.promotion_gate import TripPairedMetrics, evaluate_promotion_gate
from docs.validation.qualification.qualify_horizons import threshold_for_group
g = [dict(source="GNSS", measurement_time_ns=0, arrival_time_ns=2000000000,
          vel_en=[1.,0.], pos_en=[1.,2.])]
print(run_constant_velocity(g, [], [1000000000]))  # ACTIVE at (2,2) before delivery
for ids, value in [(["same"]*5, 2.), (list("abcde"), float("nan"))]:
    trips = [TripPairedMetrics(k,4.,value,1.,1.,1.,1.,0) for k in ids]
    print(evaluate_promotion_gate("audit","t","c",trips,5,True))  # PROMOTE twice
print(threshold_for_group(60,1000.,100.,False))  # 20 m, verify denominator
```

## Accuracy and missing evidence

1. Algorithm checks above cover controlled inputs. Python baseline masking and trip replay are separate implementations. The latter accepts an is_reflected label and never measures the Android classifier. Do not infer false-recovery rates. Host fixture results in the [performance report](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md) include 17.916 µs search p95 over five rows and 0.0027 ms routing p95 on five edges. These are previously reported, not measured anew on Android.
2. The [conversion comparison](../../ml/scripts/export/EXPORT_COMPARISON_REPORT.md) reports synthetic sigma collapse to zero and 26.54 m accumulated drift over 50 s. The audit ran the conversion gate. Those historical numbers are not field errors. [Qualification](../validation/qualification/eligibility_table.json) retains 0 s across all nine combinations. Never infer a usable outage window from propagation alone.
3. Count **eight blocked local validation groups** using five separate SDK commands above, one connected instrumentation group, one combined history/summary downstream group and one live provider matrix. KSP itself failed. Hardware and field campaigns are additional missing evidence, not counted as individual skipped tests. No production APK, on-device inference, measured IMU cadence, jitter, age, heading drift, route error, confidence coverage, energy, thermal, delivery latency, audio focus, pronunciation or translation-quality result exists in this run.
4. Require a versioned signed build, approved graph and fixed mount with passenger-operated synchronized independent RTK-GNSS/INS. Log elapsed measurement and arrival times, PPS offset and drift, reference quality and gaps. Exclude invalid truth. Pair offline/connected open sky, tunnel, urban forks and heat, real and masked losses separately. Include stops, ambiguous exits, slip and reacquisition outliers. Begin at five independent trips per scenario and increase per measured variance. Keep calibration and holdout separate.
5. At equal epochs before animation compare prediction with recovery, bound p95 jumps below 2 m. Compare 60 s endpoint errors to both 5% of travelled reference distance and 20 m for ≥100 m motion, shorter/stopped ≤5 m. Report vector drift, wrapped heading error, time to reacquire and resume, false turns, deviation, suppressed guidance, available fraction and trip-clustered intervals per tier. Report confidence containment lower bound and cohort sizes. Require zero false cues at ambiguous forks.
6. Per [TRD](../TRD.md) measure ≥50 cold starts and queries per tier. Targets 1 s controls, 2 s first labelled map, 250 ms search, 2 s 20 km routes at p95. Separate first fix. Trace 20 Hz poses, 30 FPS and ≤150 ms p95 display age, dropped frames, CPU, peak RSS and battery during ≥30 min. Measure thermal reduction and recovery. Time inference end-to-end ≤15 ms p95 if enabled. For each language compare confirmed names, turn direction, distance units and cancellation against bilingual review, instrument mic-to-confirmation and cue-to-speaker p95 separately.
