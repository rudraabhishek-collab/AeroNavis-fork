"""Validation for monotonic 100 Hz Android pilot recordings."""

from __future__ import annotations

from collections.abc import Sequence

from ml.src.data.cadence import checked_rate


class PilotValidationError(ValueError):
    """Raised when a physical pilot recording fails 100 Hz or monotonicity checks."""


def validate_pilot_imu_timestamps_ns(timestamps_ns: Sequence[int]) -> float:
    """Verify monotonic nanosecond timestamps and genuine ~100 Hz delivery."""
    if len(timestamps_ns) < 200:
        raise PilotValidationError(f"Insufficient pilot samples: {len(timestamps_ns)} < 200")
    if any(type(t) is not int or not 0 <= t < 2**63 for t in timestamps_ns):
        raise PilotValidationError("Expected nonnegative signed 64-bit nanoseconds")
    return round(checked_rate(timestamps_ns, 100, 10, PilotValidationError, 10**9), 2)
