"""Exercise the on-disk archive gate and the private scoring export."""

import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from ml.src.data.archive.reader import InvalidStreamRecordError, read_trip_archive
from ml.tests.sync.test_alignment import BOOT, fixture

ROOT = Path(__file__).resolve().parents[3]
SECOND = "550e8400-e29b-41d4-a716-446655440001"


class ArchiveSyncTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = Path(temp.name)
        self.archive = self.folder / "archive"
        shutil.copytree(ROOT / "datasets/schemas/archive/fixtures/synthetic_valid", self.archive)

    def rewrite_stream(self, name, stamps):
        manifest_path = self.archive / "manifest.json"
        manifest = json.loads(manifest_path.read_text())
        manifest["boot_epochs"] = [BOOT, SECOND]
        path = self.archive / (name + ".jsonl")
        template = json.loads(path.read_text().splitlines()[0])
        rows = [dict(template, boot_epoch=epoch, sequence=i, measurement_time_ns=t)
                for i, (epoch, t) in enumerate(stamps)]
        path.write_text("".join(json.dumps(row) + "\n" for row in rows))
        manifest["streams"][name].update(
            record_count=len(rows), sha256=hashlib.sha256(path.read_bytes()).hexdigest()
        )
        manifest_path.write_text(json.dumps(manifest))

    def test_reader_rejects_unmarked_resets_and_interleaving(self):
        for stamps in ([(BOOT, 3), (BOOT, 2)], [(BOOT, 1), (SECOND, 2), (BOOT, 3)],
                       [(BOOT, -1)], [(BOOT, True)]):
            with self.subTest(stamps=stamps), self.assertRaises(InvalidStreamRecordError):
                self.rewrite_stream("accel", stamps)
                read_trip_archive(self.archive)

    def test_two_boot_export_preserves_id_and_does_not_overwrite(self):
        for name in ("accel", "gyro"):
            self.rewrite_stream(name, [(BOOT, 1_250_000_000), (BOOT, 1_260_000_000),
                                       (SECOND, 0), (SECOND, 10_000_000)])
        _, ref, _ = fixture()
        ref["drive_id"] = "drive-synthetic-001"
        source = self.folder / "reference.json"
        source.write_text(json.dumps(ref))
        output = self.folder / "private.json"
        command = [sys.executable, "-m", "ml.src.data.sync", self.archive, source, output]
        run = subprocess.run(command, cwd=ROOT, capture_output=True, check=True)
        self.assertEqual(run.stdout, b"")
        report = json.loads(output.read_text())
        self.assertEqual(report["drive_id"], ref["drive_id"])
        self.assertEqual(report["duration_ns"], 20_000_000)
        self.assertEqual(report["unavailable_ns"], 10_000_000)
        self.assertEqual(report["epochs"][BOOT]["truth_valid"]["gyro"], [True, True])
        self.assertEqual(report["epochs"][SECOND]["truth_valid"]["gyro"], [False, False])
        self.assertNotIn("consent", output.read_text())
        if os.name == "posix":
            self.assertEqual(output.stat().st_mode & 0o077, 0)
        rerun = subprocess.run(command, cwd=ROOT, capture_output=True, check=False)
        self.assertNotEqual(rerun.returncode, 0)
        self.assertNotIn(str(self.folder).encode(), rerun.stderr)
