"""Tests for Issue #10 consented trip archive reader."""

from __future__ import annotations

import json
import shutil
import tempfile
import unittest
from pathlib import Path

from ml.src.data.archive.reader import (
    ChecksumMismatchError,
    ConsentError,
    DuplicateDriveIdError,
    InvalidStreamRecordError,
    MissingStreamError,
    PathTraversalError,
    UnsupportedVersionError,
    read_trip_archive,
)

FIXTURE_DIR = (
    Path(__file__).resolve().parents[3]
    / "datasets"
    / "schemas"
    / "archive"
    / "fixtures"
    / "synthetic_valid"
)


class TripArchiveReaderTests(unittest.TestCase):
    def test_intake_preserves_provenance_and_rejects_short_streams(self):
        from ml.src.data.archive.intake import screen
        result = screen([FIXTURE_DIR], source="fixture", version="v1", license_reference="test only")
        self.assertEqual(result["drives"][0]["status"], "REJECT_TIMING")
        self.assertEqual(len(result["drives"][0]["manifest_sha256"]),64)
        with self.assertRaises(ValueError):
            screen([FIXTURE_DIR], source="fixture", version="v1", license_reference="")

    def test_reads_valid_synthetic_archive(self) -> None:
        seen: set[str] = set()
        archive = read_trip_archive(FIXTURE_DIR, seen_drive_ids=seen)
        self.assertEqual(archive.drive_id, "drive-synthetic-001")
        self.assertEqual(archive.stream_names(), ["accel", "gyro", "gnss"])
        self.assertEqual(len(archive.streams["accel"]), 2)
        self.assertEqual(len(archive.streams["gyro"]), 2)
        self.assertEqual(len(archive.streams["gnss"]), 1)
        self.assertIn("drive-synthetic-001", seen)

    def test_rejects_one_byte_corruption(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            copy_dir = Path(tmp) / "drive"
            shutil.copytree(FIXTURE_DIR, copy_dir)
            accel_path = copy_dir / "accel.jsonl"
            raw = accel_path.read_bytes()
            # Flip one byte in the payload
            corrupted = raw[:-2] + (b"9" if raw[-2:-1] != b"9" else b"8") + raw[-1:]
            accel_path.write_bytes(corrupted)
            with self.assertRaises(ChecksumMismatchError):
                read_trip_archive(copy_dir)

    def test_rejects_duplicate_drive_id(self) -> None:
        seen = {"drive-synthetic-001"}
        with self.assertRaises(DuplicateDriveIdError):
            read_trip_archive(FIXTURE_DIR, seen_drive_ids=seen)

    def test_rejects_expired_or_ambiguous_retention(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp) / "archive"
            shutil.copytree(FIXTURE_DIR, directory)
            path = directory / "manifest.json"
            manifest = json.loads(path.read_text())
            for expiry in ("2000-01-01T00:00:00Z", "2099-01-01T00:00:00", "not-a-time"):
                manifest["consent_eligibility"]["retention_expiry_utc"] = expiry
                path.write_text(json.dumps(manifest))
                with self.subTest(expiry=expiry), self.assertRaises(ConsentError):
                    read_trip_archive(directory)

    def test_stream_metadata_must_match_actual_frame(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp) / "archive"
            shutil.copytree(FIXTURE_DIR, directory)
            path = directory / "manifest.json"
            manifest = json.loads(path.read_text())
            manifest["channel_inventory"]["accel"]["frame"] = "PHONE"
            path.write_text(json.dumps(manifest))
            with self.assertRaises(InvalidStreamRecordError):
                read_trip_archive(directory)

    def test_rejects_missing_consent_metadata(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            copy_dir = Path(tmp) / "drive"
            shutil.copytree(FIXTURE_DIR, copy_dir)
            manifest_path = copy_dir / "manifest.json"
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            del manifest["consent_eligibility"]["consent_ref_id"]
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            with self.assertRaises(ConsentError):
                read_trip_archive(copy_dir)

    def test_rejects_unsupported_schema_version(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            copy_dir = Path(tmp) / "drive"
            shutil.copytree(FIXTURE_DIR, copy_dir)
            manifest_path = copy_dir / "manifest.json"
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            manifest["schema_version"] = "2.0.0"
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            with self.assertRaises(UnsupportedVersionError):
                read_trip_archive(copy_dir)

    def test_rejects_missing_stream(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            copy_dir = Path(tmp) / "drive"
            shutil.copytree(FIXTURE_DIR, copy_dir)
            (copy_dir / "gyro.jsonl").unlink()
            with self.assertRaises(MissingStreamError):
                read_trip_archive(copy_dir)

    def test_rejects_path_traversal(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            copy_dir = Path(tmp) / "drive"
            shutil.copytree(FIXTURE_DIR, copy_dir)
            manifest_path = copy_dir / "manifest.json"
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            manifest["streams"]["accel"]["filename"] = "../outside.jsonl"
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            with self.assertRaises(PathTraversalError):
                read_trip_archive(copy_dir)


if __name__ == "__main__":
    unittest.main()
