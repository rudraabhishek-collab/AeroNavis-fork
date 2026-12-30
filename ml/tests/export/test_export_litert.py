"""Unit and contract tests for Issue #40 LiteRT export & compatibility gates."""

from __future__ import annotations

import copy
import hashlib
import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

REPO_ROOT = Path(__file__).resolve().parents[3]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from ml.scripts.export.compatibility import (
    EXPECTED_CHANNELS,
    EXPECTED_OUTPUT_NAMES,
    CompatibilityError,
    bytes_sha256,
    compute_norm_stats,
    decide_promotion,
    dequantize_int8,
    evaluate_numerical_comparison,
    quantize_int8,
    validate_compatibility_manifest,
    validate_model_outputs,
    validate_operators,
)
from ml.scripts.export.export_litert import build_frozen_checkpoint, run_export

EXPORT_CONFIG_PATH = REPO_ROOT / "ml" / "configs" / "export_litert_v1.json"
MODEL_CONFIG_PATH = REPO_ROOT / "ml" / "configs" / "tcn_speed_change_v1.json"
GOLDEN_VECTORS_PATH = REPO_ROOT / "docs" / "contracts" / "motion" / "golden_vectors.json"


def _sample_norm_stats() -> dict:
    train_windows = np.zeros((4, 200, 6), dtype=np.float64)
    train_windows[:, :, 2] = 9.80665
    train_windows[1:, :, 0] = np.linspace(-1.0, 1.0, 3)[:, None]
    return compute_norm_stats(train_windows, ["train"] * 4)


def _sample_valid_int8_manifest(artifact_bytes: bytes) -> dict:
    return {
        "model_id": "tcn_speed_change_v1",
        "model_version": "0.1.0-synthetic",
        "schema_version": "1.0.0",
        "preprocessing_version": "1.0.0",
        "runtime": "litert_cpu_int8",
        "uncertainty_type": "std_mps",
        "channels": list(EXPECTED_CHANNELS),
        "output_names": list(EXPECTED_OUTPUT_NAMES),
        "source_checkpoint_sha256": "18a619f1dd57199898db872a4edc480ecd7381a4ca8be7303f6f6b7a7a19ec0b",
        "norm_stats": _sample_norm_stats(),
        "input_tensor": {
            "name": "imu_window",
            "shape": [1, 200, 6],
            "dtype": "int8",
            "signed": True,
            "quantization": {"scale": 0.1, "zero_point": 0},
        },
        "output_tensor": {
            "name": "output",
            "shape": [1, 2],
            "dtype": "int8",
            "signed": True,
            "quantization": {"scale": 0.05, "zero_point": -10},
        },
        "required_operators": ["CONV_2D", "PAD", "FULLY_CONNECTED", "LOGISTIC", "MAXIMUM"],
        "calibration": {"source_splits": ["train"], "window_count": 64},
        "artifact_size_bytes": len(artifact_bytes),
        "artifact_sha256": bytes_sha256(artifact_bytes),
    }


def _sample_valid_float32_manifest(artifact_bytes: bytes) -> dict:
    manifest = _sample_valid_int8_manifest(artifact_bytes)
    manifest["runtime"] = "litert_cpu_float32"
    manifest.pop("calibration")
    manifest["input_tensor"] = {
        "name": "imu_window",
        "shape": [1, 200, 6],
        "dtype": "float32",
        "signed": True,
    }
    manifest["output_tensor"] = {
        "name": "output",
        "shape": [1, 2],
        "dtype": "float32",
        "signed": True,
    }
    return manifest


class ExportCompatibilityTests(unittest.TestCase):
    def setUp(self) -> None:
        self.export_cfg = json.loads(EXPORT_CONFIG_PATH.read_text(encoding="utf-8"))
        self.allowed_ops = set(self.export_cfg["allowed_builtin_operators"])
        self.fake_bytes = b"TFL3-synthetic-manifest-test-bytes"

    def test_valid_float32_and_int8_manifests_pass(self) -> None:
        f_ok, f_errs = validate_compatibility_manifest(
            _sample_valid_float32_manifest(self.fake_bytes), self.fake_bytes, self.allowed_ops
        )
        self.assertTrue(f_ok, f_errs)

        i_ok, i_errs = validate_compatibility_manifest(
            _sample_valid_int8_manifest(self.fake_bytes), self.fake_bytes, self.allowed_ops
        )
        self.assertTrue(i_ok, i_errs)

    def test_rejects_wrong_channel_order(self) -> None:
        manifest = _sample_valid_int8_manifest(self.fake_bytes)
        manifest["channels"] = list(reversed(EXPECTED_CHANNELS))
        ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("channel order" in e for e in errs), errs)

    def test_rejects_invalid_quantization_scale_and_zero_point(self) -> None:
        for bad_scale in (0.0, -0.05, float("nan"), float("inf")):
            manifest = _sample_valid_int8_manifest(self.fake_bytes)
            manifest["input_tensor"]["quantization"]["scale"] = bad_scale
            ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
            self.assertFalse(ok)
            self.assertTrue(any("scale" in e for e in errs), errs)

        for bad_zp in (-129, 128, 0.5, True):
            manifest = _sample_valid_int8_manifest(self.fake_bytes)
            manifest["output_tensor"]["quantization"]["zero_point"] = bad_zp
            ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
            self.assertFalse(ok)
            self.assertTrue(any("zero_point" in e for e in errs), errs)

        with self.assertRaises(CompatibilityError):
            quantize_int8(1.0, 0.0, 0)
        with self.assertRaises(CompatibilityError):
            dequantize_int8(1, -0.1, 0)

    def test_rejects_unsupported_dtype(self) -> None:
        for bad_dtype in ("uint8", "float16", "int16"):
            manifest = _sample_valid_int8_manifest(self.fake_bytes)
            manifest["input_tensor"]["dtype"] = bad_dtype
            ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
            self.assertFalse(ok)
            self.assertTrue(any("dtype" in e for e in errs), errs)

    def test_rejects_unsupported_flex_and_custom_operators(self) -> None:
        for bad_op in ("FlexConv2D", "SELECT_TF_OPS_MATMUL", "CUSTOM_MY_OP", "UNLISTED_OP"):
            errs = validate_operators(["CONV_2D", bad_op], self.allowed_ops)
            self.assertTrue(len(errs) > 0, f"Expected rejection for {bad_op}")

        manifest = _sample_valid_int8_manifest(self.fake_bytes)
        manifest["required_operators"].append("FlexConv2D")
        ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("FlexConv2D" in e for e in errs), errs)

    def test_rejects_schema_preprocessing_and_uncertainty_mismatch(self) -> None:
        m_schema = _sample_valid_int8_manifest(self.fake_bytes)
        m_schema["schema_version"] = "2.0.0"
        ok, errs = validate_compatibility_manifest(m_schema, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("schema_version" in e for e in errs), errs)

        m_prep = _sample_valid_int8_manifest(self.fake_bytes)
        m_prep["preprocessing_version"] = "0.9.0"
        ok, errs = validate_compatibility_manifest(m_prep, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("preprocessing_version" in e for e in errs), errs)

        m_unc = _sample_valid_int8_manifest(self.fake_bytes)
        m_unc["uncertainty_type"] = "variance_mps2"
        ok, errs = validate_compatibility_manifest(m_unc, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("uncertainty_type" in e for e in errs), errs)

    def test_rejects_artifact_digest_and_size_tampering(self) -> None:
        manifest = _sample_valid_int8_manifest(self.fake_bytes)
        ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes + b"X", self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("artifact_sha256" in e for e in errs), errs)
        self.assertTrue(any("artifact_size_bytes" in e for e in errs), errs)

    def test_rejects_calibration_and_norm_split_leakage(self) -> None:
        windows = np.zeros((2, 200, 6), dtype=np.float64)
        with self.assertRaises(CompatibilityError):
            compute_norm_stats(windows, ["train", "sealed_test"])
        with self.assertRaises(CompatibilityError):
            compute_norm_stats(windows, ["train", "calibration"])

        manifest = _sample_valid_int8_manifest(self.fake_bytes)
        manifest["calibration"]["source_splits"] = ["train", "sealed_test"]
        ok, errs = validate_compatibility_manifest(manifest, self.fake_bytes, self.allowed_ops)
        self.assertFalse(ok)
        self.assertTrue(any("train windows only" in e for e in errs), errs)

    def test_rejects_out_of_range_and_non_finite_outputs(self) -> None:
        self.assertEqual(validate_model_outputs(np.array([[2.5, 0.35], [-10.0, 0.01]])), [])
        self.assertTrue(len(validate_model_outputs(np.array([[31.0, 0.5]]))) > 0)
        self.assertTrue(len(validate_model_outputs(np.array([[1.0, 0.005]]))) > 0)
        self.assertTrue(len(validate_model_outputs(np.array([[float("nan"), 0.5]]))) > 0)

    def test_detects_quantization_regression_saturation_and_blocks_promotion(self) -> None:
        src = np.array([[0.5, 0.70], [1.0, 0.72], [-0.4, 0.68]], dtype=np.float64)
        bad_int8 = src + np.array([[0.6, 0.25], [0.5, 0.22], [-0.5, 0.20]], dtype=np.float64)
        saturated_in = np.full((3, 200, 6), 127, dtype=np.int8)
        saturated_out = np.array([[127, 10], [0, -128], [5, 10]], dtype=np.int8)

        tol = self.export_cfg["predeclared_tolerances"]["int8_vs_source"]
        cmp_res = evaluate_numerical_comparison(
            src,
            bad_int8,
            tol,
            input_quantized_int8=saturated_in,
            output_quantized_int8=saturated_out,
        )
        self.assertFalse(cmp_res["passed"])
        self.assertTrue(any("delta_v max_abs" in f for f in cmp_res["failures"]))
        self.assertTrue(any("sigma max_abs" in f for f in cmp_res["failures"]))
        self.assertTrue(any("input saturation" in f for f in cmp_res["failures"]))
        self.assertTrue(any("output saturation" in f for f in cmp_res["failures"]))
        self.assertTrue(any("trajectory drift" in f for f in cmp_res["failures"]))

        promo = decide_promotion(True, True, True, cmp_res["passed"], "VALIDATED_REAL_DRIVES")
        self.assertEqual(promo["decision"], "REJECT_INT8_HOLD_BASELINE")
        self.assertFalse(promo["promoted_to_default"])

    def test_golden_vector_quantization_matches_issue_5_contract(self) -> None:
        golden = json.loads(GOLDEN_VECTORS_PATH.read_text(encoding="utf-8"))
        in_q = golden["quantization"]["input"]
        out_q = golden["quantization"]["output"]

        q_in = quantize_int8(golden["golden_io"]["input_sample_float32"], in_q["scale"], in_q["zero_point"])
        deq_in = dequantize_int8(q_in, in_q["scale"], in_q["zero_point"])
        self.assertEqual(q_in.tolist(), golden["golden_io"]["input_sample_int8"])
        self.assertTrue(
            np.allclose(deq_in, golden["golden_io"]["input_sample_dequant_float32"], atol=in_q["tolerance"])
        )

        q_out = quantize_int8(golden["golden_io"]["output_float32"], out_q["scale"], out_q["zero_point"])
        deq_out = dequantize_int8(q_out, out_q["scale"], out_q["zero_point"])
        self.assertEqual(q_out.tolist(), golden["golden_io"]["output_int8"])
        self.assertTrue(
            np.allclose(deq_out, golden["golden_io"]["output_dequant_float32"], atol=out_q["tolerance"])
        )

    def test_frozen_checkpoint_matches_issue_39_digest(self) -> None:
        model_cfg = json.loads(MODEL_CONFIG_PATH.read_text(encoding="utf-8"))
        model, digest = build_frozen_checkpoint(
            model_cfg, self.export_cfg["expected_source_checkpoint_sha256_issue_39"]
        )
        self.assertEqual(digest, self.export_cfg["expected_source_checkpoint_sha256_issue_39"])
        payload = model.head_weight.astype("<f8").tobytes() + model.head_bias.astype("<f8").tobytes()
        self.assertEqual(hashlib.sha256(payload).hexdigest(), digest)

    def test_frozen_checkpoint_rejects_wrong_digest_and_training_drift(self) -> None:
        cfg = json.loads(MODEL_CONFIG_PATH.read_text(encoding="utf-8"))
        with self.assertRaisesRegex(RuntimeError, "digest mismatch"):
            build_frozen_checkpoint(cfg, "0" * 64)
        cfg["learning_rate"] *= 2
        with self.assertRaisesRegex(RuntimeError, "training diverged"):
            build_frozen_checkpoint(cfg, self.export_cfg["expected_source_checkpoint_sha256_issue_39"])

    @unittest.skipUnless(
        importlib.util.find_spec("tensorflow") is not None
        and importlib.util.find_spec("ai_edge_litert") is not None,
        "Optional real LiteRT conversion check requires tensorflow and ai-edge-litert",
    )
    def test_end_to_end_real_litert_export_and_gate(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            report = run_export(Path(tmp), EXPORT_CONFIG_PATH)
            self.assertTrue(report["artifacts"]["float32"]["compatibility_ok"])
            self.assertTrue(report["artifacts"]["int8"]["compatibility_ok"])
            self.assertTrue(report["constant_speed_ambiguity"]["source_identical"])
            self.assertTrue(report["constant_speed_ambiguity"]["float32_identical"])
            self.assertTrue(report["constant_speed_ambiguity"]["int8_identical"])
            self.assertFalse(report["promotion"]["promoted_to_default"])

            # Mutating exported manifest channels must still fail
            int8_manifest_path = Path(tmp) / "tcn_speed_change_v1_int8.manifest.json"
            int8_manifest = json.loads(int8_manifest_path.read_text(encoding="utf-8"))
            int8_bytes = (Path(tmp) / "tcn_speed_change_v1_int8.tflite").read_bytes()
            bad = copy.deepcopy(int8_manifest)
            bad["channels"] = list(reversed(EXPECTED_CHANNELS))
            ok, _errs = validate_compatibility_manifest(bad, int8_bytes, self.allowed_ops)
            self.assertFalse(ok)


if __name__ == "__main__":
    unittest.main()
