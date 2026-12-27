"""Archive reader compatibility test for exported recorder outputs (Issue #13)."""

from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from ml.src.data.archive.reader import MissingStreamError, read_trip_archive


class RecorderArchiveCompatTests(unittest.TestCase):
    def test_exported_recorder_archive_opens_with_reader(self) -> None:
        boot = "550e8400-e29b-41d4-a716-446655440000"
        with tempfile.TemporaryDirectory() as tmp:
            export_dir = Path(tmp) / "drive-rec-compat-01"
            export_dir.mkdir(parents=True)

            accel = '{"schema_version":"1.0.0","source":"ACCEL","boot_epoch":"' + boot + '","sequence":0,"measurement_time_ns":1000000000,"arrival_time_ns":1005000000,"units":"m/s^2","frame":"VEHICLE_FLU","quality":"GOOD","accuracy":0.05,"values":[1.0,0.0,9.81]}\n'
            gyro = '{"schema_version":"1.0.0","source":"GYRO","boot_epoch":"' + boot + '","sequence":0,"measurement_time_ns":1000000000,"arrival_time_ns":1005000000,"units":"rad/s","frame":"VEHICLE_FLU","quality":"GOOD","accuracy":0.002,"values":[0.0,0.0,0.01]}\n'
            gnss = '{"schema_version":"1.0.0","source":"GNSS","boot_epoch":"' + boot + '","sequence":0,"measurement_time_ns":1000000000,"arrival_time_ns":1045000000,"units":"deg","frame":"WGS84","quality":"GOOD","accuracy":3.5,"values":[0.0,0.0,100.0]}\n'

            streams = {}
            for name, content in [("accel", accel), ("gyro", gyro), ("gnss", gnss)]:
                fn = f"{name}.jsonl"
                raw = content.encode("utf-8")
                (export_dir / fn).write_bytes(raw)
                streams[name] = {
                    "filename": fn,
                    "sha256": hashlib.sha256(raw).hexdigest(),
                    "record_count": 1,
                }

            manifest = {
                "schema_version": "1.0.0",
                "drive_id": "drive-rec-compat-01",
                "grouping_id": {"driver_group": "drv-1", "route_group": "rte-1", "device_tier": "mid"},
                "boot_epochs": [boot],
                "calibration_ref": {"mount_id": "mount-1", "yaw_resolved": True, "stationary_bias_id": "bias-1"},
                "consent_eligibility": {
                    "consent_granted": True,
                    "consent_ref_id": "consent-test-001",
                    "consent_generation": 1,
                    "retention_expiry_utc": "2099-12-31T00:00:00Z",
                },
                "channel_inventory": {
                    "accel": {"units": "m/s^2", "frame": "VEHICLE_FLU", "nominal_hz": 100},
                    "gyro": {"units": "rad/s", "frame": "VEHICLE_FLU", "nominal_hz": 100},
                    "gnss": {"units": "deg", "frame": "WGS84", "nominal_hz": 1},
                },
                "streams": streams,
            }
            (export_dir / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8")

            archive = read_trip_archive(export_dir)
            self.assertEqual(archive.drive_id, "drive-rec-compat-01")
            self.assertEqual(len(archive.streams["accel"]), 1)
            self.assertEqual(len(archive.streams["gyro"]), 1)
            self.assertEqual(len(archive.streams["gnss"]), 1)

    def test_unfinalized_directory_without_manifest_fails_reader(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            incomplete = Path(tmp) / "drive-incomplete"
            incomplete.mkdir(parents=True)
            (incomplete / "accel.jsonl").write_text("{}\n", encoding="utf-8")
            with self.assertRaises(MissingStreamError):
                read_trip_archive(incomplete)


if __name__ == "__main__":
    unittest.main()
