"""Outage horizon qualification and trip-level bootstrap evaluator (#60).

Implements FR-009 / SM-1 / SM-2 / SM-3 qualification rules:
- Computes pre-animation recovery discontinuity, endpoint error, drift vector,
  along-track error, and cross-track error.
- Groups by independent trip, device tier, condition, and mask duration.
- Enforces:
  - Routine recovery (mask_duration_s == 0): p95 < 2.0 m
  - Outage horizon >= 60 s with travel >= 100 m: p95 < min(0.05 * route_length_m, 20.0)
  - Short or stationary criterion (travel < 100 m or stationary): p95 < 5.0 m
- Uses trip-level bootstrap for 95% containment lower bound and availability targets
  (95% healthy availability, 90% early-outage availability), including pauses and
  missing estimates in denominators.
- Requires all shorter durations to pass before extending a horizon, and sets 0 s
  for insufficient evidence or any wrong instruction during ambiguity.
"""

from __future__ import annotations

import math
import random
from collections.abc import Iterable, Sequence
from dataclasses import dataclass

ROUTINE_RECOVERY_MAX_P95_M = 2.0
ABSOLUTE_60S_MAX_P95_M = 20.0
RELATIVE_60S_MAX_RATIO = 0.05
SHORT_OR_STATIONARY_MAX_P95_M = 5.0
MIN_TRAVEL_FOR_LONG_HORIZON_M = 100.0
MIN_TRIPS_PER_GROUP = 5

HEALTHY_AVAILABILITY_TARGET = 0.95
EARLY_OUTAGE_AVAILABILITY_TARGET = 0.90
CONTAINMENT_LOWER_BOUND_TARGET = 0.95


@dataclass(frozen=True)
class TrialSample:
    trip_id: str
    device_tier: str
    condition: str
    mask_duration_s: int
    route_length_m: float
    travel_m: float
    is_stationary: bool
    est_east_m: float | None
    est_north_m: float | None
    truth_east_m: float
    truth_north_m: float
    heading_rad: float
    pre_animation_est_east_m: float | None
    pre_animation_est_north_m: float | None
    post_recovery_truth_east_m: float
    post_recovery_truth_north_m: float
    contained_within_bound: bool
    is_paused: bool
    wrong_instruction_during_ambiguity: bool
    is_healthy_phase: bool = False


@dataclass(frozen=True)
class SampleMetrics:
    endpoint_error_m: float | None
    drift_east_m: float | None
    drift_north_m: float | None
    along_track_error_m: float | None
    cross_track_error_m: float | None
    pre_animation_discontinuity_m: float | None


def compute_sample_metrics(sample: TrialSample) -> SampleMetrics:
    """Compute endpoint, drift vector, along/cross-track, and pre-animation discontinuity."""
    if sample.est_east_m is None or sample.est_north_m is None:
        endpoint_error_m = None
        drift_east_m = None
        drift_north_m = None
        along_track_error_m = None
        cross_track_error_m = None
    else:
        drift_east_m = sample.est_east_m - sample.truth_east_m
        drift_north_m = sample.est_north_m - sample.truth_north_m
        endpoint_error_m = math.hypot(drift_east_m, drift_north_m)
        ux = math.sin(sample.heading_rad)
        uy = math.cos(sample.heading_rad)
        along_track_error_m = abs(drift_east_m * ux + drift_north_m * uy)
        cross_track_error_m = abs(drift_east_m * uy - drift_north_m * ux)

    if sample.pre_animation_est_east_m is None or sample.pre_animation_est_north_m is None:
        pre_animation_discontinuity_m = None
    else:
        pre_animation_discontinuity_m = math.hypot(
            sample.pre_animation_est_east_m - sample.post_recovery_truth_east_m,
            sample.pre_animation_est_north_m - sample.post_recovery_truth_north_m,
        )

    return SampleMetrics(
        endpoint_error_m=endpoint_error_m,
        drift_east_m=drift_east_m,
        drift_north_m=drift_north_m,
        along_track_error_m=along_track_error_m,
        cross_track_error_m=cross_track_error_m,
        pre_animation_discontinuity_m=pre_animation_discontinuity_m,
    )


def nearest_rank_percentile(values: Sequence[float], pct: float) -> float:
    """Compute nearest-rank percentile on a non-empty sequence."""
    if not values:
        raise ValueError("Cannot compute percentile of an empty sequence.")
    ordered = sorted(values)
    idx = max(0, min(len(ordered) - 1, math.ceil((pct / 100.0) * len(ordered)) - 1))
    return ordered[idx]


def threshold_for_group(mask_duration_s: int, route_length_m: float, travel_m: float, is_stationary: bool) -> float:
    """Return strict upper bound on p95 error in meters for the given interval."""
    if mask_duration_s == 0:
        return ROUTINE_RECOVERY_MAX_P95_M
    if is_stationary or travel_m < MIN_TRAVEL_FOR_LONG_HORIZON_M:
        return SHORT_OR_STATIONARY_MAX_P95_M
    if mask_duration_s >= 60:
        return min(RELATIVE_60S_MAX_RATIO * route_length_m, ABSOLUTE_60S_MAX_P95_M)
    return min(RELATIVE_60S_MAX_RATIO * max(route_length_m, MIN_TRAVEL_FOR_LONG_HORIZON_M), ABSOLUTE_60S_MAX_P95_M)


def trip_level_bootstrap_lower_bound(
    trip_rates: Sequence[float],
    iterations: int = 500,
    seed: int = 42,
) -> float:
    """Bootstrap the 95% lower confidence bound by resampling independent trips."""
    if not trip_rates:
        return 0.0
    rng = random.Random(seed)
    n_trips = len(trip_rates)
    means: list[float] = []
    for _ in range(iterations):
        draw = [trip_rates[rng.randrange(n_trips)] for _ in range(n_trips)]
        means.append(sum(draw) / n_trips)
    return nearest_rank_percentile(means, 5.0)


@dataclass(frozen=True)
class IntervalEvaluation:
    mask_duration_s: int
    trip_count: int
    sample_count: int
    p95_error_m: float | None
    threshold_m: float
    containment_lower_bound: float
    availability: float
    availability_target: float
    wrong_instruction_count: int
    passed: bool
    failure_reasons: tuple[str, ...]


def evaluate_interval(
    samples: Sequence[TrialSample],
    mask_duration_s: int,
    min_trips: int = MIN_TRIPS_PER_GROUP,
    bootstrap_iterations: int = 500,
    seed: int = 42,
) -> IntervalEvaluation:
    """Evaluate a single (device_tier, condition, mask_duration_s) interval."""
    if not samples:
        return IntervalEvaluation(
            mask_duration_s=mask_duration_s,
            trip_count=0,
            sample_count=0,
            p95_error_m=None,
            threshold_m=0.0,
            containment_lower_bound=0.0,
            availability=0.0,
            availability_target=EARLY_OUTAGE_AVAILABILITY_TARGET,
            wrong_instruction_count=0,
            passed=False,
            failure_reasons=("INSUFFICIENT_EVIDENCE",),
        )

    by_trip: dict[str, list[TrialSample]] = {}
    for s in samples:
        by_trip.setdefault(s.trip_id, []).append(s)

    trip_count = len(by_trip)
    errors: list[float] = []
    wrong_instructions = 0
    trip_containment: list[float] = []
    trip_availability: list[float] = []

    for trip_samples in by_trip.values():
        contained_ok = 0
        available_ok = 0
        for s in trip_samples:
            metrics = compute_sample_metrics(s)
            if s.wrong_instruction_during_ambiguity:
                wrong_instructions += 1
            if metrics.endpoint_error_m is not None and not s.is_paused:
                errors.append(metrics.endpoint_error_m)
                available_ok += 1
                if s.contained_within_bound:
                    contained_ok += 1
        # Include pauses and missing estimates in denominators
        denom = len(trip_samples)
        trip_availability.append(available_ok / denom)
        trip_containment.append(contained_ok / denom)

    # Use strictest threshold across samples in the group
    threshold_m = min(
        threshold_for_group(mask_duration_s, s.route_length_m, s.travel_m, s.is_stationary)
        for s in samples
    )
    is_healthy = all(s.is_healthy_phase for s in samples)
    avail_target = HEALTHY_AVAILABILITY_TARGET if is_healthy else EARLY_OUTAGE_AVAILABILITY_TARGET

    p95 = nearest_rank_percentile(errors, 95.0) if errors else None
    containment_lb = trip_level_bootstrap_lower_bound(trip_containment, iterations=bootstrap_iterations, seed=seed)
    availability_mean = sum(trip_availability) / len(trip_availability)

    reasons: list[str] = []
    if trip_count < min_trips:
        reasons.append(f"INSUFFICIENT_TRIPS({trip_count}<{min_trips})")
    if wrong_instructions > 0:
        reasons.append(f"WRONG_INSTRUCTION_DURING_AMBIGUITY({wrong_instructions})")
    if p95 is None:
        reasons.append("NO_VALID_ESTIMATES")
    elif p95 >= threshold_m:
        reasons.append(f"P95_EXCEEDS_LIMIT({p95:.2f}m>={threshold_m:.2f}m)")
    if containment_lb < CONTAINMENT_LOWER_BOUND_TARGET:
        reasons.append(f"CONTAINMENT_LB_LOW({containment_lb:.3f}<{CONTAINMENT_LOWER_BOUND_TARGET})")
    if availability_mean < avail_target:
        reasons.append(f"AVAILABILITY_LOW({availability_mean:.3f}<{avail_target})")

    return IntervalEvaluation(
        mask_duration_s=mask_duration_s,
        trip_count=trip_count,
        sample_count=len(samples),
        p95_error_m=p95,
        threshold_m=threshold_m,
        containment_lower_bound=containment_lb,
        availability=availability_mean,
        availability_target=avail_target,
        wrong_instruction_count=wrong_instructions,
        passed=len(reasons) == 0,
        failure_reasons=tuple(reasons),
    )


def qualify_device_condition(
    samples: Iterable[TrialSample],
    durations_s: Sequence[int] = (0, 15, 30, 60),
    min_trips: int = MIN_TRIPS_PER_GROUP,
    bootstrap_iterations: int = 500,
    seed: int = 42,
) -> tuple[int, list[IntervalEvaluation]]:
    """Return (max_qualified_horizon_s, evaluations). Requires all shorter durations to pass."""
    grouped: dict[int, list[TrialSample]] = {d: [] for d in durations_s}
    for s in samples:
        if s.mask_duration_s in grouped:
            grouped[s.mask_duration_s].append(s)

    evaluations: list[IntervalEvaluation] = []
    max_qualified = 0
    prefix_valid = True
    for d in sorted(durations_s):
        ev = evaluate_interval(
            grouped[d],
            mask_duration_s=d,
            min_trips=min_trips,
            bootstrap_iterations=bootstrap_iterations,
            seed=seed,
        )
        evaluations.append(ev)
        if prefix_valid and ev.passed:
            max_qualified = d
        else:
            prefix_valid = False

    # If any interval had a wrong instruction during ambiguity, force 0 s
    if any(ev.wrong_instruction_count > 0 for ev in evaluations):
        max_qualified = 0

    return max_qualified, evaluations
