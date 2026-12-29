# Mounted-car field acceptance cohort ledger (redacted)

**#59 / #176 · PENDING_PHYSICAL_DRIVES**
No signed physical runs have been entered. No field accuracy or outage qualification is claimed.

## Reserved pilot IDs (no observations)

| Identifier | Scenario | Connectivity | Status |
|---|---|---|---|
| PILOT-PENDING-01 | Open sky | Offline | BLOCKED |
| PILOT-PENDING-02 | Genuine tunnel | Offline | BLOCKED |
| PILOT-PENDING-03 | Urban fork | Connected | BLOCKED |

These reservations do not count toward the physical run totals. Follow the field protocol with a passenger operator, signed consent, a tested mount, independent reference and a frozen release candidate. Preserve both network modes and the larger cohort requirements below.

## Coverage required

| Scenario | Network coverage | Observation to confirm |
| --- | --- | --- |
| open_sky | offline and connected | Open sky with a valid reference baseline |
| tunnel | offline and connected | Genuine tunnel and observed satellite loss |
| urban_fork | offline and connected | Urban fork with independently verified road choice |
| thermal | offline and connected | Actual device thermal state over the mounted run |

## External evidence review

[IO-VNBD at 6c8ec6f](https://github.com/onyekpeu/IO-VNBD/tree/6c8ec6fb94d87fc0cc08d37378bc89a0be239025) · **0 qualifying trips**. The [dataset paper](https://pmc.ncbi.nlm.nih.gov/articles/PMC7907232/) describes real vehicle and smartphone recordings. The repository lists 564 CSV files across synchronized and unsynchronized collections. File count cannot establish independent trip count.

The synchronized S1 sample headers show phone GPS accuracy and inertial data (`S-S1.csv`) alongside vehicle GPS, wheel speeds and yaw rate (`V-S1.csv`). The published phone sampling rate is 10 Hz. The field protocol calls for 100 Hz accelerometer and gyro capture. Synchronizing streams does not establish an independent RTK-GNSS/INS solution or certify reference continuity within 0.5 m.

The documentation, file inventory and sample headers reviewed did not establish passenger sign-off, protocol consent, paired network states, clock checks or the four required scenarios for an AeroNavis build. Keep this source outside the acceptance cohort. No trajectories were scored or imported. See the [source decision matrix](../../../datasets/schemas/consent/DATA_SOURCE_DECISION_MATRIX.md).

## Physical run records

| Trip ID | Scenario | Network | Source | Consent | Mount | Operator | Reference | Clock | Phone fill | Scored s | Gap s | Result |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |

## Recording and review

Use the [field protocol](../../field/FIELD_TRIAL_PROTOCOL.md) and [consent checklist](../../../datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md).
Keep the signed run sheet, full interval log, reference calibration and raw recordings in approved private storage.
Record only an opaque trip ID and the fields above. Use one row per independent trip with its registered primary scenario.
Keep replay, software masking and synthetic fixtures separate.

- Use the scenario and network tokens above. Record source `physical`, consent `verified`, mount `rigid`, operator `passenger_signed`, reference `RTK-GNSS/INS`, clock `aligned` (start and end), phone fill `no` only when documented. Use `unknown` for missing evidence.
- Enter scored and unscored reference-gap seconds separately. Exclude lost reference fixes and errors above 0.5 m from scored time. Never substitute phone estimates. Verify interval boundaries, scenario observations and network pairing against the run sheets before marking a run `accepted`. Keep `aborted` and `excluded` runs visible with zero scored seconds.
- Run `python3 docs/validation/field/audit_field_cohort.py` from the repository root. Exit 1 holds incomplete or invalid cohorts. Exit 0 confirms ledger checks only. The protocol floor is five independent trips per scenario with both network modes represented. Check the variance-based sample requirement separately before freezing the cohort.

### Cross-check against private interval records

Run `python3 docs/validation/field/audit_field_cohort.py --intervals /path/to/intervals.json` to recompute accepted rows locally. Without this option the auditor checks ledger declarations only. Neither check authenticates operator sign-off or equipment.

Provide a JSON object keyed by the exact opaque trip IDs. Each value contains `duration_ms` and an ordered `intervals` array. Use integer milliseconds from the start of the run. Each interval contains `start_ms` (inclusive), `end_ms` (exclusive), `independent_reference_valid` (boolean), `filled_by_phone_under_test` (boolean) and `accuracy_m` (worst independent reference error bound for the interval). Split intervals at every quality change. Uncovered time and missing or inadequate reference quality count as gaps. Overlap, phone fill, aborts or mismatched totals block acceptance. Keep this file outside Git.
