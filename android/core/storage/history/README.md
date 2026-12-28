# Optional Trip Summary & History Storage (`android/core/storage/history/`)

Deliverables for **Issue `#52` (`[P0 · 22/47] Store optional trip summaries and delete history`)** under Milestone **M5**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-011`, `NFR-005`, `AN-049`, `M5`
- **Related:** [docs/BACKEND_DATABASE_SCHEMA.md](../../../../docs/BACKEND_DATABASE_SCHEMA.md) · [docs/database/DATA_LIFECYCLE.md](../../../../docs/database/DATA_LIFECYCLE.md) · [docs/security/DATA_SECURITY.md](../../../../docs/security/DATA_SECURITY.md)

## Key Guarantees

1. **Default-Off Session-Only:** `privacy_preferences.historyEnabled` defaults to `false`. Normal trips write zero rows.
2. **Zero Coordinates & Pack Independence:** `navigation_session` stores only random `sessionId`, monotonic `elapsedMs`, `trackedM`, `estimatedM` ($\le$ `trackedM`), overlapping `unknownMs`/`outageMs`, nullable `maxBoundM` (never converted to `0`), and `endReason` — with **no coordinates** and **no foreign keys** to region packs.
3. **30-Day Expiry & Generation Guard:** Opted-in summaries expire after 30 days (`2,592,000,000 ms`). Clearing history or disabling history increments `consentGeneration` atomically so delayed writes cannot restore erased history.
4. **Backup Exclusion & Safe Failure:** Stored in `noBackupFilesDir` (excluded in `android/app/src/main/res/xml/data_extraction_rules.xml`), and full-disk errors return `SaveResult.StorageFailed` without blocking trip/service shutdown.
