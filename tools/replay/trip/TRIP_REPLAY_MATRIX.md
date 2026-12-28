# Trip Lifecycle Outage Replay Matrix

**Issue:** `#55` (`[P0 · 26/47] Replay outages through the complete trip lifecycle`)

| Network | GNSS | Mount | Expected Guidance | Reroutes |
| :--- | :--- | :--- | :--- | :--- |
| Blocked | Healthy | Valid | `ACTIVE` (`HEALTHY`) | `0` |
| Permitted | Reflected | Valid | `PAUSED` (`REFLECTED_FIX_REJECTED`) | `0` |
| Blocked | Outage | Valid | `CAUTION` (`GNSS_OUTAGE`) | `0` |
| Permitted | Any | Slip | `PAUSED` (`MOUNT_LOSS`) | `0` |
| Any | Restart | Valid | `PAUSED` (`PROCESS_RESTART`, `pos_en=None`) | `0` |
