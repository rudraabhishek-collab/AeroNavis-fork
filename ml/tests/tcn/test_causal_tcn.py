"""Tests for Issue #38 causal speed-change TCN model."""

from __future__ import annotations

import json
import unittest
from pathlib import Path

import numpy as np

from ml.src.models.tcn.causal_tcn import CausalSpeedChangeTCN

CONFIG_PATH = Path(__file__).resolve().parents[2] / "configs" / "tcn_speed_change_v1.json"


class CausalTcnTests(unittest.TestCase):
    def setUp(self) -> None:
        cfg = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        self.model = CausalSpeedChangeTCN(
            in_channels=6,
            channels=cfg["channels"],
            kernel_size=cfg["kernel_size"],
            dilations=cfg["dilations"],
            sigma_floor_mps=cfg["sigma_floor_mps"],
            seed=cfg["seed"],
        )

    def test_shape_and_invalid_shape_rejection(self) -> None:
        x = np.zeros((2, 200, 6), dtype=np.float64)
        dv, sig = self.model.forward(x)
        self.assertEqual(dv.shape, (2,))
        self.assertEqual(sig.shape, (2,))
        self.assertTrue(np.all(sig >= 0.01))

        with self.assertRaises(ValueError):
            self.model.forward(np.zeros((2, 199, 6), dtype=np.float64))

    def test_strict_causality_future_perturbation_cannot_affect_earlier_output(self) -> None:
        rng = np.random.default_rng(7)
        x1 = rng.normal(0.0, 1.0, size=(1, 200, 6))
        x2 = x1.copy()
        x2[:, 100:, :] += 50.0  # Massive future perturbation at t >= 100

        dv1, sig1, _ = self.model.forward_sequence(x1)
        dv2, sig2, _ = self.model.forward_sequence(x2)

        self.assertTrue(np.allclose(dv1[:, :100], dv2[:, :100], atol=0.0))
        self.assertTrue(np.allclose(sig1[:, :100], sig2[:, :100], atol=0.0))

    def test_constant_speed_ambiguity_preserved(self) -> None:
        # Stationary car and constant-velocity car have identical IMU readings
        stationary_imu = np.tile(np.array([0.0, 0.0, 9.80665, 0.0, 0.0, 0.0]), (1, 200, 1))
        const_vel_imu = np.tile(np.array([0.0, 0.0, 9.80665, 0.0, 0.0, 0.0]), (1, 200, 1))

        dv0, sig0 = self.model.forward(stationary_imu)
        dv20, sig20 = self.model.forward(const_vel_imu)
        self.assertEqual(float(dv0[0]), float(dv20[0]))
        self.assertEqual(float(sig0[0]), float(sig20[0]))

    def test_synthetic_forward_and_backward_pass_stays_finite(self) -> None:
        rng = np.random.default_rng(123)
        x = rng.normal(0.0, 0.5, size=(4, 200, 6))
        target = np.array([1.2, -0.4, 0.0, 2.1], dtype=np.float64)

        stats = self.model.train_step_head(x, target, lr=0.001)
        self.assertTrue(np.isfinite(stats["loss"]))
        self.assertTrue(np.isfinite(stats["grad_norm"]))
        self.assertGreaterEqual(stats["sigma_min"], 0.01)


if __name__ == "__main__":
    unittest.main()
