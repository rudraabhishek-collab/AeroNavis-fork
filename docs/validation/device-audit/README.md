# Device accessibility and navigation privacy audit · #57

**Local follow-up on 9976d9e plus changes.** The history row now has one accessible toggle and the notice controls use the available width. Host tests enforce visibility, callback counts and notice completion. See the [current validation report](../../reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md). The original screenshots, CSV files and environment notes below are historical. Physical review is still required.

**Field-test decision — HOLD.** Initially reviewed `fab9b29` and reproduced the shared evidence on clean `develop` at `7f86f3d` on 2026-12-28. Relates to #57. This is a component audit. Android device approval, private privacy review and peer sign-off remain open. Do not use these results as clearance for #58 or #62.

## Coverage and evidence

| Environment | Conditions | Result |
|---|---|---|
| macOS 27.2.1, OpenJDK 25.0.3, Gradle 9.1.0, Kotlin 2.2.10, Compose Desktop 1.8.2 | Light theme, English, density 1, 360 × 800 and 800 × 360 dp, font 100% and 160%, top and bottom padding 0 or 24 dp | Measured 10 screen states in 80 combinations. Padding simulates reduced space. |
| Android 10–11, API 29–30 | Physical device or emulator, legacy backup behavior, buttons and gestures | Unverified |
| Android 12–14, API 31–34 | Physical device or emulator, extraction rules, approximate location, TalkBack | Unverified |
| Android 15–16, API 35–36 | Physical device, edge-to-edge, cutout, gestures, TalkBack, outdoor light, second transfer device | Unverified |

No Android SDK, emulator or adb was available. No device model, serial number, account, route or real-world trace was collected. The Android app build file does not include the summary, history or diagnostics modules. Their standalone screens do not establish that a user can reach them from the app.

### UI observations

[Control measurements](evidence/controls.csv) include merged semantics text or description, visible bounds, touch bounds and callback count after scrolling where supported. All 216 reported touch rectangles were at least 48 × 48 dp. **214 of 216** observations were visible and triggered one callback. A theoretical hit rectangle can survive a collapsed layout. Visibility and a working action are required independently. Callbacks are probes, so a click does not establish completion of the underlying operation.

[Contrast results](evidence/contrast.csv) cover 15 selected opaque palette pairs and 5 Material light theme pairs. All meet 4.5:1 for normal text or 3:1 for large text and essential graphics. These are sRGB token calculations. Actual pixels over map imagery, dark themes, sunlight, display processing and OEM overrides remain unverified.

| Screen and controls | Expected and observed | Severity · proposed owner | Remediation and retest |
|---|---|---|---|
| Offline maps · Back, sample install, local import, cancel, retry, resume | Named and operable in all tested configurations | Pass · Android | Repeat with actual picker, interrupted transfer and installed region. Remove, zoom, map gestures and download remain unverified. |
| Preview · Back, local search, Preview route, Start guidance | All named, search accepted synthetic text, buttons fired once | Pass · Android | Repeat with TalkBack and keyboard. Verify dropped pin alternative, search result selection, translation consent and permission dialogs on device. |
| Parked setup · Retry stationary check | Retry worked. Final guidance mode row invisible in all four landscape configurations. No scroll container in this screen. [Evidence](evidence/diagnostics.csv) · [Render](evidence/mount.png) | P1 · Android and diagnostics | Provide scrolling and wrapping. Reach the last reading and Retry in both directions. Verify setup disappears while moving. |
| Driving and pause · Stop | Named, visible and clicked once in all 16 observations. Minimum 88 × 56 dp. [#50 synthetic frames](../../../android/feature/driving/README.md) | Pass · Android | Repeat the good → weak → estimate → ambiguous → recovery sequence on device. Verify no exact cue while paused, one announcement per change and working notification Stop. |
| Completion · History & Notices, Done | Both activated. Done wraps to 112 dp height at 160% portrait. | P2 · Android | Stack actions when space is tight. Recheck readable labels and metric values at 160% and 200%. |
| Settings · history switch | Switch toggled in all eight runs but exposed no name in merged desktop semantics. The caption is a sibling. | P0 · Android | Bind the caption and checked state to one toggle. Verify TalkBack speaks purpose and value and a double tap toggles exactly once. |
| Settings · Delete all history, Delete per summary | All fired. Two distinct records exposed identical Delete labels. | P1 · Android | Give each delete action non-sensitive context. Verify the intended row is removed with screen reader navigation. |
| Notices · Privacy, Terms, Attributions | Privacy and Terms fired. Attributions shrank to 26 dp visible width at 100% portrait and collapsed to zero at 160% portrait with both inset settings. [Render](evidence/settings.png) | P0 · Android | Stack or wrap the three controls. Open all three through Settings and reach the final line in airplane mode. |
| Direct local notice reader | All three bundled documents present, visible and scrollable to the end in 12 direct-load trials. [Evidence](evidence/notices.csv) | Component pass · Android | Verify navigation from the installed app separately. |
| Launcher, operating system prompts, notification, focus order, actual insets, sunlight and TalkBack speech | Unverified on all Android versions | P0 gate · Android QA | Run the [device protocol](DEVICE.md) before sign-off. |

Android and storage owner is @rudraabhishek-collab. Diagnostics and independent review go to @sumittiwari1302. P0 blocks field testing, P1 requires a tracked correction before relying on the affected flow, P2 needs layout follow-up. Ownership is proposed pending review.

### Synthetic trip and privacy boundaries

The [four-case matrix](evidence/privacy.csv) runs the trip coordinator with three synthetic fixes, a fake route, an isolated random session marker and independent history and voice choices. The harness explicitly connects the summary controller to an in-memory DAO. It inspects Mayura's OkHttp request before transport and captures JVM stdout and stderr. No real service, device logs or database was accessed. The test JVM ran with outbound networking denied.

| Check | Expected and observed | Disposition · owner and retest |
|---|---|---|
| Default and denied recording | Zero summary rows at default off, including with voice enabled. With both options off, zero intercepted requests. | Component pass · storage. Repeat against a fresh install and explicitly disabled history. |
| Opt-in history | One aggregate row with the generated ID in each enabled run. Disabling after completion cleared it. | Partial · storage. Verify physical storage, restart, expiry and withdrawal under concurrency privately. |
| Voice and outbound traces | Voice off produced zero intercepted requests. Voice on produced one per run with the synthetic maneuver and language codes. No session marker in request URL, headers or body. | Partial · Android QA. This does not cover packets, other endpoints or sensitive text within instructions. Check the complete installed build. |
| Logs and crash attachments | No session marker in captured JVM streams. [Source scan](evidence/checks.txt) found no selected logging or crash indicators. | P0 unverified · Android QA. Inspect Logcat, device crash artifacts, attachments, upload queues and restart traffic. Source scans cannot establish runtime absence. |
| Backup and device transfer | Main manifest disables backup and legacy full backup. Both XML sections exclude nine whole domains. Debug declares Internet access. | P0 unverified · storage. Inspect merged manifests, backup, restore and actual cross-device transfer. |
| Permission loss | Controller regression tests released ownership on revocation during outage or callback and ignored late fixes. | Partial · Android QA. Revoke in OS settings during guidance and outage. |
| Storage failure | The injected insert failure returned a failed save with trip stopped and no row. Native JVM history build failed at Room KSP because the DAO has non-suspending methods. Summary depends on it. | P0 · storage. Restore supported Room generation and run the real history and summary suites. Two additional storage review items remain restricted pending remediation. |

Keep private findings and raw captures outside the repository and public issue per [security policy](../../../SECURITY.md). Reviewer sign-off is pending.

## Reproduce

Run from `android/`. The first command is the independent production-module check. It currently fails at `:core:storage:history:kspKotlin`. Run the remaining commands separately. Omit Gradle's offline flag for initial dependency resolution if needed. The audit and offlineTest tasks use macOS sandbox-exec to deny network access to their JUnit processes.

```sh
./gradlew --configure-on-demand :core:storage:history:test :feature:summary:test
./gradlew --offline --configure-on-demand -I ../docs/validation/device-audit/audit.gradle :device-audit:audit
./gradlew --offline --configure-on-demand :feature:diagnostics:test :trip-coordinator-tests:test
./gradlew --offline --configure-on-demand :feature:driving:offlineTest :feature:region-manager:offlineTest :feature:preview:offlineTest :trip-coordinator-tests:offlineTest
cd ../docs/validation/device-audit
python3 check.py
```

The opt-in Gradle project compiles existing UI, repository and test sources without generating the history DAO. Its 15 JUnit checks include existing repository and summary tests. The measurement tests intentionally record defects so a successful run means evidence was collected. Compare the new CSVs and screenshots in `build/` with `evidence/`. Review omitted or changed labels, repeated names, missing controls, visibility, count, contrast and bounds before accepting any new baseline.
