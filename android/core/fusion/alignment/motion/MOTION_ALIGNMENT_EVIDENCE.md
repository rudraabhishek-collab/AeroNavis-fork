# Motion Alignment State Transitions & Invalidation Evidence

**Issue:** `#18` (`[22/70 P1] Verify vehicle yaw and detect mount changes`)

| Fixture | State Transition | `constraintsEnabled` | `invalidationReason` |
| :--- | :--- | :--- | :--- |
| **Rotated Mount (+90°)** | `UNRESOLVED → ALIGNED` | `true` | `NONE` |
| **Stationary / Reverse / Unexcited** | `UNRESOLVED → UNRESOLVED` | `false` | `NONE` |
| **Mid-Trip Mount Slip** | `ALIGNED → INVALIDATED_SLIP` | `false` | `MOUNT_SLIP` |
| **High Lateral Residual** | `ALIGNED → INVALIDATED_HANDLING` | `false` | `HIGH_RESIDUAL` |
