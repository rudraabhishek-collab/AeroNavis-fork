"""Unit tests for the IO-VNBD dataset adapter and 10 Hz benchmark."""

from __future__ import annotations

import os
import tempfile
import unittest
from pathlib import Path

from ml.src.data.iovnbd.adapter import (
    BENCHMARK_10HZ_INPUT_DOMAIN,
    IOVNBDValidationError,
    assert_not_100hz_tcn,
    build_10hz_benchmark_windows,
    evaluate_10hz_benchmark,
    inspect_iovnbd_csv,
    load_iovnbd_drive,
    resolve_iovnbd_root,
    split_drives_by_session,
)


def _write_synthetic_10hz_drive(
    path: Path, num_rows: int = 35, start_speed: float = 5.0, accel: float = 0.2
) -> None:
    lines = ["timestamp,accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z,speed_mps"]
    for i in range(num_rows):
        t = i * 0.1
        speed = start_speed + 0.05 * i
        lines.append(f"{t:.2f},{accel},0.0,9.81,0.0,0.0,0.01,{speed:.3f}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


class IOVNBDAdapterTests(unittest.TestCase):
    def test_valid_10hz_csv_flags_100hz_incompatibility_and_blocks_tcn(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            csv_path = Path(tmp) / "drive_10hz.csv"
            _write_synthetic_10hz_drive(csv_path, num_rows=10)
            report = inspect_iovnbd_csv(csv_path)
            self.assertEqual(report.row_count, 10)
            self.assertEqual(report.duplicate_timestamps, 0)
            self.assertEqual(report.non_finite_values, 0)
            self.assertAlmostEqual(report.estimated_hz, 10.0, places=1)
            self.assertFalse(report.compatible_with_100hz_tcn)

            with self.assertRaises(IOVNBDValidationError):
                assert_not_100hz_tcn(report, target_model_id="tcn_speed_change_v1")

    def test_missing_columns_raises_validation_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            csv_path = Path(tmp) / "bad.csv"
            csv_path.write_text("timestamp,accel_x\n0.0,0.1\n0.1,0.2\n", encoding="utf-8")
            with self.assertRaises(IOVNBDValidationError):
                inspect_iovnbd_csv(csv_path)

    def test_10hz_window_builder_produces_20x6_windows(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            csv_path = Path(tmp) / "drive_a.csv"
            _write_synthetic_10hz_drive(csv_path, num_rows=35)
            _, samples = load_iovnbd_drive(csv_path)
            x, y, drive_ids = build_10hz_benchmark_windows("drive_a", samples)
            self.assertEqual(x.shape, (2, 20, 6))
            self.assertEqual(y.shape, (2,))
            self.assertEqual(drive_ids, ["drive_a", "drive_a"])
            self.assertAlmostEqual(float(y[0]), 0.95, places=3)

    def test_drive_session_split_has_zero_leakage(self) -> None:
        splits = split_drives_by_session(["d1", "d2", "d3", "d4", "d5"], seed=42)
        self.assertEqual(len(splits["train"] | splits["val"] | splits["test"]), 5)
        self.assertEqual(splits["train"] & splits["val"], set())
        self.assertEqual(splits["train"] & splits["test"], set())
        self.assertEqual(splits["val"] & splits["test"], set())

        with self.assertRaises(IOVNBDValidationError):
            split_drives_by_session(["d1", "d1", "d2"])

    def test_renamed_identical_imu_rejected_even_with_changed_labels(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for idx in range(3):
                _write_synthetic_10hz_drive(root / f"drive_{idx}.csv", start_speed=5.0 + idx)
            with self.assertRaisesRegex(IOVNBDValidationError, "duplicated"):
                evaluate_10hz_benchmark(root)

    def test_env_root_and_10hz_benchmark_pipeline(self) -> None:
        old_env = os.environ.pop("AERONAVIS_DATA_ROOT", None)
        try:
            with self.assertRaises(IOVNBDValidationError):
                resolve_iovnbd_root()

            with tempfile.TemporaryDirectory() as tmp:
                iovnbd_dir = Path(tmp) / "iovnbd"
                iovnbd_dir.mkdir()
                for idx in range(4):
                    _write_synthetic_10hz_drive(
                        iovnbd_dir / f"session_{idx}.csv", num_rows=30, accel=0.2 + 0.01 * idx
                    )

                os.environ["AERONAVIS_DATA_ROOT"] = tmp
                report = evaluate_10hz_benchmark()
                self.assertEqual(report.input_domain, BENCHMARK_10HZ_INPUT_DOMAIN)
                self.assertEqual(report.window_shape, (1, 20, 6))
                self.assertFalse(report.compatible_with_100hz_tcn)
                self.assertEqual(report.drive_count, 4)
                self.assertEqual(sum(report.split_drive_counts.values()), 4)
                self.assertEqual(report.total_windows, 8)
                self.assertGreater(report.mean_accel_norm_mps2, 9.0)
                self.assertEqual(len(report.heldout_drive_metrics), report.split_drive_counts["test"])
                for metrics in report.heldout_drive_metrics.values():
                    self.assertGreaterEqual(metrics["mae_mps"], 0.0)
                    self.assertGreaterEqual(metrics["rmse_mps"], metrics["mae_mps"])
        finally:
            if old_env is not None:
                os.environ["AERONAVIS_DATA_ROOT"] = old_env
            else:
                os.environ.pop("AERONAVIS_DATA_ROOT", None)


if __name__ == "__main__":
    unittest.main()
