# Car MVP release review · #63

## Current working tree · HOLD

See the [latest validation record](../../../docs/reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md) and [publication blockers](../../../docs/release/PUBLICATION_BLOCKERS.md). The app enables release host tests explicitly. The coordinator suite consumes the same eligibility table as the offline audit. Run the following from android after assembly with ANDROID_HOME set to the SDK containing Build Tools 36.0.0.

```sh
python3 app/release/check_baseline.py app/build/outputs/apk/debug/*.apk
python3 app/release/check_baseline.py --release app/build/outputs/apk/release/*.apk
```

The second command inspects the compiled manifest, offline notice bytes and release asset allowlist. It intentionally rejects unreviewed additions, including the pilot packs. It does not qualify a signer, certify backup behavior or establish that navigation works. The hash manifests below describe earlier candidates only.

## Historical build review

The previous candidate record below remains historical. The cc1857a-based working tree built a debug APK and an unsigned release APK. See the [validation record](../../../docs/reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md) for commands and SHA-256. Use `shasum -a 256 -c android/app/release/remediation-inputs.sha256` from the root. The older inputs.sha256 diverges on the app build, guidance limits and privacy notice. This new manifest covers the same ten inputs only. It does not attest to a complete signed build.

On an isolated offline Android 11 ARM emulator, installed pilot-1 then pilot-2. The active synthetic manifest digests were respectively `04eb19e5d985c8a72f1087720ebe31b1909b72998d7b573e584d0bf821f2ae5c` and `88ac095d5f99dea464b2b5534b903d71a82f5f38db4ba4d38cbc1a18e3cb090c`. Stopped the app, moved the disposable pilot-2 search index aside, and reopened offline. Region management reported Ready offline for pilot-1. The three instrumentation tests passed again. The sequence-floor guarantee was exercised by repository tests, not independently queried on the emulator. No signed release was installed. No public rollout, provider traffic or physical validation is authorized by this evidence.


**HOLD · 2026-12-28 · keep #70 open.** No release APK or physical journey was available. The offline host regression checks passed after correcting two stale test expectations. Production history compilation remains blocked. Host passes cannot authorize publication.

Review owner @rudraabhishek-collab · assigned reviewer @shahkhushi0307 · **peer review pending**. Attach this record and the replacement evidence to #70. Require an explicit reviewer decision against the same artifact before changing HOLD. Any failed, missing or stale gate keeps the decision on HOLD.

## Candidate and evidence index

- Source `20f37ec02b8eb28c0f40613bf03c886964eacbac` plus the #63 test changes. Android 0.1.0 (1). APK SHA-256, signing identity, device/API and approved pack are **unavailable**. [Input hashes](inputs.sha256) version the build definition, demo archives, policy, limits, qualification and the three bundled notices (privacy, terms, attribution). Recheck hashes from the repository root before replay.
- Synthetic local-demo pack `in-del-pragati-v1`, pilot-1 sequence 1, schema 1.0.0, graph builder 0.1.0, `synthetic-car-graph-v1`, graph SHA-256 `7346ba2e68404a99cb0a12000a792d75671aac52faab6c4e59137179b84c40ec`. Pilot-2 exercises updates. Neither archive qualifies a field region.
- [#53 decision](../../../ml/src/evaluation/promotion/PROMOTION_DECISION_TABLE.md) omits all optional models. [#60 eligibility](../../../docs/validation/qualification/eligibility_table.json) v1.0.0 holds entry, mid and flagship at 0 s in open sky, urban tunnels and forks. Zero physical samples. [#62 support](../../../docs/release/SUPPORT_MATRIX.md) and [notices](../../../docs/release/OFFLINE_NOTICES_AND_ATTRIBUTIONS.md) remain subject to [publication blockers](../../../docs/release/PUBLICATION_BLOCKERS.md).

### Observations on macOS, Temurin 25.0.3, Gradle 9.1.0

| Gate and expected result | Redacted observation |
| --- | --- |
| Import, reopen, find a local destination, preview, drive, miss a turn, lose fixes, recover and stop offline | `releaseJourney` passed 13 tests including the policy and limit checks below. `previewWrongTurnRecoveryStopAndRestart` reopened the Room catalog, selected Pragati Maidan, previewed B to A, paused before rerouting via D–C–A, showed the last fix without distance after 3 s, resumed on reliable fixes and arrived. Stop detached the controller, cleared the route and released the lease. A fresh controller had no journey and rejected the old ID. Synthetic fixes and catalog reopen only. |
| Ambiguous exits pause, restricted tiers stay disabled | #61 boundary tests passed. The test loaded all nine #60 combinations into the limit table and verified pause at loss and with conflicting roads, including an unknown tier. Unsupported device with no model stayed baseline with or without a promoted candidate. This tests policy in isolation. No production use of `GuidanceLimitTable` was found in this revision. |
| Local UI and recovery remain usable offline | Region manager 7, search 9, preview 9 and driving 4 passed under network denial, including import/restart/removal and interrupted update resume. Storage 9 passed separately with child-process crashes (see rollback). Qualification 6 and trip replay 2 passed. |
| Summary and notices available, deletion clears history | [#57 host audit](../../../docs/validation/device-audit/README.md) passed 15 assertions including bundled notices. In-memory DAO recorded 0 rows by default, 1 with opt-in and 0 after clear in both voice modes. Intercepted voice requests carried no test session marker. This does not verify production Room or OS retention. |
| Regression suite stays green | Coordinator `offlineTest` passed 11 tests including overlapping journey coverage. Two initial Mayura failures exposed stale assumptions about #142. The rerun verified exact offline cache hits, English on a miss, no offline request, suppressed retries and recovery after the 30 s cooldown using a fake clock. Production voice behavior is unchanged. No live translation request was required. |

### Reproduction

Run each check independently from the repository root with warmed dependencies. Only the macOS `offlineTest` and `releaseJourney` JVMs below explicitly deny network via sandbox-exec. Gradle offline mode alone restricts dependency resolution.

```sh
shasum -a 256 -c android/app/release/inputs.sha256
python3 -m unittest discover docs/validation/qualification
python3 -m unittest discover tools/replay/trip
cd android
./gradlew --offline --configure-on-demand -I app/release/release.gradle :trip-coordinator-tests:releaseJourney
./gradlew --offline --configure-on-demand --continue :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest
./gradlew --offline --configure-on-demand :core:storage:regions:test --rerun-tasks
./gradlew --offline --configure-on-demand -I ../docs/validation/device-audit/audit.gradle :device-audit:audit
python3 ../docs/validation/device-audit/check.py
./gradlew --offline --configure-on-demand --continue :core:storage:history:test :feature:summary:test
./gradlew --offline --configure-on-demand :app:assembleRelease
```

## Rollback to a verified region

1. Stop guidance, confirm the session is inactive and release map readers. Block new starts during recovery. Record the region, active manifest and graph hashes and highest accepted sequence. Preserve the catalog and previous verified files.
2. Interrupt staging or activation on a disposable device. Relaunch offline and let the repository reconcile. Pin the active snapshot and verify its signed manifest, graph, search and credits together. In `RegionRepositoryTest.actualProcessDeathAtEachBoundary`, death after move or before commit reopened v1. After commit it reopened the complete v2.
3. For a corrupt current snapshot, reopen and verify quarantine. In `corruptCurrentFallsBackWithoutDowngrade`, damaged v2 search data selected verified v1 and retained sequence floor 2. Reinstalling sequence 2 was rejected. Do not edit pointers, clear the floor or sideload an older pack.
4. Repeat offline search and preview on the recovered snapshot. If no verified snapshot remains, keep guidance unavailable and obtain a signed repair above the floor. Record the before/after digests, checkpoint and result. Escalate any mixed assets or failed recovery to @rudraabhishek-collab and keep HOLD.

## Outstanding gates and owners

| Owner | Evidence required to clear HOLD |
| --- | --- |
| @rudraabhishek-collab | Provide SDK and clean device, build and identify the release APK, repeat the complete journey below and rerun the offline regression suite on that revision. Supply #58 release performance evidence. |
| @shahkhushi0307 | #52/#56 history KSP rejected non-suspend JVM DAO methods, blocking summary tests. Restore production tests. Resolve #57 history toggle semantics and 160% portrait notice wrapping, verify TalkBack, summary, deletion and notices. Requalify #60 after physical evidence. |
| @sumittiwari1302 | Confirm #61 shell wiring and fail-closed routing with ambiguous exits on the candidate. Complete #59 mounted trials. Review release manifest, permissions, network capture, signing, logs, crash attachments, backup and device transfer with #57. Obtain privacy contact and legal/attribution approvals under #62. |

### Required device rerun · unexecuted

1. Record APK hash, signer, OS/API tier, approved pack and graph hashes, model absence, eligibility and notice hashes. Start with cleared app data on a clean test device. Import the approved pack, deny network, restart and monitor egress.
2. Search, preview, start as guest and miss a turn on a controlled route. Expect a verified reroute only after reliable evidence. Remove fixes at an ambiguous exit. Expect pause without a precise cue or estimated continuation. Restore fixes and confirm recovery before instructions resume.
3. Stop, inspect the summary and all three notices offline. Check that no active session, foreground notification, sensor subscription or trip resumes after restart. Verify default history is empty. Repeat with opt-in, delete history and the region, restart and verify absence. Follow the [physical audit](../../../docs/validation/device-audit/DEVICE.md).
4. Reimport the approved pack, repeat the rollback checkpoints and repeat loss on an unsupported tier without a model. Require baseline only and zero unauthorized egress. Attach redacted expected/observed results and reviewer sign-off. Exclude coordinates, private drives, tokens and device identifiers.
