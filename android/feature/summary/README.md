# `:feature:summary`

Trip completion summary, privacy/history settings, and offline local notice reader (`#56`).

## Responsibilities
- **Trip completion & summary**: Displays total tracked distance, estimated subset, unknown time, outage time, and nullable `maxBoundM` with distinct labels, while separating trip stop completion from summary persistence outcome (`Saved`, `Skipped`, `RejectedStaleGeneration`, `StorageFailed`).
- **History & retention settings**: Exposes opt-in toggle (`historyEnabled`, default-off), 30-day retention explanation, and single/bulk history deletion via `:core:storage:history` (`TripHistoryRepository`), with zero silent retries on storage failure.
- **Offline notice reader**: Loads replaceable bundled `privacy.txt`, `terms.txt`, and `attribution.txt` resources from `src/main/resources/notices/` with no network dependency and large-font accessibility support.
