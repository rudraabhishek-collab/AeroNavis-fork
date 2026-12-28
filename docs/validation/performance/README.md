# Startup, Route Latency & Sustained Device Load Validation (`#58`)

FR-007 · NFR-001 · NFR-004 · NFR-006 · SM-1 · SM-2 · SM-3 · AN-054 · M6

- **Evaluator & privacy guard:** [evaluate_performance.py](evaluate_performance.py)
- **Redacted input template:** [raw_timing_schema.json](raw_timing_schema.json)
- **Host-only reference microbenchmarks:** [host_reference_benchmark.json](host_reference_benchmark.json)
- **Report & per-tier verdicts:** [PERFORMANCE_EVALUATION_REPORT.md](PERFORMANCE_EVALUATION_REPORT.md)
- **Unit tests:** [test_evaluate_performance.py](test_evaluate_performance.py)

## Verify Evaluator & Tests

```sh
python3 -m unittest discover -s docs/validation/performance -v
python3 docs/validation/performance/evaluate_performance.py \
  --input docs/validation/performance/raw_timing_schema.json
```

## Release-Build Android Device Measurement Procedure

Perform on dedicated test devices in each tier (**API 29 entry**, **mid-tier**, **flagship**) with a **release build** and an installed regional pack. Never commit coordinates, search strings, raw IMU samples, or device identifiers.

1. **Record metadata:** `tier_name`, `device_class`, `os_api`, `build_type` (`release`), `pack_size_bytes`, `cache_state`, `battery_start_pct`, `ambient_temp_c`.
2. **Cold starts (`≥ 50` runs, process absent, airplane mode):**
   ```sh
   adb shell am force-stop org.aeronavis.app
   adb shell am start -W -n org.aeronavis.app/.MainActivity
   ```
   Measure separately: time to **usable controls** (`p95 ≤ 1,000 ms`) and time to **labelled local map** (`p95 ≤ 2,000 ms`). Do **not** hide GNSS TTFF behind splash screens.
3. **First trusted satellite fix (separate):** Record `first_fix_assisted_ms` and `first_fix_unassisted_ms` outdoors with clear sky. Report independently of startup.
4. **Local search & 20 km urban route/reroute (`≥ 50` queries per kind, airplane mode):**
   Measure indexed search (`p95 ≤ 250 ms`), 20 km urban route (`p95 ≤ 2,000 ms`), and 20 km reroute (`p95 ≤ 2,000 ms`). Include lazy index/graph initialization costs.
5. **Sustained 30-minute drive trial:**
   Capture `dumpsys gfxinfo`, `dumpsys meminfo`, battery drain (`%`), max device temp (`°C`), crash count, pose publication rate, and sample-to-display age. **Split normal and thermal-degraded (`SEVERE`+) intervals separately** — never average reduced 15 FPS thermal intervals into normal 30 FPS compliance.
6. **Optional ML inference (`NFR-002`):** Record initialization separately from steady-state per-window latency (`p95 ≤ 15 ms`). Keep disabled by default unless promoted by `#53`.
7. **Evaluate redacted JSON:** Run `evaluate_performance.py --input <redacted-tier-file>.json` and commit only redacted timing distributions and verdicts.
