"""Offline scoring metadata only. Never append independent truth to phone streams."""

from __future__ import annotations

import itertools
import math
from bisect import bisect_right
from collections import Counter
from dataclasses import asdict

from ..archive.reader import TripArchive
from .clock import fit_clock, timestamp

UNITS = {"ns": 1, "us": 1_000, "ms": 1_000_000}
MAX_ACCURACY_M = 0.5


def _finite(value):
    return type(value) in (int, float) and math.isfinite(value)


def _outages(intervals, multiplier):
    result = []
    for start, end in intervals:
        start, end = timestamp(start, multiplier), timestamp(end, multiplier)
        if start >= end or (result and start < result[-1][1]):
            raise ValueError("Outages must be sorted, disjoint, positive intervals")
        result.append((start, end))
    return result


def _coverage(samples, clock, multiplier, outages, gap_limit):
    """Closed spans between consecutive good samples. Never skip a failed row."""
    spans = []
    mapped = []
    reasons = Counter()
    previous = None
    previous_good = False
    previous_index = None
    outage_ends = [end for _, end in outages]
    for sample in samples:
        ref = timestamp(sample["reference_time"], multiplier)
        if previous is not None and ref <= previous:
            raise ValueError("Reference samples must strictly increase within a boot")
        phone = clock.map_ns(ref) if clock else None
        if phone is not None and mapped and mapped[-1] is not None and phone <= mapped[-1]:
            raise ValueError("Reference timestamps collapse after mapping")
        if phone is not None and mapped and mapped[-1] is not None and phone - mapped[-1] > gap_limit:
            reasons["long_gap"] += 1
        mapped.append(phone)
        accuracy = sample.get("accuracy_m")
        index = bisect_right(outage_ends, ref)
        start = outages[index][0] if index < len(outages) else None
        if phone is None:
            reasons["outside_sync"] += 1
        elif sample.get("fix_valid") is not True:
            reasons["lost_fix"] += 1
        elif not _finite(accuracy) or not 0 <= accuracy <= MAX_ACCURACY_M:
            reasons["poor_accuracy"] += 1
        elif start is not None and start < ref:
            reasons["declared_outage"] += 1
        else:
            # Only neighbouring good rows in the same outage-free interval
            # can define a continuous span. A start boundary closes that span.
            if previous_good and index == previous_index and phone - mapped[-2] <= gap_limit:
                spans[-1][1] = phone
            else:
                spans.append([phone, phone])
            if start == ref:
                reasons["declared_outage"] += 1
            previous_good = start != ref
            previous_index = index
            previous = ref
            continue
        previous_good = False
        previous = ref
    return spans, mapped, dict(reasons)


def _epoch(imu, source, multiplier, policy):
    clock, fit = fit_clock(source.get("events", []), multiplier,
                           policy["max_timing_error_ns"], policy["max_abs_drift_ppm"])
    outages = _outages(source.get("outages", []), multiplier)
    spans, mapped, flags = _coverage(source.get("samples", []), clock, multiplier,
                                     outages, policy["max_reference_gap_ns"])
    starts = [a for a, _ in spans]
    excluded_starts = {clock.map_ns(a) for a, _ in outages} if clock else set()

    def valid(t):
        if t is None or t in excluded_starts:
            return False
        i = bisect_right(starts, t) - 1
        return i >= 0 and t <= spans[i][1]

    begin = min(times[0] for times in imu.values() if times)
    end = max(times[-1] for times in imu.values() if times)
    available = sum(max(0, min(end, b) - max(begin, a)) for a, b in spans)
    return {
        "clock": asdict(clock) if clock else None,
        "fit": fit,
        "flags": flags,
        "coverage_spans_ns": spans,
        "excluded_boundaries_ns": sorted(t for t in excluded_starts if t is not None),
        "reference_phone_ns": mapped,
        "reference_valid": [valid(t) for t in mapped],
        "truth_valid": {name: [valid(t) for t in times] for name, times in imu.items()},
        "imu_gap_count": {
            name: sum(b - a > 25_000_000 for a, b in itertools.pairwise(times))
            for name, times in imu.items()
        },
        "duration_ns": end - begin,
        "unavailable_ns": end - begin - available,
    }


def align_drive(archive: TripArchive, reference: dict) -> dict:
    """Align one accepted archive and its separate, private reference sidecar."""
    if reference.get("drive_id") != archive.drive_id:
        raise ValueError("Reference drive mismatch")
    if reference.get("schema_version") != "1.0.0" or reference.get("independent") is not True:
        raise ValueError("Expected independent reference schema 1.0.0")
    version = reference["source_version"]
    if not isinstance(version, str) or not version.strip():
        raise ValueError("Missing reference source version")
    unit = reference["reference_time_unit"]
    if unit not in UNITS:
        raise ValueError("Reference timestamps require ns, us or ms")
    lever = reference["antenna_to_imu_flu_cm"]
    if not isinstance(lever, list) or len(lever) != 3 or not all(map(_finite, lever)):
        raise ValueError("Expected three finite antenna-to-IMU components in cm")
    policy = {key: timestamp(reference[key]) for key in
              ("max_timing_error_ns", "max_abs_drift_ppm", "max_reference_gap_ns")}
    if not policy["max_reference_gap_ns"] or policy["max_abs_drift_ppm"] >= 1_000_000:
        raise ValueError("Invalid gap or drift limit")

    groups = {}
    for name in ("accel", "gyro"):
        for row in archive.streams[name]:
            epoch = row["boot_epoch"]
            times = groups.setdefault(epoch, {"accel": [], "gyro": []})[name]
            t = timestamp(row["measurement_time_ns"])
            if times and times[-1] >= t:
                raise ValueError("IMU measurement times must strictly increase within each boot")
            times.append(t)
    if not groups or not isinstance(reference["epochs"], dict) or not set(reference["epochs"]).issubset(groups):
        raise ValueError("Missing IMU or unexpected reference boot")
    epochs = {key: _epoch(imu, reference["epochs"].get(key, {}), UNITS[unit], policy)
              for key, imu in groups.items()}
    return {
        "alignment_version": "1.0.0",
        "archive_version": archive.manifest["schema_version"],
        "reference_schema_version": reference["schema_version"],
        "reference_source_version": version,
        "reference_time_unit": unit,
        "drive_id": archive.drive_id,
        "antenna_to_imu_flu_cm": list(lever),
        "policy": dict(policy, max_accuracy_m=MAX_ACCURACY_M),
        "epochs": epochs,
        "duration_ns": sum(e["duration_ns"] for e in epochs.values()),
        "unavailable_ns": sum(e["unavailable_ns"] for e in epochs.values()),
    }
