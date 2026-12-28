"""Reopen the simulated installation in a fresh process without DNS or sockets."""

import socket
import sys
from pathlib import Path


def deny_network(event, args):
    if event.startswith("socket."):
        raise PermissionError(event)


sys.addaudithook(deny_network)
# Fail the test if this interpreter cannot enforce the socket prohibition.
try:
    with socket.socket():
        raise RuntimeError("Socket creation was allowed")
except PermissionError:
    pass

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "pack-builder"))
from pack_builder import TestHmacSigner, smoke_test_offline_pack, verify_pack  # noqa: E402

installed = Path(sys.argv[1])
manifest = verify_pack(installed, TestHmacSigner("old", b"fixture-old"))
matches, route = smoke_test_offline_pack(installed, "Pragati", "A", "C")
credits = (installed / "ATTRIBUTION.txt").read_text(encoding="utf-8")
if (
    manifest["release_sequence"] != 1
    or not matches
    or route != ["A", "B", "D", "C"]
    or "ODbL" not in credits
):
    raise RuntimeError("Offline search, route, release or attribution mismatch")
print("Offline reopen: verified release 1, Pragati, A-B-D-C, ODbL")
