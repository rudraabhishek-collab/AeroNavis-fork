"""Tests for Issue #21 leakage-free drive partitioning."""

from __future__ import annotations

import unittest

from ml.src.data.splits.partitioner import (
    InsufficientIndependenceError,
    partition_drives,
)


def _sample_inventory() -> list[dict]:
    return [
        {
            "drive_id": "drv-001",
            "filename": "clip_a.jsonl",
            "driver_group": "driver-A",
            "route_group": "route-1",
            "device_id": "dev-1",
            "lineage_id": "lin-1",
            "content_hash": "hash-1",
            "conditions": ["urban", "tunnel"],
        },
        {
            # Duplicate clip with different filename & drive_id but identical content_hash
            "drive_id": "drv-001-dup",
            "filename": "clip_a_renamed.jsonl",
            "driver_group": "driver-A",
            "route_group": "route-1",
            "device_id": "dev-1",
            "lineage_id": "lin-1",
            "content_hash": "hash-1",
            "conditions": ["urban", "tunnel"],
        },
        {
            "drive_id": "drv-002",
            "filename": "clip_b.jsonl",
            "driver_group": "driver-B",
            "route_group": "route-2",
            "device_id": "dev-2",
            "lineage_id": "lin-2",
            "content_hash": "hash-2",
            "conditions": ["highway"],
        },
        {
            "drive_id": "drv-003",
            "filename": "clip_c.jsonl",
            "driver_group": "driver-C",
            "route_group": "route-3",
            "device_id": "dev-3",
            "lineage_id": "lin-3",
            "content_hash": "hash-3",
            "conditions": ["arterial", "flyover"],
        },
        {
            "drive_id": "drv-004",
            "filename": "clip_d.jsonl",
            "driver_group": "driver-D",
            "route_group": "route-4",
            "device_id": "dev-4",
            "lineage_id": "lin-4",
            "content_hash": "hash-4",
            "conditions": ["urban"],
        },
    ]


class PartitionerTests(unittest.TestCase):
    def test_deterministic_manifest_hash_and_zero_overlap(self) -> None:
        inv = _sample_inventory()
        m1 = partition_drives(inv, seed=42, source_inventory_version="pilot-v1")
        m2 = partition_drives(list(reversed(inv)), seed=42, source_inventory_version="pilot-v1")

        self.assertEqual(m1["manifest_sha256"], m2["manifest_sha256"])
        self.assertEqual(m1["splits"], m2["splits"])
        for key, overlap in m1["protected_key_intersections"].items():
            self.assertEqual(overlap, [], msg=f"Unexpected overlap on {key}")

    def test_duplicate_clip_different_filename_detected_and_kept_together(self) -> None:
        m = partition_drives(_sample_inventory(), seed=42, source_inventory_version="pilot-v1")
        self.assertEqual(len(m["duplicate_clips"]), 1)
        self.assertEqual(m["duplicate_clips"][0]["drive_ids"], ["drv-001", "drv-001-dup"])

        # Both duplicate IDs must land in the exact same split
        containing = [
            name for name, ids in m["splits"].items()
            if "drv-001" in ids or "drv-001-dup" in ids
        ]
        self.assertEqual(len(containing), 1)

    def test_flags_insufficient_independent_groups(self) -> None:
        # Two drives sharing the same device_id collapse into 1 component (< 3 required)
        coupled = [
            {
                "drive_id": "drv-x1",
                "driver_group": "d1",
                "route_group": "r1",
                "device_id": "shared-dev",
                "content_hash": "h1",
            },
            {
                "drive_id": "drv-x2",
                "driver_group": "d2",
                "route_group": "r2",
                "device_id": "shared-dev",
                "content_hash": "h2",
            },
        ]
        with self.assertRaises(InsufficientIndependenceError):
            partition_drives(coupled, seed=42, source_inventory_version="pilot-v1")


if __name__ == "__main__":
    unittest.main()
