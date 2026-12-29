"""Validate a private, licensed collection before partitioning. No raw data is copied."""

from collections import defaultdict
from hashlib import sha256
from pathlib import Path
from statistics import median

from .reader import read_trip_archive


def screen(directories: list[Path], *, source: str, version: str, license_reference: str) -> dict:
    """Return local provenance and per-epoch cadence. Eligibility still requires reference alignment."""
    if not directories or not all(v.strip() for v in (source, version, license_reference)):
        raise ValueError("Missing archive or provenance")
    seen = set()
    digests = set()
    drives = []
    for directory in sorted(directories):
        archive = read_trip_archive(directory, seen)
        streams = archive.manifest["streams"]
        identity = sha256("".join(streams[name]["sha256"] for name in ("accel", "gyro")).encode()).hexdigest()
        if identity in digests:
            raise ValueError("Duplicate IMU content")
        digests.add(identity)
        rates = []
        for name in ("accel", "gyro"):
            epochs = defaultdict(list)
            for row in archive.streams[name]:
                epochs[row["boot_epoch"]].append(row["measurement_time_ns"])
            for epoch in sorted(archive.manifest["boot_epochs"]):
                times = epochs[epoch]
                gaps = [b-a for a, b in zip(times, times[1:])]
                interval = median(gaps) if gaps else 0
                rates.append(dict(stream=name, samples=len(times),
                                  median_hz=1e9/interval if interval > 0 else None,
                                  max_gap_ns=max(gaps, default=None),
                                  cadence_ok=len(times) >= 200 and min(gaps) > 0
                                  and interval <= 10_000_000 and max(gaps) <= 25_000_000))
        drives.append(dict(content_hash=identity, streams=rates,
                           manifest_sha256=sha256((directory / "manifest.json").read_bytes()).hexdigest(),
                           status="CHECK_REFERENCE_AND_MOUNT" if all(r["cadence_ok"] for r in rates)
                           else "REJECT_TIMING"))
    return dict(source=source, version=version, license_reference=license_reference, drives=drives)
