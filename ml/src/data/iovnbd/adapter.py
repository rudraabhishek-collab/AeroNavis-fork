"""IO-VNBD CSV ingestion, schema validation, and 10 Hz benchmark pipeline."""

from __future__ import annotations

import csv
import math
import os
import random
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Sequence

import numpy as np

from ml.src.data.cadence import checked_rate

REQUIRED_SMARTPHONE_COLUMNS = (
    "timestamp",
    "accel_x",
    "accel_y",
    "accel_z",
    "gyro_x",
    "gyro_y",
    "gyro_z",
)

BENCHMARK_10HZ_INPUT_DOMAIN = "smartphone_imu_10hz_benchmark"
BENCHMARK_10HZ_WINDOW_SIZE = 20
BENCHMARK_10HZ_STRIDE = 10


class IOVNBDValidationError(ValueError):
    """Raised when an IO-VNBD recording fails schema, rate, or split checks."""


@dataclass(frozen=True)
class IOVNBDDriveReport:
    """Per-drive quality and compatibility summary for an IO-VNBD recording."""

    file_name: str
    row_count: int
    duplicate_timestamps: int
    non_finite_values: int
    estimated_hz: float
    compatible_with_100hz_tcn: bool


@dataclass(frozen=True)
class IOVNBDSample:
    """Single IO-VNBD smartphone IMU measurement (~10 Hz)."""

    timestamp_s: float
    accel_x: float
    accel_y: float
    accel_z: float
    gyro_x: float
    gyro_y: float
    gyro_z: float
    speed_mps: float | None = None


@dataclass(frozen=True)
class Benchmark10HzReport:
    """Summary of the supplementary 10 Hz IO-VNBD evaluation benchmark."""

    input_domain: str
    window_shape: tuple[int, int, int]
    compatible_with_100hz_tcn: bool
    drive_count: int
    split_drive_counts: dict[str, int]
    total_windows: int
    mean_accel_norm_mps2: float
    heldout_mae_mps: float
    heldout_rmse_mps: float
    heldout_drive_metrics: dict[str, dict[str, float]]


def resolve_iovnbd_root(data_root: Path | None = None) -> Path:
    """Resolve `<AERONAVIS_DATA_ROOT>/iovnbd` outside the Git repository."""
    if data_root is None:
        raw_env = os.environ.get("AERONAVIS_DATA_ROOT", "").strip()
        if not raw_env:
            raise IOVNBDValidationError(
                "AERONAVIS_DATA_ROOT is not set; keep raw IO-VNBD files outside Git."
            )
        root = Path(raw_env).expanduser() / "iovnbd"
    else:
        root = Path(data_root)
    if not root.is_dir():
        raise IOVNBDValidationError(f"IO-VNBD directory does not exist: {root}")
    return root


def load_iovnbd_drive(
    csv_path: Path,
    required_columns: Iterable[str] = REQUIRED_SMARTPHONE_COLUMNS,
) -> tuple[IOVNBDDriveReport, tuple[IOVNBDSample, ...]]:
    """Validate and load an IO-VNBD CSV recording."""
    if not csv_path.exists():
        raise IOVNBDValidationError(f"Missing IO-VNBD file: {csv_path}")

    with csv_path.open("r", encoding="utf-8", newline="") as handle:
        reader = csv.DictReader(handle)
        fieldnames = tuple(reader.fieldnames or ())
        if len(set(fieldnames)) != len(fieldnames):
            raise IOVNBDValidationError("Duplicate CSV columns")
        required = set(REQUIRED_SMARTPHONE_COLUMNS).union(required_columns)
        missing = sorted(required.difference(fieldnames))
        if missing:
            raise IOVNBDValidationError(f"Missing required columns in {csv_path.name}: {missing}")
        has_speed = "speed_mps" in fieldnames

        samples: list[IOVNBDSample] = []
        timestamps: list[float] = []
        non_finite = 0
        for row in reader:
            try:
                ts, ax, ay, az, gx, gy, gz = (float(row[key]) for key in REQUIRED_SMARTPHONE_COLUMNS)
                spd = float(row["speed_mps"]) if has_speed and row["speed_mps"] != "" else None
            except (TypeError, ValueError) as exc:
                raise IOVNBDValidationError(f"Invalid numeric value at row {reader.line_num}") from exc
            vals = (ts, ax, ay, az, gx, gy, gz) + ((spd,) if spd is not None else ())
            non_finite += sum(1 for v in vals if not math.isfinite(v))
            timestamps.append(ts)
            samples.append(
                IOVNBDSample(
                    timestamp_s=ts,
                    accel_x=ax,
                    accel_y=ay,
                    accel_z=az,
                    gyro_x=gx,
                    gyro_y=gy,
                    gyro_z=gz,
                    speed_mps=spd,
                )
            )

    if len(timestamps) < 2:
        raise IOVNBDValidationError(f"Insufficient rows ({len(timestamps)}) in {csv_path.name}")

    duplicates = len(timestamps) - len(set(timestamps))
    deltas = [
        timestamps[i] - timestamps[i - 1]
        for i in range(1, len(timestamps))
        if timestamps[i] > timestamps[i - 1]
    ]
    mean_dt = sum(deltas) / len(deltas) if deltas else 0.0
    estimated_hz = (1.0 / mean_dt) if mean_dt > 0.0 else 0.0

    # AeroNavis tcn_speed_change_v1 requires 100 Hz (normalized_vehicle_flu_100hz).
    compatible_100hz = False
    if not non_finite and not duplicates and abs(estimated_hz - 100.0) <= 5.0:
        checked_rate(timestamps, 100, 5, IOVNBDValidationError)
        compatible_100hz = True

    report = IOVNBDDriveReport(
        file_name=csv_path.name,
        row_count=len(timestamps),
        duplicate_timestamps=duplicates,
        non_finite_values=non_finite,
        estimated_hz=round(estimated_hz, 2),
        compatible_with_100hz_tcn=compatible_100hz,
    )
    return report, tuple(samples)


def inspect_iovnbd_csv(
    csv_path: Path,
    required_columns: Iterable[str] = REQUIRED_SMARTPHONE_COLUMNS,
) -> IOVNBDDriveReport:
    """Validate an IO-VNBD CSV file and compute per-drive quality metrics."""
    report, _ = load_iovnbd_drive(csv_path, required_columns=required_columns)
    return report


def assert_not_100hz_tcn(
    report: IOVNBDDriveReport,
    target_model_id: str = "tcn_speed_change_v1",
) -> None:
    """Fail closed if a ~10 Hz IO-VNBD recording is passed to the 100 Hz TCN contract."""
    if not report.compatible_with_100hz_tcn:
        raise IOVNBDValidationError(
            f"Refusing to feed {report.file_name} ({report.estimated_hz} Hz) into "
            f"100 Hz model '{target_model_id}'; use the 10 Hz benchmark ([1, 20, 6]) instead."
        )


def build_10hz_benchmark_windows(
    drive_id: str,
    samples: Sequence[IOVNBDSample],
    window_size: int = BENCHMARK_10HZ_WINDOW_SIZE,
    stride: int = BENCHMARK_10HZ_STRIDE,
) -> tuple[np.ndarray, np.ndarray, list[str]]:
    """Build `[N, 20, 6]` 2-second windows at ~10 Hz tagged with `drive_id`."""
    if window_size <= 0 or stride <= 0:
        raise IOVNBDValidationError("window_size and stride must be positive.")
    if len(samples) < window_size:
        return (
            np.zeros((0, window_size, 6), dtype=np.float32),
            np.zeros((0,), dtype=np.float32),
            [],
        )

    checked_rate((s.timestamp_s for s in samples), 10, 1, IOVNBDValidationError)
    windows: list[np.ndarray] = []
    targets: list[float] = []
    drive_ids: list[str] = []
    for start in range(0, len(samples) - window_size + 1, stride):
        chunk = samples[start : start + window_size]
        arr = np.asarray(
            [[s.accel_x, s.accel_y, s.accel_z, s.gyro_x, s.gyro_y, s.gyro_z] for s in chunk],
            dtype=np.float32,
        )
        windows.append(arr)
        s0, s1 = chunk[0].speed_mps, chunk[-1].speed_mps
        if s0 is None or s1 is None or not math.isfinite(s1 - s0):
            raise IOVNBDValidationError("Missing or invalid speed label")
        if not np.isfinite(arr).all() or abs(s1 - s0) > np.finfo(np.float32).max:
            raise IOVNBDValidationError("Unrepresentable benchmark sample")
        targets.append(s1 - s0)
        drive_ids.append(drive_id)

    return np.stack(windows, axis=0), np.asarray(targets, dtype=np.float32), drive_ids


def split_drives_by_session(
    drive_ids: Sequence[str],
    train_ratio: float = 0.7,
    val_ratio: float = 0.15,
    seed: int = 42,
) -> dict[str, set[str]]:
    """Split complete drives/sessions into train/val/test with zero window leakage."""
    if not (0 < train_ratio < 1 and 0 < val_ratio < 1 and train_ratio + val_ratio < 1):
        raise IOVNBDValidationError("Require positive train, validation and test proportions")
    if len(drive_ids) < 3:
        raise IOVNBDValidationError(
            "At least 3 independent drives are required for train/val/test split."
        )
    if len(set(drive_ids)) != len(drive_ids):
        raise IOVNBDValidationError("Duplicate drive IDs detected before splitting.")

    ordered = sorted(drive_ids)
    random.Random(seed).shuffle(ordered)

    n = len(ordered)
    n_train = max(1, int(round(n * train_ratio)))
    n_val = max(1, int(round(n * val_ratio)))
    if n_train + n_val >= n:
        n_train = max(1, n - 2)
        n_val = 1

    splits = {
        "train": set(ordered[:n_train]),
        "val": set(ordered[n_train : n_train + n_val]),
        "test": set(ordered[n_train + n_val :]),
    }
    if (
        (splits["train"] & splits["val"])
        or (splits["train"] & splits["test"])
        or (splits["val"] & splits["test"])
    ):
        raise IOVNBDValidationError("Drive leakage detected across splits.")
    return splits


def evaluate_10hz_benchmark(
    iovnbd_dir: Path | None = None,
    seed: int = 42,
) -> Benchmark10HzReport:
    """Run the supplementary 10 Hz IO-VNBD benchmark from `AERONAVIS_DATA_ROOT/iovnbd`."""
    root = resolve_iovnbd_root(iovnbd_dir)
    csv_files = sorted(root.glob("*.csv"))
    if len(csv_files) < 3:
        raise IOVNBDValidationError(
            f"Expected at least 3 IO-VNBD drive CSVs in {root}, found {len(csv_files)}."
        )

    loaded: dict[str, tuple[IOVNBDDriveReport, tuple[IOVNBDSample, ...]]] = {}
    recordings = set()
    for path in csv_files:
        report, samples = load_iovnbd_drive(path)
        if report.non_finite_values > 0 or report.duplicate_timestamps > 0:
            raise IOVNBDValidationError(
                f"Drive {path.name} failed integrity checks "
                f"(duplicates={report.duplicate_timestamps}, non_finite={report.non_finite_values})."
            )
        # Guard: ensure ~10 Hz IO-VNBD data is never routed to 100 Hz tcn_speed_change_v1.
        try:
            assert_not_100hz_tcn(report)
        except IOVNBDValidationError:
            pass
        else:
            raise IOVNBDValidationError(
                f"Drive {path.name} reported {report.estimated_hz} Hz; expected ~10 Hz IO-VNBD data."
            )
        # Session names, timestamps and labels can change on re-export.
        # Compare the measured IMU channels independently of those fields.
        identity = tuple(
            (s.accel_x, s.accel_y, s.accel_z, s.gyro_x, s.gyro_y, s.gyro_z) for s in samples
        )
        if len(samples) < BENCHMARK_10HZ_WINDOW_SIZE or identity in recordings:
            raise IOVNBDValidationError(f"Short or duplicated recording: {path.name}")
        recordings.add(identity)
        loaded[path.stem] = (report, samples)

    splits = split_drives_by_session(list(loaded.keys()), seed=seed)

    total_windows = 0
    accel_norms: list[float] = []
    split_windows: dict[str, set[str]] = {"train": set(), "val": set(), "test": set()}
    split_xy: dict[str, list[tuple[str, float, np.ndarray, np.ndarray]]] = {
        "train": [],
        "val": [],
        "test": [],
    }

    for split_name, drive_set in splits.items():
        for drive_id in sorted(drive_set):
            report, samples = loaded[drive_id]
            x, y, win_drives = build_10hz_benchmark_windows(drive_id, samples)
            total_windows += int(x.shape[0])
            split_windows[split_name].update(win_drives)
            if x.shape[0] > 0:
                norms = np.linalg.norm(x[:, :, :3], axis=-1)
                accel_norms.append(float(np.mean(norms)))
                split_xy[split_name].append((drive_id, report.estimated_hz, x, y))

    if (
        (split_windows["train"] & split_windows["val"])
        or (split_windows["train"] & split_windows["test"])
        or (split_windows["val"] & split_windows["test"])
    ):
        raise IOVNBDValidationError("Window-level drive leakage detected across splits.")

    def _featurize(x_win: np.ndarray) -> np.ndarray:
        means = np.mean(x_win, axis=1)
        stds = np.std(x_win, axis=1)
        bias = np.ones((x_win.shape[0], 1), dtype=np.float64)
        return np.concatenate([means.astype(np.float64), stds.astype(np.float64), bias], axis=1)

    train_items = split_xy["train"]
    if train_items:
        x_train = np.concatenate([_featurize(x) for _, _, x, _ in train_items], axis=0)
        y_train = np.concatenate([y.astype(np.float64) for _, _, _, y in train_items], axis=0)
        reg = 1e-2 * np.eye(x_train.shape[1], dtype=np.float64)
        weights = np.linalg.solve(x_train.T @ x_train + reg, x_train.T @ y_train)
    else:
        weights = np.zeros((13,), dtype=np.float64)

    heldout_drive_metrics: dict[str, dict[str, float]] = {}
    all_abs_err: list[np.ndarray] = []
    all_sq_err: list[np.ndarray] = []
    for drive_id, hz, x_test, y_test in split_xy["test"]:
        preds = _featurize(x_test) @ weights
        err = preds - y_test.astype(np.float64)
        abs_err = np.abs(err)
        sq_err = err ** 2
        all_abs_err.append(abs_err)
        all_sq_err.append(sq_err)
        heldout_drive_metrics[drive_id] = {
            "estimated_hz": float(hz),
            "window_count": int(x_test.shape[0]),
            "mae_mps": round(float(np.mean(abs_err)), 4),
            "rmse_mps": round(float(np.sqrt(np.mean(sq_err))), 4),
        }

    heldout_mae = float(np.mean(np.concatenate(all_abs_err))) if all_abs_err else 0.0
    heldout_rmse = float(np.sqrt(np.mean(np.concatenate(all_sq_err)))) if all_sq_err else 0.0
    mean_norm = float(sum(accel_norms) / len(accel_norms)) if accel_norms else 0.0
    return Benchmark10HzReport(
        input_domain=BENCHMARK_10HZ_INPUT_DOMAIN,
        window_shape=(1, BENCHMARK_10HZ_WINDOW_SIZE, 6),
        compatible_with_100hz_tcn=False,
        drive_count=len(loaded),
        split_drive_counts={k: len(v) for k, v in splits.items()},
        total_windows=total_windows,
        mean_accel_norm_mps2=round(mean_norm, 4),
        heldout_mae_mps=round(heldout_mae, 4),
        heldout_rmse_mps=round(heldout_rmse, 4),
        heldout_drive_metrics=heldout_drive_metrics,
    )
