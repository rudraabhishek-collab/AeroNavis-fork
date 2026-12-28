"""Unit tests for Issue #36 holdout sealing and reference quality audit."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from seal_holdout import (  # noqa: E402
    LeakageError,
    ManifestIntegrityError,
    seal_holdout_inventory,
    verify_sealed_holdout,
)


class HoldoutSealingTests(unittest.TestCase):
    def _base_split(self) -> dict:
        return {
            "manifest_sha256": "abc123",
            "splits": {
                "train": ["drv-train-1"],
                "calibration": ["drv-cal-1"],
                "sealed_test": ["drv-test-1", "drv-tunnel-unverified"],
            },
        }

    def _base_records(self) -> list[dict]:
        return [
            {
                "drive_id": "drv-train-1",
                "driver_group": "d-train",
                "route_group": "r-train",
                "device_id": "dev-train",
                "content_hash": "hash-train",
                "conditions": ["urban"],
            },
            {
                "drive_id": "drv-cal-1",
                "driver_group": "d-cal",
                "route_group": "r-cal",
                "device_id": "dev-cal",
                "content_hash": "hash-cal",
                "conditions": ["urban"],
            },
            {
                "drive_id": "drv-test-1",
                "driver_group": "d-test-1",
                "route_group": "r-test-1",
                "device_id": "dev-test-1",
                "content_hash": "hash-test-1",
                "conditions": ["urban"],
                "has_verified_reference": True,
                "clock_residual_ms": 1.2,
            },
            {
                # Tunnel missing surveyed control-point verification -> UNSCORED
                "drive_id": "drv-tunnel-unverified",
                "driver_group": "d-test-2",
                "route_group": "r-test-2",
                "device_id": "dev-test-2",
                "content_hash": "hash-test-2",
                "conditions": ["tunnel"],
                "has_verified_reference": True,
                "tunnel_control_verified": False,
                "clock_residual_ms": 1.0,
            },
        ]

    def test_rejects_duplicate_training_segment_in_holdout(self) -> None:
        records = self._base_records()
        # Inject training content_hash into sealed_test drive
        records[2]["content_hash"] = "hash-train"
        with self.assertRaises(LeakageError):
            seal_holdout_inventory(self._base_split(), records)

    def test_changed_manifest_fails_integrity_check(self) -> None:
        manifest = seal_holdout_inventory(self._base_split(), self._base_records(), min_trips_per_condition=5)
        self.assertTrue(verify_sealed_holdout(manifest))

        manifest["eligible_drives"].append("tampered-drive")
        with self.assertRaises(ManifestIntegrityError):
            verify_sealed_holdout(manifest)

    def test_tunnel_without_verified_reference_flagged_unscored_and_underpowered(self) -> None:
        manifest = seal_holdout_inventory(self._base_split(), self._base_records(), min_trips_per_condition=5)
        self.assertEqual(manifest["eligible_drives"], ["drv-test-1"])
        self.assertEqual(len(manifest["exclusion_ledger"]), 1)
        self.assertEqual(manifest["exclusion_ledger"][0]["drive_id"], "drv-tunnel-unverified")
        self.assertEqual(manifest["exclusion_ledger"][0]["reason"], "UNSCORED_NO_VERIFIED_REFERENCE")

        # Both urban (1 < 5) and tunnel (0 < 5) are underpowered and cannot certify
        self.assertTrue(manifest["cohort_status"]["urban"]["underpowered"])
        self.assertFalse(manifest["cohort_status"]["urban"]["certifiable"])
        self.assertTrue(manifest["cohort_status"]["tunnel"]["underpowered"])
        self.assertFalse(manifest["cohort_status"]["tunnel"]["certifiable"])


if __name__ == "__main__":
    unittest.main()
