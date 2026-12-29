"""Illustrative lifecycle rules only. Not an Android qualification runner."""

from __future__ import annotations

from dataclasses import dataclass
from math import dist, isfinite


@dataclass(frozen=True)
class TripEvent:
    time_ns: int
    network_available: bool
    gnss_available: bool
    mount_valid: bool
    is_reflected: bool = False
    restarted: bool = False
    pos_en: tuple[float, float] = (0.0, 0.0)


def replay_trip(events: list[TripEvent]) -> list[dict]:
    results: list[dict] = []
    last_pos: tuple[float, float] | None = None
    reroute_count = 0
    last_fix_ns = None

    for ev in sorted(events, key=lambda e: e.time_ns):
        if ev.restarted:
            last_pos = None
            last_fix_ns = None
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "PROCESS_RESTART", "pos_en": None, "reroutes": reroute_count})
            continue
        if not ev.mount_valid:
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "MOUNT_LOSS", "pos_en": last_pos, "reroutes": reroute_count})
            continue
        # Reflection labels are independent ground truth and never estimator inputs.
        elapsed = (ev.time_ns - last_fix_ns) / 1e9 if last_fix_ns is not None else None
        plausible = all(isfinite(v) for v in ev.pos_en) and (
            last_pos is None or (elapsed > 0 and dist(last_pos, ev.pos_en) <= 60 * elapsed + 15))
        if ev.gnss_available and plausible:
            last_fix_ns = ev.time_ns
            last_pos = ev.pos_en
            results.append({"time_ns": ev.time_ns, "guidance": "ACTIVE", "reason": "HEALTHY", "pos_en": last_pos, "reroutes": reroute_count})
        elif ev.gnss_available:
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "REFLECTED_FIX_REJECTED", "pos_en": last_pos, "reroutes": reroute_count})
        else:
            results.append({"time_ns": ev.time_ns, "guidance": "CAUTION", "reason": "GNSS_OUTAGE", "pos_en": last_pos, "reroutes": reroute_count})
    return results
