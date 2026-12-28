#!/usr/bin/env python3
"""Clustered trip-level model promotion gate (Issue #53)."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum

import numpy as np


class PromotionDecision(str, Enum):
    PROMOTE = "PROMOTE"
    OMIT_BASELINE_ONLY = "OMIT_BASELINE_ONLY"


@dataclass(frozen=True)
class TripPairedMetrics:
    trip_id: str
    baseline_p95_m: float
    candidate_p95_m: float
    baseline_coverage: float
    candidate_coverage: float
    baseline_availability: float
    candidate_availability: float
    candidate_false_turns: int


@dataclass(frozen=True)
class CandidateDecision:
    model_id: str
    device_tier: str
    condition: str
    decision: PromotionDecision
    reasons: list[str]
    ci95_improvement_low_m: float | None
    ci95_improvement_high_m: float | None
    p95_cpu_latency_ms: float | None


def evaluate_promotion_gate(
    model_id: str,
    device_tier: str,
    condition: str,
    trips: list[TripPairedMetrics],
    p95_cpu_latency_ms: float | None,
    holdout_certifiable: bool,
    min_trips: int = 5,
    max_latency_ms: float = 15.0,
    min_coverage: float = 0.95,
    bootstrap_samples: int = 2000,
    seed: int = 42,
) -> CandidateDecision:
    """Evaluate whether a candidate model qualifies for promotion over baseline."""
    reasons: list[str] = []

    if not holdout_certifiable:
        reasons.append("HOLDOUT_NOT_CERTIFIABLE_OR_UNCOLLECTED")
    if len(trips) < min_trips:
        reasons.append(f"INSUFFICIENT_TRIPS ({len(trips)} < {min_trips})")
    if p95_cpu_latency_ms is None or not np.isfinite(p95_cpu_latency_ms) or p95_cpu_latency_ms > max_latency_ms:
        reasons.append(f"LATENCY_BUDGET_FAILED ({p95_cpu_latency_ms} ms > {max_latency_ms} ms)")

    if not trips:
        return CandidateDecision(
            model_id=model_id,
            device_tier=device_tier,
            condition=condition,
            decision=PromotionDecision.OMIT_BASELINE_ONLY,
            reasons=reasons,
            ci95_improvement_low_m=None,
            ci95_improvement_high_m=None,
            p95_cpu_latency_ms=p95_cpu_latency_ms,
        )

    # Check false-guidance, coverage, and availability regressions
    if any(t.candidate_false_turns > 0 for t in trips):
        reasons.append("FALSE_TURN_GUIDANCE_OBSERVED")

    mean_base_cov = float(np.mean([t.baseline_coverage for t in trips]))
    mean_cand_cov = float(np.mean([t.candidate_coverage for t in trips]))
    if mean_cand_cov < mean_base_cov or mean_cand_cov < min_coverage:
        reasons.append(f"BOUND_COVERAGE_REGRESSION ({mean_cand_cov:.3f} vs baseline {mean_base_cov:.3f})")

    mean_base_avail = float(np.mean([t.baseline_availability for t in trips]))
    mean_cand_avail = float(np.mean([t.candidate_availability for t in trips]))
    if mean_cand_avail < mean_base_avail:
        reasons.append(f"AVAILABILITY_REGRESSION ({mean_cand_avail:.3f} < {mean_base_avail:.3f})")

    # Trip-clustered bootstrap 95% CI on paired p95 error improvement (baseline - candidate)
    improvements = np.array([t.baseline_p95_m - t.candidate_p95_m for t in trips], dtype=np.float64)
    rng = np.random.default_rng(seed)
    n = len(improvements)
    boot_means = np.empty(bootstrap_samples, dtype=np.float64)
    for b in range(bootstrap_samples):
        idx = rng.integers(0, n, size=n)
        boot_means[b] = float(np.mean(improvements[idx]))
    ci_low = float(np.percentile(boot_means, 2.5))
    ci_high = float(np.percentile(boot_means, 97.5))

    if ci_low <= 0.0:
        reasons.append(f"CI_INCLUDES_ZERO_OR_NEGATIVE_IMPROVEMENT ([{ci_low:.3f}, {ci_high:.3f}] m)")

    decision = PromotionDecision.PROMOTE if not reasons else PromotionDecision.OMIT_BASELINE_ONLY
    return CandidateDecision(
        model_id=model_id,
        device_tier=device_tier,
        condition=condition,
        decision=decision,
        reasons=reasons,
        ci95_improvement_low_m=round(ci_low, 4),
        ci95_improvement_high_m=round(ci_high, 4),
        p95_cpu_latency_ms=p95_cpu_latency_ms,
    )
