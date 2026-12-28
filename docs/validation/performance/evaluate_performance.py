#!/usr/bin/env python3
"""Performance budget evaluator, percentile calculator, and privacy guard (Issue #58).

Evaluates redacted release-build timing JSON files against TRD §5 budgets,
separates normal vs thermal-degraded intervals and first trusted GNSS fix,
blocks accidental location/PII fields, and emits per-tier GO / HOLD verdicts.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path
from typing import Any

# TRD §5 / Issue #58 acceptance budgets
BUDGETS = {
    "min_cold_starts": 50,
    "min_queries_per_kind": 50,
    "cold_start_usable_controls_p95_ms": 1000.0,
    "cold_start_labelled_map_p95_ms": 2000.0,
    "indexed_search_p95_ms": 250.0,
    "urban_route_20km_p95_ms": 2000.0,
    "urban_reroute_20km_p95_ms": 2000.0,
    "normal_min_pose_rate_hz": 20.0,
    "normal_min_fps": 30.0,
    "normal_display_age_p95_ms": 150.0,
    "thermal_degraded_target_fps": 15.0,
    "optional_tcn_p95_ms": 15.0,
    "min_sustained_drive_minutes": 30.0,
}

# Privacy guard: forbid raw coordinates, search text, raw motion, or identifiers.
FORBIDDEN_KEYS = {
    "lat",
    "lon",
    "lng",
    "latitude",
    "longitude",
    "coords",
    "coordinates",
    "pos_en",
    "query_text",
    "place_name",
    "address",
    "raw_imu",
    "accel_samples",
    "gyro_samples",
    "device_id",
    "imei",
    "android_id",
    "serial_number",
}


class PrivacyViolationError(ValueError):
    """Raised when forbidden location, query, or device-identifier keys appear in timing input."""


def check_no_forbidden_keys(obj: Any, path: str = "$") -> None:
    if isinstance(obj, dict):
        for k, v in obj.items():
            if k.lower() in FORBIDDEN_KEYS:
                raise PrivacyViolationError(f"Forbidden key {k!r} found at {path}.{k}")
            check_no_forbidden_keys(v, f"{path}.{k}")
    elif isinstance(obj, list):
        for i, item in enumerate(obj):
            check_no_forbidden_keys(item, f"{path}[{i}]")


def percentile(values: list[float], q: float) -> float:
    """Nearest-rank percentile for q in [0, 100]."""
    if not values:
        raise ValueError("Cannot compute percentile of empty list")
    if any(not isinstance(v, (int, float)) or not math.isfinite(v) for v in values):
        raise ValueError("Non-finite value in timing distribution")
    ordered = sorted(float(v) for v in values)
    idx = max(0, min(len(ordered) - 1, math.ceil((q / 100.0) * len(ordered)) - 1))
    return ordered[idx]


def summarize(values: list[float]) -> dict[str, float | int]:
    if not values:
        return {"count": 0}
    return {
        "count": len(values),
        "min": round(float(min(values)), 4),
        "p50": round(percentile(values, 50), 4),
        "p95": round(percentile(values, 95), 4),
        "p99": round(percentile(values, 99), 4),
        "max": round(float(max(values)), 4),
        "mean": round(sum(float(v) for v in values) / len(values), 4),
    }


def _check_metadata(tier: dict[str, Any]) -> list[str]:
    required = [
        "tier_name",
        "device_class",
        "os_api",
        "build_type",
        "pack_size_bytes",
        "cache_state",
        "battery_start_pct",
        "ambient_temp_c",
    ]
    missing = [k for k in required if k not in tier or tier[k] is None]
    return [f"missing_metadata:{k}" for k in missing]


def evaluate_tier(tier: dict[str, Any]) -> dict[str, Any]:
    """Evaluate a single device tier against all TRD §5 and Issue #58 budgets."""
    check_no_forbidden_keys(tier)

    tier_name = str(tier.get("tier_name", "unknown"))
    status = tier.get("collection_status", "COLLECTED")
    if status == "PENDING_DEVICE_RUN":
        return {
            "tier_name": tier_name,
            "verdict": "HOLD_PENDING_DEVICE_RUN",
            "build_type": tier.get("build_type", "release"),
            "reason": "Physical release-build Android device run not yet collected.",
            "failures": ["pending_device_run"],
        }
    if status == "UNSUPPORTED":
        return {
            "tier_name": tier_name,
            "verdict": "UNSUPPORTED",
            "build_type": tier.get("build_type", "release"),
            "reason": str(tier.get("unsupported_reason", "Unsupported device configuration")),
            "failures": ["unsupported_tier"],
        }

    failures: list[str] = []
    failures.extend(_check_metadata(tier))

    if tier.get("build_type") != "release":
        failures.append(f"non_release_build:{tier.get('build_type')}")

    # 1. Cold start (process absent, installed pack)
    cold_controls = list(tier.get("cold_start_usable_controls_ms", []))
    cold_map = list(tier.get("cold_start_labelled_map_ms", []))
    if len(cold_controls) < BUDGETS["min_cold_starts"]:
        failures.append(f"cold_start_usable_controls_samples<{BUDGETS['min_cold_starts']}:{len(cold_controls)}")
    if len(cold_map) < BUDGETS["min_cold_starts"]:
        failures.append(f"cold_start_labelled_map_samples<{BUDGETS['min_cold_starts']}:{len(cold_map)}")

    controls_stats = summarize(cold_controls)
    map_stats = summarize(cold_map)
    if controls_stats.get("count", 0) > 0 and controls_stats["p95"] > BUDGETS["cold_start_usable_controls_p95_ms"]:
        failures.append(f"cold_start_usable_controls_p95>{BUDGETS['cold_start_usable_controls_p95_ms']}:{controls_stats['p95']}")
    if map_stats.get("count", 0) > 0 and map_stats["p95"] > BUDGETS["cold_start_labelled_map_p95_ms"]:
        failures.append(f"cold_start_labelled_map_p95>{BUDGETS['cold_start_labelled_map_p95_ms']}:{map_stats['p95']}")

    # 2. First trusted satellite fix (reported separately, never merged into cold start)
    first_fix_assisted = summarize(list(tier.get("first_fix_assisted_ms", [])))
    first_fix_unassisted = summarize(list(tier.get("first_fix_unassisted_ms", [])))

    # 3. Search & 20 km urban route/reroute (>= 50 queries per kind)
    search_ms = list(tier.get("indexed_search_ms", []))
    route_ms = list(tier.get("urban_route_20km_ms", []))
    reroute_ms = list(tier.get("urban_reroute_20km_ms", []))
    for label, samples, limit in (
        ("indexed_search", search_ms, BUDGETS["indexed_search_p95_ms"]),
        ("urban_route_20km", route_ms, BUDGETS["urban_route_20km_p95_ms"]),
        ("urban_reroute_20km", reroute_ms, BUDGETS["urban_reroute_20km_p95_ms"]),
    ):
        if len(samples) < BUDGETS["min_queries_per_kind"]:
            failures.append(f"{label}_samples<{BUDGETS['min_queries_per_kind']}:{len(samples)}")
        st = summarize(samples)
        if st.get("count", 0) > 0 and st["p95"] > limit:
            failures.append(f"{label}_p95>{limit}:{st['p95']}")

    # 4. Sustained 30-minute drive trial — normal vs thermal-degraded intervals SEPARATE
    drive = tier.get("sustained_drive", {})
    duration_min = float(drive.get("duration_minutes", 0.0))
    if duration_min < BUDGETS["min_sustained_drive_minutes"]:
        failures.append(f"sustained_drive_minutes<{BUDGETS['min_sustained_drive_minutes']}:{duration_min}")
    crashes = int(drive.get("crashes", 0))
    if crashes > 0:
        failures.append(f"crashes:{crashes}")

    normal = drive.get("normal_interval", {})
    normal_pose_hz = float(normal.get("pose_updates_per_s", 0.0))
    normal_fps = float(normal.get("rendered_fps", 0.0))
    normal_age_stats = summarize(list(normal.get("display_age_ms", [])))
    if normal_pose_hz < BUDGETS["normal_min_pose_rate_hz"]:
        failures.append(f"normal_pose_rate_hz<{BUDGETS['normal_min_pose_rate_hz']}:{normal_pose_hz}")
    if normal_fps < BUDGETS["normal_min_fps"]:
        failures.append(f"normal_rendered_fps<{BUDGETS['normal_min_fps']}:{normal_fps}")
    if normal_age_stats.get("count", 0) == 0:
        failures.append("normal_display_age_samples_missing")
    elif normal_age_stats["p95"] > BUDGETS["normal_display_age_p95_ms"]:
        failures.append(f"normal_display_age_p95>{BUDGETS['normal_display_age_p95_ms']}:{normal_age_stats['p95']}")

    # Thermal-degraded interval is reported separately and NEVER mixed into normal stats.
    thermal = drive.get("thermal_degraded_interval")
    thermal_report = None
    if isinstance(thermal, dict) and thermal.get("duration_seconds", 0) > 0:
        thermal_report = {
            "duration_seconds": float(thermal["duration_seconds"]),
            "rendered_fps": float(thermal.get("rendered_fps", 0.0)),
            "pose_updates_per_s": float(thermal.get("pose_updates_per_s", 0.0)),
            "inference_suspended": bool(thermal.get("inference_suspended", False)),
            "display_age_ms": summarize(list(thermal.get("display_age_ms", []))),
        }

    # 5. Optional ML inference (NFR-002: p95 <= 15 ms, reported separately, optional)
    opt_ml = tier.get("optional_inference", {})
    opt_ml_enabled = bool(opt_ml.get("enabled", False))
    opt_ml_stats = summarize(list(opt_ml.get("window_latency_ms", [])))
    if opt_ml_enabled:
        if opt_ml_stats.get("count", 0) == 0:
            failures.append("optional_tcn_samples_missing")
        elif opt_ml_stats["p95"] > BUDGETS["optional_tcn_p95_ms"]:
            failures.append(f"optional_tcn_p95>{BUDGETS['optional_tcn_p95_ms']}:{opt_ml_stats['p95']}")

    return {
        "tier_name": tier_name,
        "verdict": "GO" if not failures else "HOLD",
        "build_type": tier.get("build_type"),
        "cold_start": {
            "usable_controls_ms": controls_stats,
            "labelled_map_ms": map_stats,
        },
        "first_trusted_gnss_fix_separate": {
            "assisted_ms": first_fix_assisted,
            "unassisted_ms": first_fix_unassisted,
        },
        "search_and_routing": {
            "indexed_search_ms": summarize(search_ms),
            "urban_route_20km_ms": summarize(route_ms),
            "urban_reroute_20km_ms": summarize(reroute_ms),
        },
        "sustained_drive": {
            "duration_minutes": duration_min,
            "crashes": crashes,
            "peak_memory_mb": drive.get("peak_memory_mb"),
            "battery_drain_pct": drive.get("battery_drain_pct"),
            "max_device_temp_c": drive.get("max_device_temp_c"),
            "normal_interval": {
                "pose_updates_per_s": normal_pose_hz,
                "rendered_fps": normal_fps,
                "display_age_ms": normal_age_stats,
            },
            "thermal_degraded_interval": thermal_report,
        },
        "optional_inference_separate": {
            "enabled": opt_ml_enabled,
            "init_ms": opt_ml.get("init_ms"),
            "window_latency_ms": opt_ml_stats,
        },
        "failures": failures,
    }


def evaluate_report(payload: dict[str, Any]) -> dict[str, Any]:
    check_no_forbidden_keys(payload)
    tiers = [evaluate_tier(t) for t in payload.get("tiers", [])]
    overall = "GO" if tiers and all(t["verdict"] == "GO" for t in tiers) else "HOLD"
    return {
        "report_version": "1.0.0",
        "budgets": dict(BUDGETS),
        "overall_verdict": overall,
        "tiers": tiers,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Evaluate redacted AeroNavis performance timings (#58)")
    parser.add_argument("--input", type=Path, required=True, help="Path to redacted timing JSON")
    parser.add_argument("--output", type=Path, help="Optional output report JSON path")
    args = parser.parse_args()

    payload = json.loads(args.input.read_text(encoding="utf-8"))
    report = evaluate_report(payload)
    rendered = json.dumps(report, indent=2) + "\n"
    if args.output:
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
