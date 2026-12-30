# AeroNavis Mounted-Car Pilot Protocol (`#59`)

## Pilot Drives (`docs/validation/field/FIELD_COHORT_LEDGER.md`)
- **`PILOT-PENDING-01` (Open Sky / Offline):** Baseline GNSS + 100 Hz IMU continuity + offline routing without internet.
- **`PILOT-PENDING-02` (Genuine Tunnel / Offline):** Real GNSS-denied tunnel (never simulated by disabling permissions), IMU propagation, drift, and recovery.
- **`PILOT-PENDING-03` (Urban Fork / Connected):** Urban canyon GNSS degradation, competing road hypotheses, and fork guidance correctness.

## Safety & Integrity Rules
- All device interaction must be performed by a passenger or before the vehicle starts moving.
- Record monotonic sensor timestamps (`elapsedRealtimeNanos`), device model, Android version, and consent metadata.
- Never upload continuous location history or raw sensor recordings to Sarvam AI.
- Post-drive validation: `.venv/bin/python -m unittest discover -s docs/validation/field -v`.

## Private post-drive checks

Before driving, verify that the approved recorder can export both raw IMU streams and a manifest using a stationary dry run. The debug parked gyro check discards its calibration samples. Trip history alone cannot supply a training archive. Follow the [equipment and run sheet](../field/FIELD_TRIAL_PROTOCOL.md) and [consent checklist](../../datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md). Keep recordings, signatures and actual identifiers outside Git.

After private review of consent, retention and intended use, run from the repository root with the private archive directories and an opaque approval reference. The order of the output follows sorted directory paths.

```sh
.venv/bin/python -m ml.src.data.aeronavis_pilots --license-reference "$APPROVAL_REF" \
  "$OPEN_SKY_ARCHIVE" "$TUNNEL_ARCHIVE" "$URBAN_FORK_ARCHIVE"
.venv/bin/python -m unittest discover -s docs/validation/field -v
.venv/bin/python docs/validation/field/audit_field_cohort.py --intervals "$PRIVATE_INTERVALS_JSON"
```

The first command checks the archive reader, duplicate drives and the 100 Hz adapter for each accelerometer and gyro stream within each boot epoch. At least 200 samples per stream, strictly 5–15 ms between measurements and a mean rate of 90–110 Hz are required. No resampling is applied. A timing pass still requires independent reference, mount, clock, scenario and operator review. The command does not authenticate rights or sign-off.

Enter only reviewed, redacted observations in the [cohort ledger](../validation/field/FIELD_COHORT_LEDGER.md). Freeze training and acceptance assignments before fitting. Keep acceptance drives sealed. Verify commercial training and redistribution rights separately. Training requires aligned independent forward-speed labels and [mount intervals](../../ml/src/data/windows/README.md). The three reservations alone cannot qualify the [production model](../../ml/src/evaluation/promotion/PROMOTION_DECISION_TABLE.md).
