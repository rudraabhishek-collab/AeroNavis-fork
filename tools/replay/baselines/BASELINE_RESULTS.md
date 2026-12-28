# Outage Replay & Baseline Comparators

**Issue:** `#25` (`[P0 · 02/47] Build leakage-free outage replay and baselines`)

## Replay Command
```bash
python3 tools/replay/baselines/replay.py --input <trace.json> --mask-start-s 10 --mask-duration-s 60
```

## Supported Outage Masks
- `10 s`, `30 s`, `60 s`, `120 s` (`OutageMask` strictly isolates `GNSS` events inside `[start_ns, end_ns)`).

## Baseline Comparators
| Comparator | Behavior During Outage | Uninitialized Behavior |
| :--- | :--- | :--- |
| **`gnss_only`** | No output emitted | `UNAVAILABLE` / `PAUSED` |
| **`constant_velocity`** | Propagates last trusted `[px, py] + [vx, vy] * dt` | `UNAVAILABLE` / `PAUSED` |
