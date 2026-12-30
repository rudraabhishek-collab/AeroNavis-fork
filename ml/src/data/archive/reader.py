"""Strict reader for AeroNavis consented trip archives (schema v1.0.0)."""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

SUPPORTED_SCHEMA_VERSION = "1.0.0"
REQUIRED_STREAMS = ("accel", "gyro", "gnss")
ALLOWED_UNITS = {"m/s^2", "rad/s", "deg", "hPa"}


class TripArchiveError(Exception):
    """Base error for trip archive validation failures."""


class UnsupportedVersionError(TripArchiveError):
    """Raised when manifest or stream schema_version is unsupported."""


class ConsentError(TripArchiveError):
    """Raised when consent eligibility metadata is missing or not granted."""


class DuplicateDriveIdError(TripArchiveError):
    """Raised when a drive_id has already been ingested."""


class MissingStreamError(TripArchiveError):
    """Raised when a required stream is missing from manifest or disk."""


class PathTraversalError(TripArchiveError):
    """Raised when a stream filename escapes the archive directory."""


class ChecksumMismatchError(TripArchiveError):
    """Raised when a stream file SHA-256 or record count fails verification."""


class InvalidStreamRecordError(TripArchiveError):
    """Raised when a stream record violates timestamp, unit, or epoch rules."""


@dataclass(frozen=True)
class TripArchive:
    """Validated in-memory representation of a consented trip archive."""

    manifest: dict[str, Any]
    streams: dict[str, list[dict[str, Any]]]

    @property
    def drive_id(self) -> str:
        return str(self.manifest["drive_id"])

    def stream_names(self) -> list[str]:
        return list(self.streams.keys())


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _resolve_safe_stream_path(archive_dir: Path, filename: str) -> Path:
    if not filename or Path(filename).is_absolute():
        raise PathTraversalError("Invalid stream filename (empty or absolute)")
    root = archive_dir.resolve()
    candidate = (root / filename).resolve()
    if root not in candidate.parents:
        raise PathTraversalError("Stream path escapes archive root")
    return candidate


def _validate_consent(manifest: dict[str, Any]) -> None:
    consent = manifest.get("consent_eligibility")
    if not isinstance(consent, dict):
        raise ConsentError("Missing consent_eligibility block")
    if consent.get("consent_granted") is not True:
        raise ConsentError("Archive rejected: consent_granted is not true")
    ref = consent.get("consent_ref_id")
    expiry = consent.get("retention_expiry_utc")
    if not isinstance(ref, str) or not ref.strip() or not isinstance(expiry, str):
        raise ConsentError("Missing consent reference or expiry")
    try:
        until = datetime.fromisoformat(expiry.removesuffix("Z") + "+00:00" if expiry.endswith("Z") else expiry)
    except ValueError:
        raise ConsentError("Invalid consent expiry") from None
    if until.tzinfo is None or until <= datetime.now(timezone.utc):
        raise ConsentError("Expired consent or missing time zone")


def read_trip_archive(
    archive_dir: Path,
    seen_drive_ids: set[str] | None = None,
) -> TripArchive:
    """Read and validate a consented trip archive directory.

    Raises specific TripArchiveError subclasses with redacted diagnostics.
    """
    manifest_path = archive_dir / "manifest.json"
    if not manifest_path.is_file():
        raise MissingStreamError("Missing manifest.json")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("schema_version") != SUPPORTED_SCHEMA_VERSION:
        raise UnsupportedVersionError(
            f"Unsupported schema_version: {manifest.get('schema_version')!r}"
        )

    drive_id = manifest.get("drive_id")
    if not isinstance(drive_id, str) or not drive_id.strip():
        raise InvalidStreamRecordError("Missing or empty drive_id")

    if seen_drive_ids is not None and drive_id in seen_drive_ids:
        raise DuplicateDriveIdError("Duplicate drive_id rejected")

    _validate_consent(manifest)

    boot_epochs = set(manifest.get("boot_epochs") or [])
    if not boot_epochs:
        raise InvalidStreamRecordError("Manifest must declare at least one boot_epoch")

    streams_meta = manifest.get("streams")
    if not isinstance(streams_meta, dict):
        raise MissingStreamError("Missing streams metadata in manifest")

    for required in REQUIRED_STREAMS:
        if required not in streams_meta:
            raise MissingStreamError(f"Required stream missing from manifest: {required}")

    inventory = manifest.get("channel_inventory")
    if not isinstance(inventory, dict):
        raise InvalidStreamRecordError("Missing channel inventory")
    parsed_streams: dict[str, list[dict[str, Any]]] = {}
    for stream_name, meta in streams_meta.items():
        if stream_name in parsed_streams:
            raise InvalidStreamRecordError(f"Duplicate stream entry: {stream_name}")
        stream_path = _resolve_safe_stream_path(archive_dir, str(meta.get("filename", "")))
        if not stream_path.is_file():
            raise MissingStreamError(f"Missing stream file for '{stream_name}'")

        actual_sha = _sha256_file(stream_path)
        if actual_sha != meta.get("sha256"):
            raise ChecksumMismatchError(f"SHA-256 mismatch for stream '{stream_name}'")

        channel = inventory.get(stream_name)
        if stream_name in REQUIRED_STREAMS:
            units = {"accel": "m/s^2", "gyro": "rad/s", "gnss": "deg"}[stream_name]
            frames = ("WGS84",) if stream_name == "gnss" else ("PHONE", "VEHICLE_FLU")
            if not isinstance(channel, dict) or channel.get("units") != units or channel.get("frame") not in frames:
                raise InvalidStreamRecordError("Invalid channel units or reference frame")
        records: list[dict[str, Any]] = []
        visited_epochs: set[str] = set()
        current_epoch = None
        last_ts = -1
        for line in stream_path.read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            rec = json.loads(line)
            if rec.get("schema_version") != SUPPORTED_SCHEMA_VERSION:
                raise UnsupportedVersionError(f"Unsupported record schema_version in '{stream_name}'")
            epoch = rec.get("boot_epoch")
            if not isinstance(epoch, str) or not epoch or epoch not in boot_epochs:
                raise InvalidStreamRecordError(f"Unlisted boot_epoch in '{stream_name}'")
            if epoch != current_epoch:
                if epoch in visited_epochs:
                    raise InvalidStreamRecordError("Interleaved boot epochs")
                visited_epochs.add(epoch)
                current_epoch = epoch
                last_ts = -1
            if stream_name in REQUIRED_STREAMS and (
                rec.get("source") != stream_name.upper()
                or rec.get("units") != channel["units"]
                or rec.get("frame") != channel["frame"]
            ):
                raise InvalidStreamRecordError("Stream does not match its declared channel")
            if rec.get("units") not in ALLOWED_UNITS:
                raise InvalidStreamRecordError(f"Invalid units in '{stream_name}'")
            ts = rec.get("measurement_time_ns")
            if type(ts) is not int or ts < 0 or ts < last_ts:
                raise InvalidStreamRecordError(f"Non-monotonic measurement_time_ns in '{stream_name}'")
            last_ts = ts
            records.append(rec)

        if len(records) != meta.get("record_count"):
            raise ChecksumMismatchError(f"Record count mismatch for stream '{stream_name}'")
        parsed_streams[stream_name] = records

    if seen_drive_ids is not None:
        seen_drive_ids.add(drive_id)

    return TripArchive(manifest=manifest, streams=parsed_streams)
