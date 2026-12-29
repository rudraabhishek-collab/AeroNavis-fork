"""Run the supplementary 10 Hz IO-VNBD evaluation benchmark outside Git (`AERONAVIS_DATA_ROOT`)."""

from __future__ import annotations

from dataclasses import asdict
import json

from ml.src.data.iovnbd import evaluate_10hz_benchmark


def main() -> None:
    report = evaluate_10hz_benchmark()
    print(json.dumps(asdict(report), indent=2))


if __name__ == "__main__":
    main()
