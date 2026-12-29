"""Regression cases for missing observations hidden by an acceptable mean rate."""

from dataclasses import replace

import pytest

from ml.src.data.aeronavis_pilots.adapter import (
    PilotValidationError,
    validate_pilot_imu_timestamps_ns,
)
from ml.src.data.iovnbd.adapter import (
    IOVNBDSample,
    IOVNBDValidationError,
    build_10hz_benchmark_windows,
)
from ml.src.data.kitti.adapter import (
    KittiOxtsSample,
    KittiValidationError,
    build_causal_windows,
)


def test_pilot_gap_cannot_average_to_100_hz():
    timestamps = list(range(0, 1_000_000_000, 5_000_000)) + [2_000_000_000]
    with pytest.raises(PilotValidationError):
        validate_pilot_imu_timestamps_ns(timestamps)
    assert validate_pilot_imu_timestamps_ns([i * 10_000_000 for i in range(200)]) == 100


@pytest.mark.parametrize("bad", [float("nan"), -1, True, 0, 20_000_000])
def test_invalid_pilot_timestamp(bad):
    with pytest.raises(PilotValidationError):
        validate_pilot_imu_timestamps_ns([0, bad] + [i * 10_000_000 for i in range(2, 201)])


@pytest.mark.parametrize("period", [0.01, 0.05, 0.2, -0.1])
def test_reject_wrong_benchmark_rate(period):
    samples = [IOVNBDSample(i * period, 0, 0, 9.8, 0, 0, 0, 1) for i in range(20)]
    with pytest.raises(IOVNBDValidationError):
        build_10hz_benchmark_windows("drive", samples)


def test_missing_speed_is_not_a_stationary_label():
    samples = [IOVNBDSample(i / 10, 0, 0, 9.8, 0, 0, 0, 1) for i in range(20)]
    samples[-1] = replace(samples[-1], speed_mps=None)
    with pytest.raises(IOVNBDValidationError):
        build_10hz_benchmark_windows("drive", samples)


def test_kitti_window_cannot_span_dropped_sample():
    samples = [KittiOxtsSample(i / 100, 0, 0, 9.8, 0, 0, 0, 1) for i in range(201)]
    del samples[80]
    with pytest.raises(KittiValidationError):
        build_causal_windows(samples)


def test_kitti_preserves_channel_order_and_rejects_invalid_inputs():
    samples = [KittiOxtsSample(i / 100, i, 1, 2, 3, 4, 5, i * 0.1) for i in range(220)]
    features, labels = build_causal_windows(samples)
    assert features[1, 0].tolist() == [20, 1, 2, 3, 4, 5]
    assert features[1, -1, 0] == 219
    assert labels[1, 0] == pytest.approx(19.9)
    samples[20] = replace(samples[20], gyro_z_rads=float("nan"))
    with pytest.raises(KittiValidationError):
        build_causal_windows(samples)
