"""Unit tests for leakage-free outage replay and baseline comparators."""

import unittest

from tools.replay.baselines.replay import (
    OutageMask,
    apply_outage_masks,
    run_constant_velocity,
    run_gnss_only,
)


class ReplayBaselinesTests(unittest.TestCase):
    def test_constant_velocity_advances_100m_in_10s_at_10_mps(self) -> None:
        events = [
            {
                "source": "GNSS",
                "measurement_time_ns": 0,
                "arrival_time_ns": 10_000_000,
                "pos_en": [0.0, 0.0],
                "vel_en": [10.0, 0.0],
            },
            # Masked GNSS event at 5s must not affect comparator
            {
                "source": "GNSS",
                "measurement_time_ns": 5_000_000_000,
                "arrival_time_ns": 5_010_000_000,
                "pos_en": [999.0, 999.0],
                "vel_en": [0.0, 0.0],
            },
        ]
        mask = OutageMask(start_ns=1_000_000_000, duration_s=10)
        queries = [0, 10_000_000_000]

        run1 = run_constant_velocity(events, [mask], queries)
        run2 = run_constant_velocity(events, [mask], queries)

        self.assertEqual(run1, run2)
        self.assertEqual(run1[-1]["pos_en"], [100.0, 0.0])
        self.assertEqual(run1[-1]["fix_state"], "INERTIAL_BOUNDED")

    def test_masked_gnss_never_reaches_gnss_only_output(self) -> None:
        events = [
            {
                "source": "GNSS",
                "measurement_time_ns": 2_000_000_000,
                "arrival_time_ns": 2_010_000_000,
                "pos_en": [50.0, 0.0],
                "vel_en": [10.0, 0.0],
            }
        ]
        mask = OutageMask(start_ns=0, duration_s=10)
        visible, masked_count = apply_outage_masks(events, [mask])
        self.assertEqual(masked_count, 1)
        self.assertEqual(visible, [])
        self.assertEqual(run_gnss_only(events, [mask]), [])


if __name__ == "__main__":
    unittest.main()
