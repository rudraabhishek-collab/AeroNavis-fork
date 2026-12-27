# Independent reference alignment · #20

For each accepted drive, map the independent instrument clock into Android elapsed time. Keep this record in the private scoring pipeline. Never pass reference positions, sync events, residuals or validity masks into estimator inputs or model features.

The [pilot inventory](../../../../datasets/manifests/pilot/PILOT_INVENTORY_TEMPLATE.md) is pending collection. Only synthetic results are available. Before using a real archive, confirm current consent, retention and accepted drive status with the private custodian. Confirm the reference is independent under the [field protocol](../../../../docs/field/FIELD_TRIAL_PROTOCOL.md). The tool cannot verify custody or physical independence from a boolean field.

## Run from the repository root

Use Python 3.10+ with the standard library. After [archive verification](../../../../datasets/schemas/archive/TRIP_ARCHIVE_SCHEMA.md), run once for each accepted drive with a fresh output path in approved private storage.

```sh
python3 -m ml.src.data.sync "$ARCHIVE_DIR" "$REFERENCE_JSON" "$PRIVATE_OUTPUT"
```

The command uses the existing archive reader, including its consent metadata and checksum checks. It refuses to overwrite files and creates the output with owner-only permissions on POSIX. Keep the record private even though it omits identity mappings, consent references, coordinates and sensor values. Python callers can use `align_drive(verified_archive, reference_dict)`.

## Reference input

This minimal synthetic example matches the two IMU rows of the repository's [archive fixture](../../../../datasets/schemas/archive/fixtures/synthetic_valid/manifest.json). The three limits are illustrative test settings. Select and freeze them against instrument specifications and calibration data before evaluation.

```json
{
  "schema_version": "1.0.0",
  "drive_id": "drive-synthetic-001",
  "source_version": "synthetic-v1",
  "independent": true,
  "reference_time_unit": "us",
  "antenna_to_imu_flu_cm": [10, -20, 3],
  "max_reference_gap_ns": 25000000,
  "max_timing_error_ns": 2000000,
  "max_abs_drift_ppm": 500,
  "epochs": {
    "550e8400-e29b-41d4-a716-446655440000": {
      "events": [
        {"trusted": true, "reference_time": 10000, "phone_elapsed_ns": 1000000000, "uncertainty_ns": 100000},
        {"trusted": true, "reference_time": 20000, "phone_elapsed_ns": 1010000000, "uncertainty_ns": 100000}
      ],
      "samples": [
        {"reference_time": 10000, "fix_valid": true, "accuracy_m": 0.2},
        {"reference_time": 20000, "fix_valid": true, "accuracy_m": 0.3}
      ],
      "outages": []
    }
  }
}
```

- Supply increasing integer reference timestamps in `ns`, `us` or `ms`. Use the same unit for samples, events and sorted disjoint outage pairs `[start, end)`. Each epoch assumes one continuous reference clock. Split or reject an instrument clock reset before alignment.
- Match physically common events such as independently verified PPS edges. Mark ambiguous pairings untrusted. Record the measurement uncertainty of each pair in nanoseconds. The phone uses [measurement_time_ns](../../../../docs/contracts/sensors/SENSOR_TIMESTAMPS_AND_COORDINATES.md), never callback arrival, display UTC or the phone GNSS path.
- The lever arm points from reference antenna to phone IMU in vehicle forward, left, up axes, in centimetres. The record preserves this measured vector. Spatial correction still requires reference attitude and is outside this timing transform.
- Input files should cover the accepted drive interval. The archive reader allows a reset at a declared boot change and rejects returning to an earlier boot within a stream.

## Clock and scoring record

Each boot has a separate clock. Convert reference time to ns first. Within the retained anchor range use `phone_origin_ns + round(scale * (reference_ns - reference_origin_ns))`. The offset at that origin is `phone_origin_ns - reference_origin_ns`. Subtract integer origins before floating-point arithmetic to preserve precision for large epochs.

A repeated median of pair slopes, using up to 65 pivots, seeds the fit. Reject excessive deviations from the median offset and refit by least squares on a strict majority with at least three retained pairs when available. Exactly two trusted pairs determine a line but cannot independently expose an outlier. The drift limit still applies. The timing uncertainty indicator adds the largest retained absolute residual and largest declared pair uncertainty. It is a diagnostic, not a statistical confidence bound. Missing consensus, excessive drift or uncertainty and insufficient events leave the entire boot unscored.

| Output | Consumer rule |
| --- | --- |
| `clock`, `fit` | Reconstruct with `Clock(**epoch["clock"]).map_ns(t_ns)` for a fitted boot. Outlier indices refer to the original event list. A null clock has a failure reason. |
| `reference_phone_ns`, `reference_valid` | Parallel to reference samples. Null times indicate extrapolation or no clock. Mapped times alone do not certify truth. |
| `truth_valid.accel`, `truth_valid.gyro` | Boolean masks in original row order within each boot. Keep sensor channels separate even when rates differ. |
| `coverage_spans_ns`, `excluded_boundaries_ns` | Only adjacent good reference samples within the gap limit can support interpolation. Never bridge separate spans. A sample at the start of a declared outage may close the preceding span but the start itself is excluded. Isolated good fixes support only their exact timestamp. |
| `flags`, `imu_gap_count` | Reference rejection and long-gap counts, plus per-channel IMU gaps over 25 ms. Apply the separate motion-window quality checks for #22. |
| `duration_ns`, `unavailable_ns` | Per boot and summed per drive. Measure first to last IMU timestamp across both channels, subtracting the union of covered spans clipped to that range. No cross-reboot time or assumed trailing sample. |

Reference accuracy above 0.5 m, unknown accuracy and lost fixes break coverage. A gap between samples can exclude more time than the declared outage if valid bracketing fixes are absent. Use the masks and spans together in #25 and #36. Preserve the versioned sidecar and original sample order.

## Synthetic review evidence

```sh
python3 -m unittest discover -s ml/tests -v
python3 -m unittest discover -s datasets/manifests/pilot -v
```

The [100 Hz timing trial](../../../tests/sync/test_alignment.py) used 6,001 samples over 60 phone seconds. It placed the first common event at 1.25 phone seconds, added +100 ppm drift, symmetric jitter up to 0.2 ms, one 80 ms outlier and a declared reference outage from 20 to 35 seconds.

| Check | Observed on Python 3.15.2 |
| --- | --- |
| Time error below one 10 ms sample | Maximum 0 ns against the exact synthetic line after symmetric jitter cancellation. A separate asymmetric jitter test also passed the 10 ms bound. |
| Offset and drift | Recovered 1,250,000,000 ns at reference origin 1,700,000,000,000,000,000 ns and +100 ppm. |
| Residuals | 10 of 11 pairs retained. Rejected index 5. RMS 0.141421 ms, maximum 0.2 ms, timing uncertainty indicator 0.3 ms. |
| No scoring across dropout | 1,500 reference samples excluded. Unavailable duration 15.0015 phone seconds, equal to 15 reference seconds multiplied by 1.0001. |
| Reboot | Two 10 ms boot segments, 20 ms total. The second had no reference and all 10 ms were excluded. |

These fixtures establish software behavior only. Real-drive residuals, clock stability and unavailable durations remain pending #19.
