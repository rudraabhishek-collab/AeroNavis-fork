"""Complete trip-lifecycle outage replay runner for AeroNavis."""

from __future__ import annotations

from dataclasses import dataclass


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

    for ev in sorted(events, key=lambda e: e.time_ns):
        if ev.restarted:
            last_pos = None
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "PROCESS_RESTART", "pos_en": None, "reroutes": reroute_count})
            continue
        if not ev.mount_valid:
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "MOUNT_LOSS", "pos_en": last_pos, "reroutes": reroute_count})
            continue
        if ev.gnss_available and not ev.is_reflected:
            last_pos = ev.pos_en
            results.append({"time_ns": ev.time_ns, "guidance": "ACTIVE", "reason": "HEALTHY", "pos_en": last_pos, "reroutes": reroute_count})
        elif ev.is_reflected:
            results.append({"time_ns": ev.time_ns, "guidance": "PAUSED", "reason": "REFLECTED_FIX_REJECTED", "pos_en": last_pos, "reroutes": reroute_count})
        else:
            results.append({"time_ns": ev.time_ns, "guidance": "CAUTION", "reason": "GNSS_OUTAGE", "pos_en": last_pos, "reroutes": reroute_count})
    return results
