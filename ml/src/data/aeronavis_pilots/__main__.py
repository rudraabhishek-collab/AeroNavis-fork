"""Local timing check only. Never print private identifiers or stream data."""

import argparse
import json
from pathlib import Path

from ml.src.data.archive import TripArchiveError
from ml.src.data.archive.intake import screen


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--license-reference", required=True, help="Opaque local approval reference")
    parser.add_argument("archives", type=Path, nargs="+", help="Private schema v1 archive directories")
    args = parser.parse_args()
    try:
        report = screen(args.archives, source="Android pilot", version="1.0.0",
                        license_reference=args.license_reference, pilot_100hz=True)
    except (TripArchiveError, OSError, ValueError, TypeError, KeyError, AttributeError) as exc:
        print(f"HOLD: {type(exc).__name__}. Check archive and approval records locally.")
        return 1

    failed = False
    for index, drive in enumerate(report["drives"], 1):
        print(json.dumps({"archive": index, "status": drive["status"], "streams": drive["streams"]}))
        failed |= drive["status"] != "CHECK_REFERENCE_AND_MOUNT"
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
