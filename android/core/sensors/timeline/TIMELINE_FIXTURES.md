# Timeline Ordering Fixtures & Counter Table

**Issue:** `#16` (`[15/70 P0] Order samples and guard estimator time gaps`)  
**Parameters:** `maxLatenessNs = 50 ms`, `maxGapNs = 100 ms`

| Sequence | Input Events | Output Events | Counters (`emitted / dup / late / gap / reset`) |
| :--- | :--- | :--- | :--- |
| **Reorder + Simultaneous + Dup** | `ACCEL@10ms`, `ACCEL@30ms`, `ACCEL@20ms`, `GYRO@20ms`, `ACCEL@20ms` | `ACCEL@10ms`, `ACCEL@20ms`, `GYRO@20ms`, `ACCEL@30ms` | `4 / 1 / 0 / 0 / 0` |
| **Boot Epoch Change** | `ACCEL@10ms (epoch-1)`, `ACCEL@5ms (epoch-2)` | `ACCEL@10ms`, `EpochResetMarker(epoch-1 -> epoch-2)`, `ACCEL@5ms` | `2 / 0 / 0 / 0 / 1` |
| **Time Gap (> 100 ms)** | `ACCEL@10ms`, `ACCEL@150ms` | `ACCEL@10ms`, `GapMarker(140ms)`, `ACCEL@150ms` | `2 / 0 / 0 / 1 / 0` |
