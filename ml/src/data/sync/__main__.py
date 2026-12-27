"""Write a private alignment record for one approved local archive."""

import argparse
import json
import os
from pathlib import Path

from ..archive.reader import TripArchiveError, read_trip_archive
from . import align_drive


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("reference", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        archive = read_trip_archive(args.archive)
        reference = json.loads(args.reference.read_text(encoding="utf-8"))
        report = align_drive(archive, reference)
        # No overwrite, and no group/world access on POSIX systems.
        fd = os.open(args.output, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as output:
            json.dump(report, output, allow_nan=False, separators=(",", ":"))
            output.write("\n")
    except FileExistsError:
        parser.error("Output already exists")
    except (TripArchiveError, KeyError, TypeError, ValueError, AttributeError, OverflowError):
        parser.error("Invalid archive or reference input. Check consent, schema, epochs and units.")
    except OSError:
        parser.error("Cannot read input or write the private record")


if __name__ == "__main__":
    main()
