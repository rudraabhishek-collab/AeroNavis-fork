"""Reject discontinuities before building fixed-rate inertial windows."""

import math
from collections.abc import Iterable
from itertools import pairwise


def checked_rate(
    times: Iterable[float],
    hz: int,
    tolerance_hz: float,
    error: type[ValueError],
    units_per_second: int = 1,
) -> float:
    # Half a period is the nearest-sample boundary. Never bridge a missing tick.
    period = units_per_second / hz
    elapsed = 0.0
    count = 0
    for count, (a, b) in enumerate(pairwise(times), 1):
        dt = b - a
        if not 0.5 * period < dt < 1.5 * period:
            raise error(f"Invalid {hz} Hz interval at index {count}: {dt / units_per_second} s")
        elapsed += dt
    if not count:
        raise error("At least two timestamps required")
    rate = count * units_per_second / elapsed
    if not math.isfinite(rate) or abs(rate - hz) > tolerance_hz:
        raise error(f"Expected {hz} +/- {tolerance_hz} Hz, got {rate:.2f} Hz")
    return rate
