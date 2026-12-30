from dataclasses import replace
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase

import numpy as np

from ml.src.data.splits import partition_drives
from ml.src.data.windows.sequences import Window
from ml.src.models.tcn.training import fit_head


class FitTests(TestCase):
    def test_fit_repeatability_and_sealed_boundary(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        tmp_path = Path(directory.name)
        manifest = partition_drives([{"drive_id": str(i)} for i in range(6)], 12, "v1")
        rng = np.random.default_rng(22)
        rows = [Window(d, d, split, manifest["manifest_sha256"], "boot", 2_000_000_000,
                       (True,)*200, tuple(map(tuple, rng.normal(size=(200,6)).tolist())), 1.0)
                for split in ("train","calibration") for d in manifest["splits"][split]]
        first = fit_head(rows, manifest, tmp_path/"first", epochs=2)
        assert first == fit_head(rows[::-1], manifest, tmp_path/"next", epochs=2)
        with np.load(tmp_path/"first", allow_pickle=False) as checkpoint:
            assert checkpoint["head_weight"].shape == (16,2)
        for invalid in (rows[:-1], rows+[rows[0]], [replace(rows[0],split="sealed_test")]+rows[1:],
                        rows[:-1]+[replace(rows[-1],drive_group=rows[0].drive_group)]):
            with self.assertRaises(ValueError):
                fit_head(invalid,manifest,tmp_path/"bad")
