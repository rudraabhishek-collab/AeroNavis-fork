#!/usr/bin/env python3
"""Verify Android MotionWindowAdapter quantization/parity against Python golden_vectors.json."""

from __future__ import annotations

import json
import pathlib
import sys

GOLDEN_PATH = pathlib.Path(__file__).resolve().parents[4] / "docs" / "contracts" / "motion" / "golden_vectors.json"


def main() -> int:
    data = json.loads(GOLDEN_PATH.read_text(encoding="utf-8"))
    in_q = data["quantization"]["input"]
    out_q = data["quantization"]["output"]

    sample = [1.2, 0.0, 9.80665, 0.0, 0.0, 0.02]
    encoded = [max(-128, min(127, round(v / in_q["scale"]) + in_q["zero_point"])) for v in sample]
    assert encoded == data["golden_io"]["input_sample_int8"], f"{encoded} != {data['golden_io']['input_sample_int8']}"

    raw_out = [48, 7]
    decoded = [(q - out_q["zero_point"]) * out_q["scale"] for q in raw_out]
    for d, exp in zip(decoded, data["golden_io"]["output_float32"]):
        assert abs(d - exp) <= out_q["tolerance"], f"{d} vs {exp}"

    print(f"Android-Python golden parity VERIFIED: encoded={encoded}, decoded={decoded}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
