"""Unit tests for Issue #19 pilot duration reconciliation and cohort sizing."""

from __future__ import annotations

import unittest

from datasets.manifests.pilot.reconcile_pilot import (
    PilotReconciliationError,
    estimate_required_trips,
    reconcile_pilot_drives,
)


class PilotReconciliationTests(unittest.TestCase):
    def test_reconciles_durations_and_reports_shortfall(self) -> None:
        drives = [
            {
                "drive_id": "drive-pilot-001",
                "collected_s": 3600.0,
                "accepted_s": 3000.0,
                "has_independent_reference": True,
                "exclusions": {"timestamp_gap": 400.0, "clipping": 200.0},
            },
            {
                # Missing independent reference cannot certify accuracy
                "drive_id": "drive-pilot-002",
                "collected_s": 1800.0,
                "accepted_s": 1500.0,
                "has_independent_reference": False,
                "exclusions": {"mount_shift": 300.0},
            },
        ]
        summary = reconcile_pilot_drives(drives, target_seconds=36000.0)
        self.assertEqual(summary.total_collected_s, 5400.0)
        self.assertEqual(summary.total_accepted_s, 4500.0)
        self.assertEqual(summary.total_excluded_s, 900.0)
        # Only drive-pilot-001 has independent reference truth
        self.assertEqual(summary.usable_certifiable_s, 3000.0)
        self.assertEqual(summary.shortfall_s, 33000.0)
        self.assertEqual(
            summary.exclusions_by_category,
            {"timestamp_gap": 400.0, "clipping": 200.0, "mount_shift": 300.0},
        )

    def test_rejects_double_counting_or_mismatch(self) -> None:
        bad_drives = [
            {
                "drive_id": "drive-bad-001",
                "collected_s": 1000.0,
                "accepted_s": 800.0,
                "has_independent_reference": True,
                "exclusions": {"gap": 150.0, "overlap": 150.0},  # sums to 1100 != 1000
            }
        ]
        with self.assertRaises(PilotReconciliationError):
            reconcile_pilot_drives(bad_drives)

    def test_estimates_required_trips_with_floor(self) -> None:
        self.assertEqual(estimate_required_trips(pilot_std=0.5, margin_of_error=1.0), 5)
        self.assertEqual(estimate_required_trips(pilot_std=4.0, margin_of_error=1.5), 28)


if __name__ == "__main__":
    unittest.main()
