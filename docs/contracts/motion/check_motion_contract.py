#!/usr/bin/env python3
"""Verify Issue #5 motion preprocessing, quantization, and rejection contracts."""

from __future__ import annotations

import json
import math
import pathlib
import sys

EXPECTED_CHANNELS = [
    "accel_x_mps2",
    "accel_y_mps2",
    "accel_z_mps2",
    "gyro_x_rads",
    "gyro_y_rads",
    "gyro_z_rads",
]
MAX_RAW_GAP_NS = 25_000_000


def quantize_int8(x: float, scale: float, zero_point: int) -> int:
    q = round(x / scale) + zero_point
    return max(-128, min(127, q))


def dequantize_int8(q: int, scale: float, zero_point: int) -> float:
    return (q - zero_point) * scale


def validate_window(case: dict) -> tuple[bool, str]:
    if case.get("schema_version") != "1.0.0":
        return False, "incompatible schema_version"
    if case.get("preprocessing_version") != "1.0.0":
        return False, "incompatible preprocessing_version"
    if case.get("channels") != EXPECTED_CHANNELS:
        return False, "invalid or reversed channel order"
    if not case.get("yaw_resolved", False):
        return False, "yaw_resolved is false"
    if case.get("max_raw_gap_ns", 0) > MAX_RAW_GAP_NS:
        return False, "missing interval / timestamp gap exceeds 25 ms"
    values = case.get("flat_values", [])
    if len(values) != 200 * 6:
        return False, f"expected 1200 values, got {len(values)}"
    if any(not math.isfinite(v) for v in values):
        return False, "non-finite value in window"
    return True, "ok"


def main() -> int:
    fixtures_path = pathlib.Path(__file__).with_name("golden_vectors.json")
    data = json.loads(fixtures_path.read_text(encoding="utf-8"))

    # 1. Valid golden window check
    valid = data["valid_window"]
    ok, reason = validate_window(valid)
    assert ok, f"Valid window failed: {reason}"
    assert len(valid["flat_values"]) == 1200

    # 2. Float vs INT8 quantization round-trip check
    in_q = data["quantization"]["input"]
    out_q = data["quantization"]["output"]
    for raw_v, expected_q, expected_deq in zip(
        data["golden_io"]["input_sample_float32"],
        data["golden_io"]["input_sample_int8"],
        data["golden_io"]["input_sample_dequant_float32"],
    ):
        q = quantize_int8(raw_v, in_q["scale"], in_q["zero_point"])
        deq = dequantize_int8(q, in_q["scale"], in_q["zero_point"])
        assert q == expected_q, f"Input quant mismatch: {q} != {expected_q}"
        assert abs(deq - expected_deq) <= in_q["tolerance"], f"Input dequant error: {deq}"

    for raw_v, expected_q, expected_deq in zip(
        data["golden_io"]["output_float32"],
        data["golden_io"]["output_int8"],
        data["golden_io"]["output_dequant_float32"],
    ):
        q = quantize_int8(raw_v, out_q["scale"], out_q["zero_point"])
        deq = dequantize_int8(q, out_q["scale"], out_q["zero_point"])
        assert q == expected_q, f"Output quant mismatch: {q} != {expected_q}"
        assert abs(deq - expected_deq) <= out_q["tolerance"], f"Output dequant error: {deq}"

    # 3. Rejection cases
    for bad in data["rejection_cases"]:
        ok, reason = validate_window(bad)
        assert not ok, f"Expected rejection for {bad['case_id']}, but passed!"
        print(f"REJECTED OK [{bad['case_id']}]: {reason}")

    print("Motion contract & golden vectors: ALL CHECKS PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
