"""Check the redacted physical cohort ledger without printing trip identifiers."""

from __future__ import annotations

import argparse
import json
import math
import re
from collections import Counter
from pathlib import Path

LEDGER = Path(__file__).with_name("FIELD_COHORT_LEDGER.md")
SCENARIOS = ("open_sky", "tunnel", "urban_fork", "thermal")
NETWORKS = ("offline", "connected")
HEADER = "Trip ID|Scenario|Network|Source|Consent|Mount|Operator|Reference|Clock|Phone fill|Scored s|Gap s|Result"
REQUIRED = {
    "Source": "physical",
    "Consent": "verified",
    "Mount": "rigid",
    "Operator": "passenger_signed",
    "Reference": "RTK-GNSS/INS",
    "Clock": "aligned",
    "Phone fill": "no",
}


def audit_segment(segment: dict) -> tuple[bool, str]:
    """Reject unscored segments or any segment filled by the phone under test."""
    if segment.get("aborted", False) is not False:
        return False, "ABORTED_RUN"
    if segment.get("independent_reference_valid") is not True:
        return False, "UNSCORED_REFERENCE_GAP"
    if segment.get("filled_by_phone_under_test") is not False:
        return False, "INVALID_SELF_REFERENCE"
    return True, "ELIGIBLE_SCORED"


def interval_totals(run: dict) -> tuple[float, float]:
    """Count only independent fixes. Missing time within the run is unscored."""
    if not isinstance(run, dict) or not isinstance(run.get("intervals"), list):
        raise TypeError("invalid run")
    duration = run.get("duration_ms")
    if type(duration) is not int or duration <= 0:
        raise ValueError("invalid duration")
    previous_end = scored = 0
    for segment in run["intervals"]:
        if not isinstance(segment, dict):
            raise TypeError("invalid interval")
        start, end = segment.get("start_ms"), segment.get("end_ms")
        if (
            type(start) is not int
            or type(end) is not int
            or not previous_end <= start < end <= duration
        ):
            raise ValueError("unordered, overlapping or out-of-range interval")
        previous_end = end
        if segment.get("filled_by_phone_under_test") is not False:
            raise ValueError("phone fill or missing provenance")
        eligible, reason = audit_segment(segment)
        if reason == "ABORTED_RUN":
            raise ValueError("aborted interval")
        accuracy = segment.get("accuracy_m")
        if eligible and type(accuracy) in (float, int) and 0 <= accuracy <= 0.5:
            scored += end - start
    return scored / 1000, (duration - scored) / 1000


def audit_ledger(
    markdown: str, intervals: dict | None = None
) -> tuple[list[str], list[str]]:
    sections = markdown.split("## Physical run records")
    if len(sections) != 2:
        return [], ["Expected one physical run table"]
    lines = sections[1].split("\n## ", 1)[0].strip().splitlines()
    columns = HEADER.split("|")

    def cells(line: str) -> list[str]:
        return [
            value.strip()
            for value in line.strip().removeprefix("|").removesuffix("|").split("|")
        ]

    if (
        len(lines) < 2
        or cells(lines[0]) != columns
        or len(cells(lines[1])) != len(columns)
        or not all(re.fullmatch(r":?-{3,}:?", cell) for cell in cells(lines[1]))
    ):
        return [], ["Invalid physical run table header"]

    seen = set()
    counts = Counter()
    exclusions = Counter()
    errors = []
    gaps = 0.0
    for number, line in enumerate(lines[2:], 1):
        fields = cells(line)
        if len(fields) != len(columns) or not all(fields):
            errors.append(f"Row {number}: incomplete record")
            continue
        row = dict(zip(columns, fields))
        trip = row["Trip ID"].casefold()
        if not re.fullmatch(r"[a-z0-9_-]+", trip) or "pending" in trip or trip in seen:
            errors.append(f"Row {number}: invalid or repeated trip ID")
            continue
        seen.add(trip)
        scenario, network = row["Scenario"], row["Network"]
        if scenario not in SCENARIOS or network not in NETWORKS:
            errors.append(f"Row {number}: unknown scenario or network")
            continue
        try:
            scored, gap = float(row["Scored s"]), float(row["Gap s"])
            if not all(math.isfinite(v) and v >= 0 for v in (scored, gap)):
                raise ValueError
        except ValueError:
            errors.append(f"Row {number}: invalid durations")
            continue
        result = row["Result"]
        if result in ("aborted", "excluded") and scored == 0:
            exclusions[result] += 1
            continue
        missing = [key for key, value in REQUIRED.items() if row[key] != value]
        if result != "accepted" or scored == 0 or missing:
            errors.append(
                f"Row {number}: ineligible run ({', '.join(missing) or 'result or scored time'})"
            )
            continue
        if intervals is not None:
            try:
                expected = interval_totals(intervals[row["Trip ID"]])
            except (KeyError, TypeError, ValueError, OverflowError):
                errors.append(f"Row {number}: missing or invalid reference intervals")
                continue
            if (scored, gap) != expected:
                errors.append(
                    f"Row {number}: duration totals disagree with reference intervals"
                )
                continue
        counts[scenario, network] += 1
        gaps += gap

    report = []
    for scenario in SCENARIOS:
        offline, connected = (counts[scenario, mode] for mode in NETWORKS)
        report.append(f"{scenario}: offline={offline}, connected={connected}")
        if offline + connected < 5 or not (offline and connected):
            errors.append(
                f"{scenario}: require at least five trips covering both network modes"
            )
    report.append(
        f"Accepted-run gaps={gaps:g}s, aborted={exclusions['aborted']}, excluded={exclusions['excluded']}"
    )
    return report, errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ledger", type=Path, nargs="?", default=LEDGER)
    parser.add_argument(
        "--intervals", type=Path, help="Private redacted reference interval JSON"
    )
    args = parser.parse_args()
    try:
        intervals = None
        if args.intervals:
            intervals = json.loads(args.intervals.read_text(encoding="utf-8"))
            if not isinstance(intervals, dict):
                raise ValueError("expected a mapping")
        report, errors = audit_ledger(
            args.ledger.read_text(encoding="utf-8"), intervals
        )
    except (OSError, ValueError):
        print("HOLD: cannot read ledger or reference intervals")
        return 1
    print(*report, *errors, "HOLD" if errors else "PASS", sep="\n")
    return int(bool(errors))


if __name__ == "__main__":
    raise SystemExit(main())
