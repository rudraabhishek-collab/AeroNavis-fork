#!/usr/bin/env python3
"""Seal independent evaluation cohorts and audit reference quality (Issue #36)."""

from __future__ import annotations

import hashlib
import json
from collections import defaultdict
from typing import Any

SCHEMA_VERSION = "1.0.0"
PROTECTED_KEYS = ("driver_group", "route_group", "device_id", "content_hash")


class HoldoutAuditError(ValueError):
    """Base error for holdout sealing and audit failures."""


class LeakageError(HoldoutAuditError):
    """Raised when a training or calibration segment leaks into sealed_test."""


class ManifestIntegrityError(HoldoutAuditError):
    """Raised when a sealed holdout manifest fails SHA-256 verification."""


def _compute_manifest_sha256(manifest: dict[str, Any]) -> str:
    body = {k: v for k, v in manifest.items() if k != "manifest_sha256"}
    canonical = json.dumps(body, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(canonical).hexdigest()


def seal_holdout_inventory(
    split_manifest: dict[str, Any],
    drive_records: list[dict[str, Any]],
    min_trips_per_condition: int = 5,
    max_clock_residual_ms: float = 5.0,
) -> dict[str, Any]:
    """Audit reference quality, reject leaked segments, and seal the holdout manifest."""
    by_id = {str(r["drive_id"]): r for r in drive_records}
    train_ids = set(split_manifest["splits"]["train"])
    cal_ids = set(split_manifest["splits"]["calibration"])
    test_ids = list(split_manifest["splits"]["sealed_test"])

    non_holdout_ids = train_ids | cal_ids
    non_holdout_keys: dict[str, set[str]] = {k: set() for k in PROTECTED_KEYS}
    for did in non_holdout_ids:
        rec = by_id.get(did)
        if not rec:
            continue
        for key in PROTECTED_KEYS:
            val = rec.get(key)
            if val:
                non_holdout_keys[key].add(str(val))

    eligible_drives: list[str] = []
    exclusion_ledger: list[dict[str, Any]] = []
    eligible_by_condition: dict[str, int] = defaultdict(int)

    for did in sorted(test_ids):
        if did in non_holdout_ids:
            raise LeakageError(f"Holdout drive '{did}' also appears in train/calibration")
        rec = by_id.get(did)
        if rec is None:
            exclusion_ledger.append({"drive_id": did, "reason": "MISSING_RECORD"})
            continue

        for key in PROTECTED_KEYS:
            val = rec.get(key)
            if val and str(val) in non_holdout_keys[key]:
                raise LeakageError(f"Protected key '{key}' ({val}) leaked from train/calibration into '{did}'")

        conditions = [str(c) for c in rec.get("conditions", [])]
        has_ref = bool(rec.get("has_verified_reference", False))
        tunnel_ok = True if "tunnel" not in conditions else bool(rec.get("tunnel_control_verified", False))
        if not has_ref or not tunnel_ok:
            exclusion_ledger.append(
                {
                    "drive_id": did,
                    "conditions": conditions,
                    "reason": "UNSCORED_NO_VERIFIED_REFERENCE",
                }
            )
            continue

        residual = float(rec.get("clock_residual_ms", float("inf")))
        if abs(residual) > max_clock_residual_ms:
            exclusion_ledger.append(
                {
                    "drive_id": did,
                    "reason": f"CLOCK_RESIDUAL_EXCEEDED ({residual} ms)",
                }
            )
            continue

        eligible_drives.append(did)
        for cond in conditions:
            eligible_by_condition[cond] += 1

    all_conditions = sorted(
        {str(c) for did in test_ids if did in by_id for c in by_id[did].get("conditions", [])}
    )
    cohort_status: dict[str, dict[str, Any]] = {}
    for cond in all_conditions:
        count = eligible_by_condition.get(cond, 0)
        cohort_status[cond] = {
            "eligible_count": count,
            "required_min": min_trips_per_condition,
            "underpowered": count < min_trips_per_condition,
            "certifiable": count >= min_trips_per_condition,
        }

    manifest: dict[str, Any] = {
        "schema_version": SCHEMA_VERSION,
        "source_split_sha256": split_manifest.get("manifest_sha256", ""),
        "eligible_drives": eligible_drives,
        "exclusion_ledger": exclusion_ledger,
        "cohort_status": cohort_status,
        "tuning_prohibited": True,
    }
    manifest["manifest_sha256"] = _compute_manifest_sha256(manifest)
    return manifest


def verify_sealed_holdout(manifest: dict[str, Any]) -> bool:
    """Verify the sealed holdout manifest SHA-256 digest."""
    expected = _compute_manifest_sha256(manifest)
    if manifest.get("manifest_sha256") != expected:
        raise ManifestIntegrityError("Sealed holdout manifest digest mismatch")
    return True
