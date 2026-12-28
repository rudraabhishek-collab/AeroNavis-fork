"""Tests for Issue #39 bounded car-model experiment runner and leakage guard."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts" / "car-experiments"))
from run_ledger import (  # noqa: E402
    ExperimentLeakageError,
    run_synthetic_experiment_ledger,
    select_best_candidate,
    verify_no_holdout_leakage,
)


class CarExperimentLedgerTests(unittest.TestCase):
    def test_repeat_with_same_seed_reproduces_scores_and_digest(self) -> None:
        r1 = run_synthetic_experiment_ledger(seed=42, max_trials=4)
        r2 = run_synthetic_experiment_ledger(seed=42, max_trials=4)
        self.assertEqual(r1["checkpoint_sha256"], r2["checkpoint_sha256"])
        self.assertEqual(r1["synthetic_val_loss"], r2["synthetic_val_loss"])

    def test_rejects_sealed_test_leakage(self) -> None:
        split_manifest = {
            "splits": {
                "train": ["drv-1"],
                "calibration": ["drv-2"],
                "sealed_test": ["drv-sealed-9"],
            }
        }
        with self.assertRaises(ExperimentLeakageError):
            verify_no_holdout_leakage(split_manifest, {"drv-1", "drv-sealed-9"})

    def test_preserves_baseline_when_candidates_regress(self) -> None:
        baseline = {"mid/urban": 4.2, "entry/tunnel": 8.5}
        candidates = {
            "tcn_speed_change_v1": {"mid/urban": 3.9, "entry/tunnel": 9.1},  # regressed on entry/tunnel
            "learned_nhc_weighting_v1": {"mid/urban": 4.5, "entry/tunnel": 8.4},  # regressed on mid/urban
        }
        decision = select_best_candidate(baseline, candidates)
        self.assertEqual(decision["selected"], "baseline_esekf_only")
        self.assertIn("entry/tunnel", decision["regressions"]["tcn_speed_change_v1"])
        self.assertIn("mid/urban", decision["regressions"]["learned_nhc_weighting_v1"])


if __name__ == "__main__":
    unittest.main()
