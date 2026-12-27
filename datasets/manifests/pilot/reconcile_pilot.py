#!/usr/bin/env python3
"""Reconcile pilot drive durations, exclusions, reference coverage, and cohort size."""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Any

TARGET_PILOT_SECONDS = 10 * 3600  # 36,000 s (10 hours)


class PilotReconciliationError(ValueError):
    """Raised when drive durations or exclusions fail reconciliation."""


@dataclass(frozen=True)
class PilotSummary:
    total_collected_s: float
    total_accepted_s: float
    total_excluded_s: float
    usable_certifiable_s: float
    shortfall_s: float
    exclusions_by_category: dict[str, float]


def reconcile_pilot_drives(
    drives: list[dict[str, Any]],
    target_seconds: float = TARGET_PILOT_SECONDS,
) -> PilotSummary:
    """Reconcile collected, accepted, and excluded durations without double counting."""
    total_collected = 0.0
    total_accepted = 0.0
    total_excluded = 0.0
    usable_certifiable = 0.0
    exclusions_by_cat: dict[str, float] = {}

    for drive in drives:
        drive_id = str(drive.get("drive_id", "unknown"))
        collected = float(drive["collected_s"])
        accepted = float(drive["accepted_s"])
        exclusions = drive.get("exclusions", {})
        if not isinstance(exclusions, dict):
            raise PilotReconciliationError(f"{drive_id}: exclusions must be a mapping")

        excluded_sum = sum(float(v) for v in exclusions.values())
        if any(float(v) < 0 for v in exclusions.values()) or collected < 0 or accepted < 0:
            raise PilotReconciliationError(f"{drive_id}: negative duration is invalid")

        if not math.isclose(collected, accepted + excluded_sum, rel_tol=0.0, abs_tol=1e-6):
            raise PilotReconciliationError(
                f"{drive_id}: collected ({collected}s) != accepted ({accepted}s) + excluded ({excluded_sum}s)"
            )

        for cat, dur in exclusions.items():
            exclusions_by_cat[cat] = exclusions_by_cat.get(cat, 0.0) + float(dur)

        has_ref = bool(drive.get("has_independent_reference", False))
        if has_ref:
            usable_certifiable += accepted

        total_collected += collected
        total_accepted += accepted
        total_excluded += excluded_sum

    shortfall = max(0.0, target_seconds - usable_certifiable)
    return PilotSummary(
        total_collected_s=total_collected,
        total_accepted_s=total_accepted,
        total_excluded_s=total_excluded,
        usable_certifiable_s=usable_certifiable,
        shortfall_s=shortfall,
        exclusions_by_category=exclusions_by_cat,
    )


def estimate_required_trips(
    pilot_std: float,
    margin_of_error: float,
    z_score: float = 1.96,
    min_trips: int = 5,
) -> int:
    """Estimate required independent evaluation trips from pilot standard deviation."""
    if pilot_std < 0 or margin_of_error <= 0 or z_score <= 0:
        raise PilotReconciliationError("Invalid parameters for sample size estimation")
    n = math.ceil((z_score * pilot_std / margin_of_error) ** 2)
    return max(min_trips, n)
