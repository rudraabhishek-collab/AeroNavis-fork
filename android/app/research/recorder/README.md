# Opt-In Research Recorder (`android/app/research/recorder/`)

Deliverables for **Issue `#13` (`[16/70 P0] Connect opt-in recording to the trip archive`)** under Milestone **M1**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@sumittiwari1302`
- **Gradle Implementation:** [ResearchRecorder.kt](../../src/main/kotlin/org/aeronavis/app/research/recorder/ResearchRecorder.kt)
- **JUnit Tests:** [ResearchRecorderTest.kt](../../src/test/kotlin/org/aeronavis/app/research/recorder/ResearchRecorderTest.kt)
- **Python Archive Compatibility Test:** [test_recorder_compat.py](../../../../ml/tests/archive/test_recorder_compat.py)

## Key Guarantees

1. **Disabled by default**: Normal navigation/guidance never starts research recording implicitly.
2. **Consent & custody gate**: Requires explicit `researchRecordingEnabled == true`, `consentRefId`, `custodianId`, `driveId`, `bootEpoch`, and `nowUtcMs < retentionExpiryUtcMs`.
3. **App-private encrypted staging + atomic finalization**: Writes AES-GCM encrypted streams on a bounded worker (`noBackupFilesDir`, excluded in `data_extraction_rules.xml`); `manifest.json` with SHA-256 digests is written only after a complete write. Incomplete writes remain unreadable for export/training.
4. **Deliberate export & independent deletion**: Expiry/withdrawal deletes only research archives and staging files without touching downloaded maps or guidance state.

## Verification Commands

```bash
cd android && ./gradlew :app:testDebugUnitTest
python3 -m unittest discover -s ml/tests/archive -v
```
