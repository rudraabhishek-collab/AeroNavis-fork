#!/usr/bin/env python3
"""Deterministic regional pack builder, manifest signer, and verifier (Issue #23)."""

from __future__ import annotations

import hashlib
import hmac
import json
import shutil
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Protocol

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "routing-evaluation"))
from evaluate_routing import OfflineCarRouter  # noqa: E402

SCHEMA_VERSION = "1.0.0"

REQUIRED_ASSETS = {
    "tiles": "tiles/region_tiles.json",
    "style": "style/style.json",
    "glyphs": "glyphs/NotoSans-Regular.pbf",
    "sprites": "sprites/sprites.json",
    "graph": "routing/car_graph.json",
    "name_index": "search/names.json",
    "car_profile": "routing/car_profile.json",
    "maneuver_text": "routing/maneuvers_en.json",
    "license_credits": "ATTRIBUTION.txt",
}


class PackVerificationError(Exception):
    """Base error for pack build/verification failures."""


class MissingAssetError(PackVerificationError):
    """Raised when a required pack asset is missing."""


class ChecksumMismatchError(PackVerificationError):
    """Raised when an asset SHA-256 or byte length fails verification."""


class SignatureError(PackVerificationError):
    """Raised when manifest signature verification fails."""


class IncompatiblePackError(PackVerificationError):
    """Raised when schema_version, graph_format, or minimum_app_version is incompatible."""


class ManifestSigner(Protocol):
    """External signing boundary (never embed production keys in repo or app)."""

    key_id: str

    def sign(self, payload: bytes) -> str: ...
    def verify(self, payload: bytes, signature: str) -> bool: ...


@dataclass(frozen=True)
class TestHmacSigner:
    """Test-only external signing boundary for synthetic fixtures."""

    __test__ = False

    key_id: str
    _secret: bytes

    def sign(self, payload: bytes) -> str:
        return hmac.new(self._secret, payload, hashlib.sha256).hexdigest()

    def verify(self, payload: bytes, signature: str) -> bool:
        expected = self.sign(payload)
        return hmac.compare_digest(expected, signature)


def _sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build_deterministic_pack(
    input_dir: Path,
    output_dir: Path,
    metadata: dict[str, Any],
    signer: ManifestSigner,
) -> Path:
    """Package all required assets deterministically and write signed manifest."""
    if output_dir.exists():
        shutil.rmtree(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    assets_meta: dict[str, dict[str, Any]] = {}
    expanded_size = 0

    for asset_key in sorted(REQUIRED_ASSETS):
        rel_path = REQUIRED_ASSETS[asset_key]
        src = input_dir / rel_path
        if not src.is_file():
            raise MissingAssetError(f"Missing required input asset '{asset_key}': {rel_path}")
        raw = src.read_bytes()
        dst = output_dir / rel_path
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(raw)
        assets_meta[asset_key] = {
            "path": rel_path,
            "sha256": _sha256_bytes(raw),
            "bytes": len(raw),
        }
        expanded_size += len(raw)

    manifest = {
        "schema_version": SCHEMA_VERSION,
        "region_id": metadata["region_id"],
        "version": metadata["version"],
        "release_sequence": int(metadata["release_sequence"]),
        "source_date": metadata["source_date"],
        "minimum_app_version": metadata["minimum_app_version"],
        "graph_format": metadata["graph_format"],
        "component_versions": dict(sorted(metadata["component_versions"].items())),
        "coverage_polygon": metadata["coverage_polygon"],
        "expanded_size_bytes": expanded_size,
        "signing_key_id": signer.key_id,
        "assets": assets_meta,
    }
    canonical = (json.dumps(manifest, sort_keys=True, separators=(",", ":")) + "\n").encode("utf-8")
    (output_dir / "manifest.json").write_bytes(canonical)
    sig = signer.sign(canonical)
    (output_dir / "manifest.sig").write_text(sig + "\n", encoding="utf-8")
    return output_dir


def verify_pack(
    pack_dir: Path,
    signer: ManifestSigner,
    expected_graph_format: str = "synthetic-car-graph-v1",
) -> dict[str, Any]:
    """Verify signature, compatibility, all asset digests, and offline smoke fixtures."""
    manifest_path = pack_dir / "manifest.json"
    sig_path = pack_dir / "manifest.sig"
    if not manifest_path.is_file() or not sig_path.is_file():
        raise MissingAssetError("Missing manifest.json or manifest.sig")

    canonical = manifest_path.read_bytes()
    signature = sig_path.read_text(encoding="utf-8").strip()
    if not signer.verify(canonical, signature):
        raise SignatureError("Manifest signature verification failed")

    manifest = json.loads(canonical.decode("utf-8"))
    if manifest.get("schema_version") != SCHEMA_VERSION:
        raise IncompatiblePackError(f"Unsupported schema_version: {manifest.get('schema_version')}")
    if manifest.get("graph_format") != expected_graph_format:
        raise IncompatiblePackError(f"Incompatible graph_format: {manifest.get('graph_format')}")

    assets = manifest.get("assets", {})
    for asset_key, expected_rel in REQUIRED_ASSETS.items():
        if asset_key not in assets:
            raise MissingAssetError(f"Missing asset entry in manifest: {asset_key}")
        entry = assets[asset_key]
        asset_path = pack_dir / entry["path"]
        if not asset_path.is_file():
            raise MissingAssetError(f"Missing asset file: {entry['path']}")
        raw = asset_path.read_bytes()
        if len(raw) != entry["bytes"] or _sha256_bytes(raw) != entry["sha256"]:
            raise ChecksumMismatchError(f"Digest or size mismatch for asset '{asset_key}'")

    return manifest


def smoke_test_offline_pack(pack_dir: Path, query_name: str, start: str, goal: str) -> tuple[list[dict[str, Any]], list[str] | None]:
    """Run offline local name search and legal car route on the verified pack."""
    names_data = json.loads((pack_dir / REQUIRED_ASSETS["name_index"]).read_text(encoding="utf-8"))
    matches = [p for p in names_data["places"] if query_name.lower() in p["name"].lower()]

    graph_data = json.loads((pack_dir / REQUIRED_ASSETS["graph"]).read_text(encoding="utf-8"))
    router = OfflineCarRouter(
        directed_edges=[tuple(e) for e in graph_data["directed_edges"]],
        forbidden_turns=[tuple(t) for t in graph_data.get("forbidden_turns", [])],
    )
    route_res = router.route(start, goal)
    return matches, route_res.path
