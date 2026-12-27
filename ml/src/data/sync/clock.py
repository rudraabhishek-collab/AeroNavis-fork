"""Fit one independent reference clock to one Android boot, in nanoseconds."""

from __future__ import annotations

import math
from dataclasses import dataclass
from statistics import median


def timestamp(value: int, multiplier: int = 1) -> int:
    if type(value) is not int or not 0 <= value * multiplier < 2**63:
        raise ValueError("Expected a nonnegative int64 timestamp with explicit units")
    return value * multiplier


@dataclass(frozen=True)
class Clock:
    reference_origin_ns: int
    phone_origin_ns: int
    reference_end_ns: int
    scale: float

    def map_ns(self, reference_ns: int) -> int | None:
        if not self.reference_origin_ns <= reference_ns <= self.reference_end_ns:
            return None
        return self.phone_origin_ns + round((reference_ns - self.reference_origin_ns) * self.scale)


def _initial_slope(points: list[tuple[int, int]]) -> float:
    # Repeated median with bounded, evenly spaced pivots for long PPS sequences.
    count = len(points)
    pivots = min(count, 65)
    slopes = []
    for i in range(pivots):
        x, y = points[i * (count - 1) // (pivots - 1)]
        slopes.append(median((b - y) / (a - x) for a, b in points if a != x))
    return median(slopes)


def fit_clock(events: list[dict], multiplier: int, tolerance_ns: int,
              max_drift_ppm: int) -> tuple[Clock | None, dict]:
    points = []
    indices = []
    uncertainties = []
    for index, event in enumerate(events):
        if event["trusted"] is not True:
            continue
        x = timestamp(event["reference_time"], multiplier)
        y = timestamp(event["phone_elapsed_ns"])
        if points and x <= points[-1][0]:
            raise ValueError("Common events must increase in reference time within a boot")
        points.append((x, y))
        indices.append(index)
        uncertainties.append(timestamp(event["uncertainty_ns"]))
    report = {"trusted_count": len(points), "ignored_count": len(events) - len(points)}
    if len(points) < 2:
        return None, dict(report, reason="insufficient_events")

    # Subtract integer origins before converting differences to floating point.
    x0, y0 = points[0]
    slope = _initial_slope(points)
    offsets = [(y - y0) - slope * (x - x0) for x, y in points]
    center = median(offsets)
    keep = [i for i, offset in enumerate(offsets) if abs(offset - center) <= tolerance_ns]
    report["outlier_indices"] = [indices[i] for i, offset in enumerate(offsets)
                                 if abs(offset - center) > tolerance_ns]
    if len(keep) < min(3, len(points)) or len(keep) * 2 <= len(points):
        return None, dict(report, reason="no_consensus")

    # Least squares on retained pairs. Integer sums avoid loss at Unix-scale epochs.
    x0, y0 = points[keep[0]]
    pairs = [(points[i][0] - x0, points[i][1] - y0) for i in keep]
    n = len(pairs)
    sx = sum(x for x, _ in pairs)
    sy = sum(y for _, y in pairs)
    numerator = n * sum(x * y for x, y in pairs) - sx * sy
    denominator = n * sum(x * x for x, _ in pairs) - sx * sx
    scale = numerator / denominator
    drift = (numerator - denominator) * 1_000_000 / denominator
    report["drift_ppm"] = drift
    if scale <= 0 or abs(drift) > max_drift_ppm:
        return None, dict(report, reason="drift_limit")
    intercept = round((sy - scale * sx) / n)
    residuals = [y - intercept - round(scale * x) for x, y in pairs]
    maximum = max(map(abs, residuals))
    uncertainty = maximum + max(uncertainties[i] for i in keep)
    report.update(inlier_count=n, max_abs_residual_ns=maximum,
                  rms_residual_ns=math.sqrt(sum(r * r for r in residuals) / n),
                  timing_uncertainty_ns=uncertainty)
    if uncertainty > tolerance_ns or y0 + intercept < 0:
        return None, dict(report, reason="timing_uncertain")
    return Clock(x0, y0 + intercept, points[keep[-1]][0], scale), report
