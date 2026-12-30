"""Build one drive at a time. Reference speed is used only by the label path."""

from __future__ import annotations

import hashlib
import json
import math
from array import array
from bisect import bisect_right
from dataclasses import dataclass

from ..sync import align_drive

STEP = 10_000_000
SIZE = 200
DURATION = SIZE * STEP
MAX_GAP = 25_000_000
VERSION = "1.0.0"
CHANNELS = [
    "accel_x_mps2",
    "accel_y_mps2",
    "accel_z_mps2",
    "gyro_x_rads",
    "gyro_y_rads",
    "gyro_z_rads",
]


@dataclass(frozen=True)
class Mount:
    mount_id: str
    boot_epoch: str
    valid_from_ns: int
    valid_until_ns: int  # exclusive, e.g. first slip or handling event
    phone_to_flu: tuple | None = None


@dataclass(frozen=True)
class Window:
    drive_id: str
    drive_group: str
    split: str
    manifest_sha256: str
    boot_epoch: str
    window_end_time_ns: int
    quality_mask: tuple
    tensor: tuple
    delta_v_forward_mps: float


class Rejected(ValueError):
    """One unusable candidate. Never replace rejected data with zeros."""


def _digest(data):
    encoded = json.dumps(data, sort_keys=True, separators=(",", ":"), allow_nan=False)
    return hashlib.sha256(encoded.encode()).hexdigest()


def _assignment(manifest, drive):
    payload = dict(manifest)
    if payload.pop("manifest_sha256") != _digest(payload) or payload["schema_version"] != VERSION:
        raise ValueError("Invalid split manifest")
    matches = [name for name, drives in payload["splits"].items() for d in drives if d == drive]
    if len(matches) != 1 or matches[0] not in ("train", "calibration", "sealed_test"):
        raise ValueError("Drive must belong to exactly one split")
    return matches[0]


def _finite(x):
    return type(x) in (float, int) and math.isfinite(x)


def _dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def _check_rotation(matrix):
    if len(matrix) != 3 or any(len(v) != 3 or not all(map(_finite, v)) for v in matrix):
        raise ValueError("Expected a finite 3x3 rotation")
    a, b, c = matrix
    cross = (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    if abs(_dot(cross, c) - 1) > 1e-5 or any(
        abs(_dot(v, w) - int(i == j)) > 1e-5
        for i, v in enumerate(matrix)
        for j, w in enumerate(matrix)
    ):
        raise ValueError("Expected a right-handed orthonormal rotation")


def _grid(rows, times, valid, name, mount, start, drive, split):
    # Hold the latest measured sample. Inspect even discarded high-rate events.
    index = bisect_right(times, start + STEP) - 1
    if index < 0 or times[index] < start:
        raise Rejected("short")
    previous = start
    result = []
    vector = None
    for tick in range(start + STEP, start + DURATION + 1, STEP):
        while index < len(rows) and times[index] <= tick:
            row = rows[index]
            if times[index] - previous > MAX_GAP:
                raise Rejected("gap")
            if row.get("drive_id", drive) != drive or row.get("split", split) != split:
                raise Rejected("boundary")
            if not valid[index]:
                raise Rejected("sync")
            if (
                row.get("schema_version") != VERSION
                or row.get("quality") != "GOOD"
                or row.get("source") != name.upper()
                or row.get("units") != ("m/s^2" if name == "accel" else "rad/s")
            ):
                raise Rejected("quality")
            values = row.get("values")
            if (
                not isinstance(values, (list, tuple))
                or len(values) != 3
                or not all(map(_finite, values))
            ):
                raise Rejected("values")
            if row.get("frame") == "PHONE" and mount.phone_to_flu is not None:
                vector = tuple(_dot(axis, values) for axis in mount.phone_to_flu)
            elif row.get("frame") == "VEHICLE_FLU":
                vector = tuple(values)
            else:
                raise Rejected("frame")
            previous = times[index]
            index += 1
        if tick - previous > MAX_GAP:
            raise Rejected("gap")
        result.append(vector)
    if start + DURATION - previous >= STEP:
        raise Rejected("short")
    return result


def _speed(points, t):
    i = bisect_right(points, t, key=lambda point: point[0]) - 1
    if i < 0:
        raise Rejected("speed")
    a, x = points[i]
    if not _finite(x):
        raise Rejected("speed")
    if t == a:
        return x
    if i + 1 == len(points) or not _finite(points[i + 1][1]):
        raise Rejected("speed")
    b, y = points[i + 1]
    return x + (y - x) * ((t - a) / (b - a))


def generate(archive, reference, manifest, mount, ends_ns, rejections):
    """Yield raw examples for requested ends in one verified mount interval."""
    drive = archive.drive_id
    split = _assignment(manifest, drive)
    calibration = archive.manifest["calibration_ref"]
    boot = mount.boot_epoch
    if archive.manifest["schema_version"] != VERSION:
        raise ValueError("Unsupported archive version")
    if mount.phone_to_flu is not None:
        _check_rotation(mount.phone_to_flu)
    epoch = align_drive(archive, reference)["epochs"][boot]
    samples = reference["epochs"].get(boot, {}).get("samples", [])
    points = [
        (t, row.get("forward_speed_mps"))
        for t, row, ok in zip(epoch["reference_phone_ns"], samples, epoch["reference_valid"])
        if ok
    ]
    streams = {}
    for name in ("accel", "gyro"):
        rows = [r for r in archive.streams[name] if r["boot_epoch"] == boot]
        streams[name] = rows, [r["measurement_time_ns"] for r in rows], epoch["truth_valid"][name]
    for end in ends_ns:
        if type(end) is not int:
            raise ValueError("Expected integer nanoseconds")
        start = end - DURATION
        try:
            if (
                calibration["yaw_resolved"] is not True
                or calibration["mount_id"] != mount.mount_id
                or not mount.valid_from_ns <= start < end < mount.valid_until_ns
            ):
                raise Rejected("mount")
            if not any(a <= start and end <= b for a, b in epoch["coverage_spans_ns"]) or any(
                start <= t <= end for t in epoch["excluded_boundaries_ns"]
            ):
                raise Rejected("sync")
            accel, gyro = (
                _grid(*streams[name], name, mount, start, drive, split)
                for name in ("accel", "gyro")
            )
            delta = _speed(points, end) - _speed(points, start)
            if not -30 <= delta <= 30:
                raise Rejected("speed")
            yield Window(
                drive,
                archive.manifest["grouping_id"]["driver_group"],
                split,
                manifest["manifest_sha256"],
                boot,
                end,
                (True,) * SIZE,
                tuple(a + g for a, g in zip(accel, gyro)),
                delta,
            )
        except Rejected as error:
            rejections[str(error)] += 1


def _validate(window):
    if (
        len(window.tensor) != SIZE
        or window.quality_mask != (True,) * SIZE
        or any(len(row) != 6 or not all(map(_finite, row)) for row in window.tensor)
    ):
        raise ValueError("Expected 200 valid, finite six-channel samples")


def fit_normalization(windows):
    """Streaming population moments across accepted training tensors."""
    mean, sums = [0.0] * 6, [0.0] * 6
    count = 0
    digest = None
    for window in windows:
        if window.split != "train" or digest not in (None, window.manifest_sha256):
            raise ValueError("Expected training examples from one split manifest")
        _validate(window)
        digest = window.manifest_sha256
        for row in window.tensor:
            count += 1
            for c, x in enumerate(row):
                diff = x - mean[c]
                mean[c] += diff / count
                sums[c] += diff * (x - mean[c])
    if not count or any(s <= 0 for s in sums):
        raise ValueError("Need training data with variation in all six channels")
    data = {
        "schema_version": VERSION,
        "preprocessing_version": VERSION,
        "channels": CHANNELS.copy(),
        "mean": mean,
        "std": [math.sqrt(s / count) for s in sums],
        "manifest_sha256": digest,
    }
    return dict(data, norm_stats_sha256=_digest(data))


def normalize(window, metadata):
    """Return only the 200 x 6 model input. Validate frozen metadata before use."""
    _validate(window)
    data = dict(metadata)
    if (
        data.pop("norm_stats_sha256") != _digest(data)
        or data["channels"] != CHANNELS
        or data["schema_version"] != VERSION
        or data["preprocessing_version"] != VERSION
        or data["manifest_sha256"] != window.manifest_sha256
        or len(data["mean"]) != 6
        or len(data["std"]) != 6
        or min(data["std"]) <= 0
    ):
        raise ValueError("Incompatible normalization metadata")
    tensor = []
    for row in window.tensor:
        values = array("f", ((x - data["mean"][c]) / data["std"][c] for c, x in enumerate(row)))
        if not all(map(math.isfinite, values)):
            raise ValueError("Non-finite float32 input")
        tensor.append(tuple(values))
    return tuple(tensor)
