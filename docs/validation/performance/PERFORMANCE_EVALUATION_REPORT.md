# Performance Evaluation Report & Per-Tier Verdicts (`#58`)

## Emulator smoke observations · 29 December 2026

Android SDK built for arm64, API 30, headless CoreTest, two virtual cores, 2 GiB guest RAM, SwiftShader, 1080 × 1920, 420 dpi, debug build, no default network. Four unstandardized cold MainActivity launches before the final preview-only edit returned TotalTime 545, 557, 299 and 438 ms with `adb shell am start -W -S -n org.aeronavis.app/.MainActivity`. One post-launch `adb shell dumpsys meminfo org.aeronavis.app` reported 63,251 KB total PSS and 169,216 KB total RSS. ActiveDrive displayed 50 paired samples/s, zero reported gaps and zero reported drops at one observation. This is a paired rate on an emulator. It does not establish hardware cadence. Guest graphics reported Vulkan support and color-buffer warnings. No rendering benchmark is inferred.

No release percentiles, time to usable controls, route throughput, sensor-to-screen latency, power, thermal endurance, storage growth or physical-device inference measurements were obtained. Apply the existing evaluator and its sample minima to redacted measurements from supported phones. Keep HOLD.


**Issue:** `#58` (`[P0 · 28/47] Measure startup, route latency and sustained device load`)  
**Owner:** `@rudraabhishek-collab` · **Reviewer:** `@sumittiwari1302`  
**Overall Release Verdict:** **`HOLD`** *(physical release-build Android device trials pending)*

> [!IMPORTANT]
> **No Android release-build performance claims are made in this report.**
> Neither the Android SDK nor physical API 29+ test devices are available on this host. Host-side microbenchmarks below exercise repository algorithms on macOS ARM64 CPU only and **must not** be substituted for Android device-tier evidence.

---

## 1. Per-Tier Go / Hold Matrix (Release Builds)

| Device Tier | OS API | Build | Cold Start / Search / 20 km Route | 30-Min Drive Trial | Verdict |
| --- | :---: | :---: | --- | --- | --- |
| `api29_entry_tier` (4 GB RAM target) | 29 | `release` | Pending (`≥ 50` runs each) | Pending (`30+` min) | **`HOLD_PENDING_DEVICE_RUN`** |
| `mid_tier_android` (6–8 GB RAM target) | 33 | `release` | Pending (`≥ 50` runs each) | Pending (`30+` min) | **`HOLD_PENDING_DEVICE_RUN`** |
| `flagship_android` (8+ GB RAM target) | 35 | `release` | Pending (`≥ 50` runs each) | Pending (`30+` min) | **`HOLD_PENDING_DEVICE_RUN`** |

Unsupported / uncertified configurations (never claim `GO` without testing):
- Android API `< 29` (`minSdk = 29`).
- Devices lacking accelerometer/gyroscope or incapable of sustaining `≥ 50 Hz` IMU cadence (handled fail-closed by `#47` / `#48`).
- Full-integer INT8 `tcn_speed_change_v1` LiteRT model (rejected by `#40` for `sigma_mps` collapse & `26.54 m` drift — optional inference stays disabled by default).

---

## 2. TRD §5 Acceptance Budgets vs Current Evidence

| Measure | TRD Budget | Required Samples | Current Evidence | Status |
| --- | --- | --- | --- | --- |
| Cold launch → usable controls | `p95 ≤ 1,000 ms` | `≥ 50` / tier | Not yet collected on Android release build | `HOLD` |
| Cold launch → labelled local map | `p95 ≤ 2,000 ms` | `≥ 50` / tier | Not yet collected on Android release build | `HOLD` |
| First trusted GNSS fix (assisted / unassisted) | Reported separately | Per condition | Not yet collected outdoors on device | `HOLD` |
| Indexed local search | `p95 ≤ 250 ms` | `≥ 50` / kind / tier | Host ref (`#32`): `17.916 µs` p95 (5 synthetic rows, in-memory only) | `HOLD` (needs real index on device) |
| 20 km urban route & reroute | `p95 ≤ 2,000 ms` | `≥ 50` / kind / tier | Host ref only: `0.0027 ms` p95 on 5-edge synthetic graph | `HOLD` (needs real 20 km extract on device) |
| Normal guidance pose rate | `≥ 20` valid poses/s | 30-min drive | Not yet collected on device | `HOLD` |
| Normal guidance rendered FPS | `≥ 30 FPS` | 30-min drive | Not yet collected on device | `HOLD` |
| Normal sample-to-display age | `p95 ≤ 150 ms` | 30-min drive | Not yet collected on device | `HOLD` |
| Thermal-degraded interval (`SEVERE`+) | Reported separately (~`15 FPS`) | 30-min drive | State machine verified in `#47`; device capture pending | `HOLD` |
| Crashes / peak memory / battery / heat | `0` crashes; record peaks | 30-min drive | Not yet collected on device | `HOLD` |
| Optional TCN inference (`NFR-002`) | `p95 ≤ 15 ms` + separate init | Per enabled tier | Host ref (`#40`): float32 `0.0505 ms` p95 (cold init `3.3957 ms`); NumPy `0.5256 ms` p95 | `DISABLED` (optional; `#40` rejected INT8) |

---

## 3. Real Host-Reference Microbenchmarks (Non-Android)

Captured in [host_reference_benchmark.json](host_reference_benchmark.json) on macOS ARM64 (`Python 3.15.2`, zero forbidden location/PII keys):

| Benchmark | Samples | p50 (ms) | p95 (ms) | Max (ms) | Scope |
| --- | ---: | ---: | ---: | ---: | --- |
| Synthetic pilot routing (`OfflineCarRouter`, 5 edges) | 50 | `0.0017` | `0.0027` | `0.0123` | Host CPU only — **not** 20 km urban routing |
| Source NumPy `CausalSpeedChangeTCN` (`[1, 200, 6]`) | 50 | `0.4108` | `0.5256` | `0.7834` | Host CPU only |
| LiteRT float32 (`#40`, `ai-edge-litert 2.5.0`, 1 thread) | 25 | `0.0483` | `0.0505` | `0.0586` | Cold init `3.3957 ms`; host CPU only |
| LiteRT INT8 (`#40`, **REJECTED** — not promoted) | 25 | `0.0362` | `0.0542` | `0.0659` | Cold init `0.3733 ms`; host CPU only |

---

## 4. Evaluator & Privacy Verification

`python3 -m unittest discover -s docs/validation/performance -v`: **6/6 tests passed (`0.002 s`)**:
- Nearest-rank percentile calculations (`p50`, `p95`, `p99`).
- Passing tier returns `GO` while keeping thermal-degraded (`15 FPS`, `inference_suspended = true`) and first GNSS fix separate.
- Failing cold start, search, route, pose rate, FPS, display age, optional TCN, or crashes return `HOLD` with exact failure tags.
- Insufficient samples (`< 50`) or `debug` build return `HOLD`.
- Privacy guard raises `PrivacyViolationError` on `latitude`, `longitude`, `query_text`, `raw_imu`, `imei`.
- [raw_timing_schema.json](raw_timing_schema.json) evaluates cleanly to `overall_verdict = HOLD` (`HOLD_PENDING_DEVICE_RUN` for all 3 tiers).

## 5. Handoff to `#59` & `#60`

- **Do not treat `#58` as a `GO` for field acceptance (`#59`) or outage qualification (`#60`)** until real release-build Android JSON captures pass `evaluate_performance.py` across each supported device tier.
- Dependent `#55` (outage replay lifecycle), `#57` (accessibility/privacy audit), and `#26` (static pack distribution) remain prerequisites to verify alongside physical device runs.
