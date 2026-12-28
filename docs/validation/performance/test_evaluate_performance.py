"""Unit tests for Issue #58 performance evaluator, percentiles, and privacy guard."""

from __future__ import annotations

import copy
import json
import unittest
from pathlib import Path

from evaluate_performance import (
    PrivacyViolationError,
    evaluate_report,
    evaluate_tier,
    percentile,
)


def _passing_tier() -> dict:
    return {
        "tier_name": "mid_tier_android",
        "collection_status": "COLLECTED",
        "device_class": "synthetic-test-tier",
        "os_api": 33,
        "build_type": "release",
        "pack_size_bytes": 120_000_000,
        "cache_state": "cold_process_absent",
        "battery_start_pct": 92,
        "ambient_temp_c": 26.0,
        "cold_start_usable_controls_ms": [620.0 + i for i in range(50)],
        "cold_start_labelled_map_ms": [1400.0 + i for i in range(50)],
        "first_fix_assisted_ms": [3500.0 + i * 20 for i in range(10)],
        "first_fix_unassisted_ms": [18000.0 + i * 100 for i in range(10)],
        "indexed_search_ms": [40.0 + i for i in range(50)],
        "urban_route_20km_ms": [700.0 + i * 5 for i in range(50)],
        "urban_reroute_20km_ms": [650.0 + i * 5 for i in range(50)],
        "sustained_drive": {
            "duration_minutes": 30.5,
            "crashes": 0,
            "peak_memory_mb": 248.0,
            "battery_drain_pct": 9.5,
            "max_device_temp_c": 41.0,
            "normal_interval": {
                "pose_updates_per_s": 25.0,
                "rendered_fps": 34.0,
                "display_age_ms": [45.0 + i for i in range(60)],
            },
            "thermal_degraded_interval": {
                "duration_seconds": 120.0,
                "rendered_fps": 15.0,
                "pose_updates_per_s": 22.0,
                "inference_suspended": True,
                "display_age_ms": [90.0 + i for i in range(20)],
            },
        },
        "optional_inference": {
            "enabled": True,
            "init_ms": 42.0,
            "window_latency_ms": [4.0 + i * 0.1 for i in range(50)],
        },
    }


class EvaluatePerformanceTests(unittest.TestCase):
    def test_nearest_rank_percentiles(self) -> None:
        vals = list(range(1, 101))
        self.assertEqual(percentile(vals, 50), 50.0)
        self.assertEqual(percentile(vals, 95), 95.0)
        self.assertEqual(percentile(vals, 99), 99.0)

    def test_passing_tier_returns_go_and_keeps_thermal_and_first_fix_separate(self) -> None:
        result = evaluate_tier(_passing_tier())
        self.assertEqual(result["verdict"], "GO", result["failures"])
        self.assertEqual(result["sustained_drive"]["normal_interval"]["rendered_fps"], 34.0)
        self.assertEqual(result["sustained_drive"]["thermal_degraded_interval"]["rendered_fps"], 15.0)
        self.assertTrue(result["sustained_drive"]["thermal_degraded_interval"]["inference_suspended"])
        self.assertGreater(result["first_trusted_gnss_fix_separate"]["unassisted_ms"]["p95"], 10_000.0)
        self.assertLessEqual(result["optional_inference_separate"]["window_latency_ms"]["p95"], 15.0)

    def test_failing_budgets_and_crashes_return_hold(self) -> None:
        bad = _passing_tier()
        bad["cold_start_usable_controls_ms"] = [1200.0] * 50
        bad["indexed_search_ms"] = [300.0] * 50
        bad["urban_route_20km_ms"] = [2500.0] * 50
        bad["sustained_drive"]["crashes"] = 1
        bad["sustained_drive"]["normal_interval"]["pose_updates_per_s"] = 18.0
        bad["sustained_drive"]["normal_interval"]["rendered_fps"] = 24.0
        bad["sustained_drive"]["normal_interval"]["display_age_ms"] = [180.0] * 50
        bad["optional_inference"]["window_latency_ms"] = [20.0] * 50

        res = evaluate_tier(bad)
        self.assertEqual(res["verdict"], "HOLD")
        joined = " ".join(res["failures"])
        for marker in (
            "cold_start_usable_controls_p95",
            "indexed_search_p95",
            "urban_route_20km_p95",
            "crashes:1",
            "normal_pose_rate_hz",
            "normal_rendered_fps",
            "normal_display_age_p95",
            "optional_tcn_p95",
        ):
            self.assertIn(marker, joined)

    def test_insufficient_samples_and_debug_build_return_hold(self) -> None:
        short = _passing_tier()
        short["build_type"] = "debug"
        short["cold_start_usable_controls_ms"] = [500.0] * 10
        short["indexed_search_ms"] = [20.0] * 12
        res = evaluate_tier(short)
        self.assertEqual(res["verdict"], "HOLD")
        self.assertTrue(any("non_release_build" in f for f in res["failures"]))
        self.assertTrue(any("cold_start_usable_controls_samples<50" in f for f in res["failures"]))
        self.assertTrue(any("indexed_search_samples<50" in f for f in res["failures"]))

    def test_privacy_guard_rejects_location_and_query_keys(self) -> None:
        for bad_key in ("latitude", "longitude", "query_text", "raw_imu", "imei"):
            leaked = copy.deepcopy(_passing_tier())
            leaked[bad_key] = "redacted-test"
            with self.assertRaises(PrivacyViolationError):
                evaluate_tier(leaked)

    def test_schema_template_reports_hold_pending_device_run(self) -> None:
        schema_path = Path(__file__).with_name("raw_timing_schema.json")
        payload = json.loads(schema_path.read_text(encoding="utf-8"))
        report = evaluate_report(payload)
        self.assertEqual(report["overall_verdict"], "HOLD")
        self.assertTrue(all(t["verdict"] == "HOLD_PENDING_DEVICE_RUN" for t in report["tiers"]))


if __name__ == "__main__":
    unittest.main()
