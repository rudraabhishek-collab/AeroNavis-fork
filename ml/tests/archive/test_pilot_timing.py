"""Exercise the private-archive command on controlled timing fixtures only."""

import hashlib
import json
import shutil
import sys

import pytest

from ml.src.data.aeronavis_pilots.__main__ import main
from ml.tests.archive.test_archive_reader import FIXTURE_DIR


@pytest.mark.parametrize("gap", [None, "accel", "gyro"])
def test_both_streams_must_pass_independently(tmp_path, monkeypatch, capsys, gap):
    folder = shutil.copytree(FIXTURE_DIR, tmp_path / "private")
    manifest_path = folder / "manifest.json"
    manifest = json.loads(manifest_path.read_text())
    for name in ("accel", "gyro"):
        path = folder / f"{name}.jsonl"
        sample = json.loads(path.read_text().splitlines()[0])
        with path.open("w") as stream:
            for i in range(201):
                t = 1_000_000_000 + (i + int(name == gap and i >= 100)) * 10_000_000
                stream.write(json.dumps(dict(sample, sequence=i, measurement_time_ns=t,
                                             arrival_time_ns=t + 1_000_000)) + "\n")
        manifest["streams"][name].update(record_count=201, sha256=hashlib.sha256(path.read_bytes()).hexdigest())
    manifest_path.write_text(json.dumps(manifest))
    monkeypatch.setattr(sys, "argv", ["check", "--license-reference", "fixture-only", str(folder)])
    assert main() == int(gap is not None)
    out = capsys.readouterr().out
    assert manifest["drive_id"] not in out and str(folder) not in out
    for rate in json.loads(out)["streams"]:
        assert rate["cadence_ok"] == (rate["stream"] != gap)
        if rate["cadence_ok"]:
            assert rate["mean_hz"] == 100.0


def test_duplicate_archive_holds_without_echoing_identifier(monkeypatch, capsys):
    monkeypatch.setattr(sys, "argv", ["check", "--license-reference", "fixture-only",
                                      str(FIXTURE_DIR), str(FIXTURE_DIR)])
    assert main() == 1
    assert capsys.readouterr().out.startswith("HOLD: DuplicateDriveIdError.")
