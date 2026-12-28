# Parked Calibration & Sensor Diagnostics (`android/feature/diagnostics/`)

Deliverables for **Issue `#51` (`[P0 · 21/47] Show parked calibration and sensor diagnostics`)** under Milestone **M5**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-010`, `AN-048`, `M5`

## Key Behaviors

1. **Distinct Setup States**: `STATIONARY_SETUP`, `MOTION_DETECTED`, `REST_CALIBRATION_SUCCEEDED`, `WAITING_FOR_ALIGNMENT`, `UNAVAILABLE_ASSISTANCE`, and `SUPPRESSED_IN_MOTION`.
2. **Unknown vs. Zero Distinction**: `DiagnosticReading.Unknown`, `DiagnosticReading.Unavailable`, and `DiagnosticReading.Observed(value)` ensure unknown satellite/NavIC/sensor counts never render as `0`.
3. **Measurement-Time Diagnostics**: Computes `lastFixAgeMs` from monotonic `measurementTimeNs` (`currentMeasurementTimeNs - lastFixMeasurementTimeNs`) and flags stalled streams.
4. **In-Motion Suppression**: When the vehicle is moving, setup prompts and advanced diagnostics are suppressed automatically without requiring touch interaction, continuing with the eligible guidance mode.
