"""Leakage-free outage replay and baseline comparators for AeroNavis."""

from __future__ import annotations

import argparse
import json
from dataclasses import dataclass
from typing import Any


ALLOWED_MASK_DURATIONS_S = (10, 30, 60, 120)


@dataclass(frozen=True)
class OutageMask:
    start_ns: int
    duration_s: int

    def __post_init__(self) -> None:
        if self.duration_s not in ALLOWED_MASK_DURATIONS_S:
            raise ValueError(f"Unsupported mask duration: {self.duration_s}s")

    @property
    def end_ns(self) -> int:
        return self.start_ns + self.duration_s * 1_000_000_000

    def contains(self, timestamp_ns: int) -> bool:
        return self.start_ns <= timestamp_ns < self.end_ns


def apply_outage_masks(
    events: list[dict[str, Any]],
    masks: list[OutageMask],
) -> tuple[list[dict[str, Any]], int]:
    """Filter out GNSS events inside outage masks without leaking them."""
    filtered: list[dict[str, Any]] = []
    masked_count = 0
    for ev in sorted(events, key=lambda e: (e["arrival_time_ns"], e["measurement_time_ns"])):
        if ev.get("source") == "GNSS" and any(m.contains(ev["measurement_time_ns"]) for m in masks):
            masked_count += 1
            continue
        filtered.append(ev)
    return filtered, masked_count


def run_gnss_only(
    events: list[dict[str, Any]],
    masks: list[OutageMask],
) -> list[dict[str, Any]]:
    visible, _ = apply_outage_masks(events, masks)
    results: list[dict[str, Any]] = []
    for ev in visible:
        if ev.get("source") != "GNSS":
            continue
        results.append({
            "time_ns": ev["measurement_time_ns"],
            "comparator": "gnss_only",
            "pos_en": ev["pos_en"],
            "fix_state": "GNSS_GOOD",
            "guidance_state": "ACTIVE",
        })
    return results


def run_constant_velocity(
    events: list[dict[str, Any]],
    masks: list[OutageMask],
    query_times_ns: list[int],
) -> list[dict[str, Any]]:
    visible, _ = apply_outage_masks(events, masks)
    def available(event):
        return max(event["measurement_time_ns"], event["arrival_time_ns"])

    gnss_events = sorted((e for e in visible if e.get("source") == "GNSS"), key=available)

    last_trusted: dict[str, Any] | None = None
    gnss_idx = 0
    results: list[dict[str, Any]] = []

    for t_ns in sorted(query_times_ns):
        while gnss_idx < len(gnss_events) and available(gnss_events[gnss_idx]) <= t_ns:
            event = gnss_events[gnss_idx]
            if last_trusted is None or event["measurement_time_ns"] > last_trusted["measurement_time_ns"]:
                last_trusted = event
            gnss_idx += 1

        if last_trusted is None:
            results.append({
                "time_ns": t_ns,
                "comparator": "constant_velocity",
                "pos_en": None,
                "fix_state": "UNAVAILABLE",
                "guidance_state": "PAUSED",
            })
            continue

        dt_s = (t_ns - last_trusted["measurement_time_ns"]) / 1e9
        vx, vy = last_trusted["vel_en"]
        px, py = last_trusted["pos_en"]
        in_outage = any(m.contains(t_ns) for m in masks)
        results.append({
            "time_ns": t_ns,
            "comparator": "constant_velocity",
            "pos_en": [px + vx * dt_s, py + vy * dt_s],
            "fix_state": "INERTIAL_BOUNDED" if in_outage else "GNSS_GOOD",
            "guidance_state": "CAUTION" if in_outage else "ACTIVE",
        })
    return results


def main() -> None:
    parser = argparse.ArgumentParser(description="AeroNavis leakage-free outage replay")
    parser.add_argument("--input", required=True, help="Path to JSON event trace")
    parser.add_argument("--mask-start-s", type=int, default=0)
    parser.add_argument("--mask-duration-s", type=int, choices=ALLOWED_MASK_DURATIONS_S, default=10)
    args = parser.parse_args()

    with open(args.input, "r", encoding="utf-8") as fh:
        payload = json.load(fh)

    mask = OutageMask(start_ns=args.mask_start_s * 1_000_000_000, duration_s=args.mask_duration_s)
    out = run_constant_velocity(payload["events"], [mask], payload["query_times_ns"])
    print(json.dumps({"results": out}, indent=2))


if __name__ == "__main__":
    main()
