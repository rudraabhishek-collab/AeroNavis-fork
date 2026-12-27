# Consented Trip Archive Schema

**Schema Version:** `1.0.0`  
**Issue:** `#10` (`[08/70 P1] Define a consented trip archive and reader`)  
**Requirements:** `FR-008`, `NFR-005`, `AN-010`, `M1`  
**Related:** [DATA_SOURCE_DECISION_MATRIX.md](../consent/DATA_SOURCE_DECISION_MATRIX.md) · [PILOT_CONSENT_CHECKLIST.md](../consent/PILOT_CONSENT_CHECKLIST.md) · [SENSOR_TIMESTAMPS_AND_COORDINATES.md](../../../docs/contracts/sensors/SENSOR_TIMESTAMPS_AND_COORDINATES.md)

---

## 1. Archive Directory Layout

Each consented trip archive is stored in an isolated directory (encrypted at rest on device and in private analyst custody; **never** committed to Git):

```text
<drive_id>/
├── manifest.json     # Versioned metadata, consent eligibility, channel inventory & SHA-256 checksums
├── accel.jsonl       # Raw accelerometer stream (VEHICLE_FLU or PHONE per channel_inventory)
├── gyro.jsonl        # Raw gyroscope stream
└── gnss.jsonl        # GNSS fix & quality stream
```

> **Privacy Rule:** Signed consent forms and participant identity mappings stay **outside** the archive in private custody ([PILOT_CONSENT_CHECKLIST.md](../consent/PILOT_CONSENT_CHECKLIST.md)). The archive stores only opaque `drive_id`, `grouping_id`, and `consent_ref_id`.

---

## 2. Manifest Specification (`manifest.json`)

| Field | Type | Required | Description |
|---|---|---|---|
| `schema_version` | `string` | Yes | SemVer (`"1.0.0"`). Unsupported versions are rejected. |
| `drive_id` | `string` | Yes | Opaque, stable drive identifier (no PII). |
| `grouping_id` | `object` | Yes | `{ "driver_group": string, "route_group": string, "device_tier": string }` for leakage-free splitting. |
| `boot_epochs` | `string[]` | Yes | Non-empty list of UUIDv4 `boot_epoch` values allowed in streams. |
| `calibration_ref` | `object` | Yes | `{ "mount_id": string, "yaw_resolved": bool, "stationary_bias_id": string }` |
| `consent_eligibility` | `object` | Yes | `{ "consent_granted": true, "consent_ref_id": string, "consent_generation": int, "retention_expiry_utc": string }` |
| `channel_inventory` | `object` | Yes | Map of stream name (`accel`, `gyro`, `gnss`) → `{ "units": string, "frame": string, "nominal_hz": number }` |
| `streams` | `object` | Yes | Map of stream name → `{ "filename": string, "sha256": string, "record_count": int }` |

---

## 3. Opening an Approved Local Copy (Analyst Workflow)

1. Verify `consent_ref_id` is active and not withdrawn or expired in the private custody register.
2. Point the reader (`ml/src/data/archive/reader.py`) at the local decrypted archive directory:
   ```python
   from pathlib import Path
   from ml.src.data.archive.reader import read_trip_archive

   archive = read_trip_archive(Path("/path/to/local/approved/drive"), seen_drive_ids=seen_ids)
   ```
3. Never hardcode local filesystem paths, participant names, or raw drives in repository code or Git commits.

---

## 4. Synthetic Fixture & Verification

A tiny synthetic drive fixture is provided at `datasets/schemas/archive/fixtures/synthetic_valid/` and verified by `ml/tests/archive/test_archive_reader.py`:

```bash
python3 -m unittest discover -s ml/tests/archive -v
```
