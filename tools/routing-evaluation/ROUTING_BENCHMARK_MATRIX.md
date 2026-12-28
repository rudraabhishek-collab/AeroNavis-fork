# Offline Routing Candidate Comparison & Benchmark Matrix

**Issue:** `#14` (`[10/70 P0] Benchmark offline routing candidates on Android`)  
**Pilot Region:** `in-del-pragati-v1` ([docs/coverage/RIGHTS.md](../../docs/coverage/RIGHTS.md))  
**Latency Budget (`TRD.md` §5):** `p95 ≤ 2 s` for a 20 km urban route or reroute on each supported tier.

---

## 1. Candidate Comparison

| Criterion | Candidate A: **GraphHopper (Pinned Reader)** | Candidate B: **Valhalla (Native C++ / JNI)** |
|---|---|---|
| **License** | Apache-2.0 | MIT |
| **Android Integration** | Pure JVM / Kotlin-callable (pinned reader subset; upstream marks offline mobile routing unsupported) | C++17 native library via JNI/NDK (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| **Off-Device Graph Build** | JVM CLI (`graphhopper-web-bundle` / pinned reader version) from dated `.osm.pbf` | `valhalla_build_tiles` (Linux/macOS Docker) producing tiled `.gph` / `.tar` |
| **ABI & Packaging Risk** | Low (no `.so` binaries), **but** high Java/Android API compatibility & memory-mapping risk on API 29 | Medium-high NDK build/ABI size overhead, **but** low runtime heap pressure via mmap tiles |
| **Car Restrictions** | One-way, turn restrictions, roundabouts, vehicle access supported in CH/LM profiles | Native costing (`auto`), turn penalties, roundabouts, complex restrictions |
| **Network Dependency** | None when reading prebuilt local graph | None when reading prebuilt local tile tar |
| **Physical Device Results** | *UNMEASURED — pending device trial* | *UNMEASURED — pending device trial* |

---

## 2. Explicit Blockers & Next Smallest Experiment

1. **Blocker 1 (No Real Extract Benchmark Yet):** No dated Geofabrik `.osm.pbf` extract for `in-del-pragati-v1` has been compiled into GraphHopper and Valhalla packs yet.
2. **Blocker 2 (No API 29 Low-Tier Device Trace Yet):** Cold-start heap peak, installed pack size, and `p95` 20 km route latency must be measured with Airplane Mode enabled on the lowest supported device before selecting an engine.
3. **Next Smallest Experiment:**
   - Build equivalent small-city (`in-del-pragati-v1`) packs with pinned GraphHopper and Valhalla from the same dated `.osm.pbf`.
   - Run 50 cold + 50 warm routes on API 29 with network blocked, recording installed size, peak RSS/heap, `p95` latency, and legal maneuver parity against the test suite in [test_routing_evaluation.py](test_routing_evaluation.py).

---

## 3. Physical Device Benchmark Sheet (Blank)

| Metric | GraphHopper (Pinned) | Valhalla (Native) | Pass Gate |
|---|---|---|---|
| **Engine & Graph Version** | `________________` | `________________` | Pinned & reproducible |
| **Installed Pack Size (MB)** | `________________` | `________________` | Fits device budget |
| **Peak Memory (MB)** | `________________` | `________________` | Zero OOM on lowest tier |
| **Cold 20 km Route p95 (ms)** | `________________` | `________________` | `≤ 2000 ms` |
| **Warm Reroute p95 (ms)** | `________________` | `________________` | `≤ 2000 ms` |
| **Illegal Shortcut / Network Call** | `[ ] 0 observed` | `[ ] 0 observed` | `0` (disqualifies candidate) |
