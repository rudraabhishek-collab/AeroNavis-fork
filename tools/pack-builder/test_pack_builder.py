"""Unit tests for Issue #23 deterministic pack builder and signed manifest verifier."""

from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
from pathlib import Path

import sys
sys.path.insert(0, str(Path(__file__).resolve().parent))
from pack_builder import (  # noqa: E402
    ChecksumMismatchError,
    IncompatiblePackError,
    MissingAssetError,
    REQUIRED_ASSETS,
    SignatureError,
    TestHmacSigner,
    build_deterministic_pack,
    smoke_test_offline_pack,
    verify_pack,
)


def _create_synthetic_inputs(input_dir: Path) -> dict:
    files = {
        "tiles": '{"type":"synthetic-vector-tiles","region":"in-del-pragati-v1"}\n',
        "style": '{"version":8,"name":"AeroNavis Light"}\n',
        "glyphs": "SYNTHETIC_PBF_GLYPH_HEADER\n",
        "sprites": '{"pin":{"width":24,"height":24}}\n',
        "graph": json.dumps(
            {
                "directed_edges": [
                    ["A", "B", 1], ["B", "C", 1], ["C", "B", 1],
                    ["B", "D", 2], ["D", "C", 2], ["C", "A", 2],
                ],
                "forbidden_turns": [["A", "B", "C"]],
            }
        ) + "\n",
        "name_index": json.dumps(
            {"places": [{"name": "Pragati Maidan", "locality": "New Delhi", "node": "A"}]}
        ) + "\n",
        "car_profile": '{"profile":"car","avoid_forbidden_turns":true}\n',
        "maneuver_text": '{"DEPART":"Start driving","ARRIVE":"Arrived"}\n',
        "license_credits": "© OpenStreetMap contributors · ODbL 1.0 | Noto Sans · SIL OFL 1.1\n",
    }
    for key, content in files.items():
        p = input_dir / REQUIRED_ASSETS[key]
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")

    return {
        "region_id": "in-del-pragati-v1",
        "version": "2026.12.24",
        "release_sequence": 1,
        "source_date": "2026-12-24",
        "minimum_app_version": "0.1.0",
        "graph_format": "synthetic-car-graph-v1",
        "component_versions": {"graph_builder": "0.1.0", "style": "1.0.0"},
        "coverage_polygon": [[[77.220, 28.610], [77.270, 28.610], [77.270, 28.635], [77.220, 28.635], [77.220, 28.610]]],
    }


class PackBuilderTests(unittest.TestCase):
    def setUp(self) -> None:
        self.signer = TestHmacSigner(key_id="test-fixture-key-1", _secret=b"test-only-signing-secret")

    def test_deterministic_rebuild_produces_identical_digests(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)

            out1 = build_deterministic_pack(in_dir, tmp_path / "pack1", meta, self.signer)
            out2 = build_deterministic_pack(in_dir, tmp_path / "pack2", meta, self.signer)

            m1 = (out1 / "manifest.json").read_bytes()
            m2 = (out2 / "manifest.json").read_bytes()
            self.assertEqual(hashlib.sha256(m1).hexdigest(), hashlib.sha256(m2).hexdigest())
            self.assertEqual((out1 / "manifest.sig").read_text(), (out2 / "manifest.sig").read_text())

            verified = verify_pack(out1, self.signer)
            self.assertEqual(verified["region_id"], "in-del-pragati-v1")

            matches, path = smoke_test_offline_pack(out1, "Pragati", "A", "C")
            self.assertEqual(len(matches), 1)
            self.assertEqual(path, ["A", "B", "D", "C"])

    def test_changed_graph_fails_checksum(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            graph_path = out / REQUIRED_ASSETS["graph"]
            graph_path.write_text(graph_path.read_text() + " ", encoding="utf-8")
            with self.assertRaises(ChecksumMismatchError):
                verify_pack(out, self.signer)

    def test_missing_font_fails_verification(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            (out / REQUIRED_ASSETS["glyphs"]).unlink()
            with self.assertRaises(MissingAssetError):
                verify_pack(out, self.signer)

    def test_altered_manifest_fails_signature_and_bad_graph_format_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            manifest_path = out / "manifest.json"
            manifest_path.write_text(manifest_path.read_text() + " ", encoding="utf-8")
            with self.assertRaises(SignatureError):
                verify_pack(out, self.signer)

            # Re-sign with incompatible graph_format
            meta["graph_format"] = "unknown-graph-v99"
            out_bad = build_deterministic_pack(in_dir, tmp_path / "pack_bad", meta, self.signer)
            with self.assertRaises(IncompatiblePackError):
                verify_pack(out_bad, self.signer)


if __name__ == "__main__":
    unittest.main()
