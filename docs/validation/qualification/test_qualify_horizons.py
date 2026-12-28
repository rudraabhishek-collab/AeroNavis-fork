"""Unit tests for outage horizon qualification (#60)."""

import math
import unittest

from qualify_horizons import (
    TrialSample,
    compute_sample_metrics,
    evaluate_interval,
    qualify_device_condition,
    threshold_for_group,
)


def _make_sample(
    trip_id: str,
    mask_duration_s: int,
    endpoint_error_m: float,
    route_length_m: float = 300.0,
    travel_m: float = 200.0,
    is_stationary: bool = False,
    contained: bool = True,
    is_paused: bool = False,
    wrong_instruction: bool = False,
    est_missing: bool = False,
) -> TrialSample:
    return TrialSample(
        trip_id=trip_id,
        device_tier="mid_tier_android",
        condition="urban_tunnel",
        mask_duration_s=mask_duration_s,
        route_length_m=route_length_m,
        travel_m=travel_m,
        is_stationary=is_stationary,
        est_east_m=None if est_missing else endpoint_error_m,
        est_north_m=None if est_missing else 0.0,
        truth_east_m=0.0,
        truth_north_m=0.0,
        heading_rad=math.pi / 2.0,
        pre_animation_est_east_m=1.0,
        pre_animation_est_north_m=0.0,
        post_recovery_truth_east_m=0.0,
        post_recovery_truth_north_m=0.0,
        contained_within_bound=contained,
        is_paused=is_paused,
        wrong_instruction_during_ambiguity=wrong_instruction,
    )


class QualifyHorizonsTest(unittest.TestCase):
    def test_300m_route_15m_relative_limit_rejects_16m_p95_even_below_20m(self) -> None:
        # Issue #60 explicit test case:
        # 300 m route -> 5% relative limit = 15 m at 60 s (< 20 m absolute limit).
        limit = threshold_for_group(mask_duration_s=60, route_length_m=300.0, travel_m=250.0, is_stationary=False)
        self.assertEqual(limit, 15.0)

        samples = [
            _make_sample(f"trip-{i}", mask_duration_s=60, endpoint_error_m=16.0, route_length_m=300.0)
            for i in range(5)
        ]
        ev = evaluate_interval(samples, mask_duration_s=60, min_trips=5)
        self.assertFalse(ev.passed)
        self.assertEqual(ev.p95_error_m, 16.0)
        self.assertTrue(any("P95_EXCEEDS_LIMIT" in r for r in ev.failure_reasons))

    def test_wrong_instruction_during_ambiguity_forces_zero_horizon(self) -> None:
        samples = []
        for i in range(5):
            samples.append(_make_sample(f"t-{i}", mask_duration_s=0, endpoint_error_m=1.0))
            samples.append(
                _make_sample(
                    f"t-{i}",
                    mask_duration_s=15,
                    endpoint_error_m=3.0,
                    wrong_instruction=(i == 2),
                )
            )
        horizon, evals = qualify_device_condition(samples, durations_s=(0, 15), min_trips=5)
        self.assertEqual(horizon, 0)
        self.assertTrue(any(e.wrong_instruction_count > 0 for e in evals))

    def test_failed_shorter_interval_prevents_extending_to_60s(self) -> None:
        samples = []
        for i in range(5):
            samples.append(_make_sample(f"t-{i}", mask_duration_s=0, endpoint_error_m=1.0))
            samples.append(_make_sample(f"t-{i}", mask_duration_s=15, endpoint_error_m=4.0))
            # 30 s fails (18 m > 15 m relative limit on 300 m route)
            samples.append(_make_sample(f"t-{i}", mask_duration_s=30, endpoint_error_m=18.0))
            # Even if 60 s looks good (10 m < 15 m), horizon must stop at 15 s
            samples.append(_make_sample(f"t-{i}", mask_duration_s=60, endpoint_error_m=10.0))

        horizon, _ = qualify_device_condition(samples, durations_s=(0, 15, 30, 60), min_trips=5)
        self.assertEqual(horizon, 15)

    def test_insufficient_evidence_sets_zero(self) -> None:
        samples = [_make_sample("only-one-trip", mask_duration_s=0, endpoint_error_m=0.5)]
        horizon, evals = qualify_device_condition(samples, durations_s=(0, 15, 30, 60), min_trips=5)
        self.assertEqual(horizon, 0)
        self.assertFalse(evals[0].passed)

    def test_pauses_and_missing_estimates_included_in_denominators(self) -> None:
        samples = []
        for i in range(5):
            samples.append(_make_sample(f"t-{i}", mask_duration_s=15, endpoint_error_m=3.0))
            # Pause / missing estimate lowers availability below 90%
            samples.append(_make_sample(f"t-{i}", mask_duration_s=15, endpoint_error_m=0.0, is_paused=True))

        ev = evaluate_interval(samples, mask_duration_s=15, min_trips=5)
        self.assertAlmostEqual(ev.availability, 0.5)
        self.assertFalse(ev.passed)
        self.assertTrue(any("AVAILABILITY_LOW" in r for r in ev.failure_reasons))

    def test_along_cross_track_and_discontinuity_metrics(self) -> None:
        sample = TrialSample(
            trip_id="t-1",
            device_tier="mid_tier_android",
            condition="open_sky",
            mask_duration_s=0,
            route_length_m=300.0,
            travel_m=200.0,
            is_stationary=False,
            est_east_m=3.0,
            est_north_m=4.0,
            truth_east_m=0.0,
            truth_north_m=0.0,
            heading_rad=0.0,  # Northbound: along-track = north, cross-track = east
            pre_animation_est_east_m=1.2,
            pre_animation_est_north_m=1.6,
            post_recovery_truth_east_m=0.0,
            post_recovery_truth_north_m=0.0,
            contained_within_bound=True,
            is_paused=False,
            wrong_instruction_during_ambiguity=False,
        )
        m = compute_sample_metrics(sample)
        self.assertAlmostEqual(m.endpoint_error_m or 0.0, 5.0)
        self.assertAlmostEqual(m.along_track_error_m or 0.0, 4.0)
        self.assertAlmostEqual(m.cross_track_error_m or 0.0, 3.0)
        self.assertAlmostEqual(m.pre_animation_discontinuity_m or 0.0, 2.0)


if __name__ == "__main__":
    unittest.main()
