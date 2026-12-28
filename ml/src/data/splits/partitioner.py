"""Deterministic, leakage-free drive partitioning before sequence windowing (Issue #21)."""

from __future__ import annotations

import hashlib
import json
from collections import defaultdict
from typing import Any

SCHEMA_VERSION = "1.0.0"
PROTECTED_KEYS = ("driver_group", "route_group", "device_id", "lineage_id", "content_hash")


class SplitManifestError(ValueError):
    """Base error for drive partitioning failures."""


class InsufficientIndependenceError(SplitManifestError):
    """Raised when independent connected groups are insufficient for 3-way split."""


class _UnionFind:
    def __init__(self, n: int) -> None:
        self.parent = list(range(n))

    def find(self, x: int) -> int:
        while self.parent[x] != x:
            self.parent[x] = self.parent[self.parent[x]]
            x = self.parent[x]
        return x

    def union(self, a: int, b: int) -> None:
        ra, rb = self.find(a), self.find(b)
        if ra != rb:
            self.parent[rb] = ra


def _detect_duplicates(records: list[dict[str, Any]]) -> list[dict[str, Any]]:
    by_hash: dict[str, list[str]] = defaultdict(list)
    for rec in records:
        ch = rec.get("content_hash")
        if ch:
            by_hash[str(ch)].append(str(rec["drive_id"]))
    duplicates = []
    for ch, drive_ids in sorted(by_hash.items()):
        if len(drive_ids) > 1:
            duplicates.append({"content_hash": ch, "drive_ids": sorted(drive_ids)})
    return duplicates


def partition_drives(
    records: list[dict[str, Any]],
    seed: int,
    source_inventory_version: str,
    ratios: tuple[float, float, float] = (0.6, 0.2, 0.2),
) -> dict[str, Any]:
    """Partition drive inventory into train, calibration, and sealed_test with zero leakage."""
    if not records:
        raise InsufficientIndependenceError("Cannot partition an empty drive inventory")
    if abs(sum(ratios) - 1.0) > 1e-6 or any(r <= 0.0 for r in ratios):
        raise SplitManifestError("Split ratios must be positive and sum to 1.0")

    # Sort deterministically by drive_id so input order does not affect manifest
    ordered = sorted(records, key=lambda r: str(r["drive_id"]))
    n = len(ordered)
    uf = _UnionFind(n)

    # Link any records sharing any protected key (driver, route, device, lineage, content_hash)
    key_index: dict[tuple[str, str], int] = {}
    for idx, rec in enumerate(ordered):
        for key in PROTECTED_KEYS:
            val = rec.get(key)
            if val is None or str(val) == "":
                continue
            token = (key, str(val))
            if token in key_index:
                uf.union(idx, key_index[token])
            else:
                key_index[token] = idx

    components_map: dict[int, list[dict[str, Any]]] = defaultdict(list)
    for idx, rec in enumerate(ordered):
        components_map[uf.find(idx)].append(rec)

    components = list(components_map.values())
    if len(components) < 3:
        raise InsufficientIndependenceError(
            f"Only {len(components)} independent connected component(s); need >= 3 for train/calibration/sealed_test"
        )

    # Deterministic seeded ordering of connected components
    def comp_sort_key(comp: list[dict[str, Any]]) -> tuple[str, str]:
        lead_id = str(comp[0]["drive_id"])
        digest = hashlib.sha256(f"{seed}:{lead_id}".encode("utf-8")).hexdigest()
        return digest, lead_id

    components.sort(key=comp_sort_key)

    # Assign 1 component to each split first to guarantee non-empty independent coverage,
    # then assign remaining components proportionally.
    split_names = ("train", "calibration", "sealed_test")
    assigned: dict[str, list[dict[str, Any]]] = {name: [] for name in split_names}
    assigned["train"].extend(components[0])
    assigned["calibration"].extend(components[1])
    assigned["sealed_test"].extend(components[2])

    remaining = components[3:]
    n_rem = len(remaining)
    n_train_extra = round(n_rem * ratios[0])
    n_cal_extra = round(n_rem * ratios[1])
    for i, comp in enumerate(remaining):
        if i < n_train_extra:
            assigned["train"].extend(comp)
        elif i < n_train_extra + n_cal_extra:
            assigned["calibration"].extend(comp)
        else:
            assigned["sealed_test"].extend(comp)

    # Verify zero intersection on every protected key across all split pairs
    intersections: dict[str, list[str]] = {}
    for key in PROTECTED_KEYS:
        split_sets = {
            name: {str(r[key]) for r in assigned[name] if r.get(key)}
            for name in split_names
        }
        overlap = (
            (split_sets["train"] & split_sets["calibration"])
            | (split_sets["train"] & split_sets["sealed_test"])
            | (split_sets["calibration"] & split_sets["sealed_test"])
        )
        if overlap:
            raise SplitManifestError(f"Protected key leakage detected on '{key}': {sorted(overlap)}")
        intersections[key] = []

    duplicate_clips = _detect_duplicates(ordered)

    condition_coverage: dict[str, dict[str, int]] = {}
    splits_out: dict[str, list[str]] = {}
    counts: dict[str, int] = {}
    for name in split_names:
        splits_out[name] = [str(r["drive_id"]) for r in assigned[name]]
        counts[name] = len(assigned[name])
        conds: dict[str, int] = defaultdict(int)
        for r in assigned[name]:
            for c in r.get("conditions", []):
                conds[str(c)] += 1
        condition_coverage[name] = dict(sorted(conds.items()))

    payload = {
        "schema_version": SCHEMA_VERSION,
        "seed": seed,
        "source_inventory_version": source_inventory_version,
        "independent_component_count": len(components),
        "counts": counts,
        "condition_coverage": condition_coverage,
        "duplicate_clips": duplicate_clips,
        "protected_key_intersections": intersections,
        "splits": splits_out,
    }
    canonical = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode("utf-8")
    payload["manifest_sha256"] = hashlib.sha256(canonical).hexdigest()
    return payload
