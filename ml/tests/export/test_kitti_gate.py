"""KITTI research checks cannot authorize Android deployment."""

import json
from zipfile import ZipFile

import numpy as np
import pytest

from android.app.release.check_baseline import verify_apk
from ml.scripts.export.train_and_export_kitti import (
    ROOT,
    KittiValidationError,
    check_conversion,
    load_splits,
    require_improvement,
)


@pytest.mark.parametrize(
    "delta,sigma",
    [
        (0, 1),
        (-1, 1),
        (float("nan"), 1),
        (1, 0),
        (1, float("inf")),
    ],
)
def test_reject_ties_regressions_and_invalid_uncertainty(delta, sigma):
    with pytest.raises(KittiValidationError):
        require_improvement(np.array([[delta, sigma]]), np.ones((1, 1)))


def test_historical_kitti_result_fails_baseline():
    # Freeze the 6db6c0e regression independently of the latest export metadata.
    # One synthetic residual reproduces the two historical aggregate errors.
    target = 1.7606
    pred = target - 2.3264
    with pytest.raises(KittiValidationError, match="Rejected MAE"):
        require_improvement(np.array([[pred, 1.0]]), np.array([[target]]))


def test_improved_kitti_result_passes_mae_check():
    # Synthetic counterpart using the metrics from 37c4ee3. This checks MAE only.
    target = 1.7606
    pred = target - 1.1118
    result = require_improvement(np.array([[pred, 1.0]]), np.array([[target]]))
    assert result == pytest.approx((1.1118, 1.7606))


def test_incomplete_roster_is_rejected(tmp_path):
    with pytest.raises(KittiValidationError, match="Missing required drives"):
        load_splits(tmp_path)


def test_int8_parity_after_baseline_improvement():
    config = json.loads((ROOT / "ml/configs/export_litert_v1.json").read_text())
    source = np.array([[1.0, 1.0]])
    labels = np.ones((1, 1))
    tensor = {"dtype": "int8", "signed": True, "quantization": {"scale": 0.1, "zero_point": 0}}
    run = {
        "required_operators": ["CONV_2D"],
        "input_tensor": dict(tensor, name="imu", shape=[1, 200, 6]),
        "output_tensor": dict(tensor, name="motion", shape=[1, 2]),
        "input_quantized_int8": np.zeros((1, 200, 6), dtype=np.int8),
        "output_quantized_int8": np.array([[10, 10]], dtype=np.int8),
        "outputs": source.copy(),
    }
    assert check_conversion(run, source, labels, config)[0] == 0
    run["outputs"][0, 1] = 1.5
    with pytest.raises(KittiValidationError, match="sigma"):
        check_conversion(run, source, labels, config)
    run["output_tensor"]["shape"] = [1, 1]
    with pytest.raises(KittiValidationError, match="shape"):
        check_conversion(run, source, labels, config)


@pytest.mark.parametrize("asset", ["assets/model.TFLITE", "assets/renamed.bin", "res/raw/net.dat"])
def test_apk_rejects_learned_assets(tmp_path, asset):
    apk = tmp_path / "synthetic.apk"
    with ZipFile(apk, "w") as output:
        output.writestr("AndroidManifest.xml", b"")
        output.writestr("classes.dex", b"")
    verify_apk(apk)
    with ZipFile(apk, "a") as output:
        output.writestr(asset, b"1234TFL3")
    with pytest.raises(ValueError, match="Unapproved"):
        verify_apk(apk)


def test_only_training_windows_overlap(tmp_path, monkeypatch):
    from types import SimpleNamespace

    from ml.scripts.export import train_and_export_kitti as experiment
    from ml.src.data.kitti.adapter import KittiOxtsSample

    drives = {}
    for index, name in enumerate(experiment.TRAIN + experiment.EVAL):
        path = tmp_path / name / "oxts"
        path.mkdir(parents=True)
        drives[path] = SimpleNamespace(
            samples=[KittiOxtsSample(i / 100, index, 0, 9.8, 0, 0, 0, i / 100) for i in range(400)]
        )
    monkeypatch.setattr(experiment, "load_kitti_oxts_sequence", drives.__getitem__)
    x, _, evaluation, _ = load_splits(tmp_path)
    assert x.shape == (22, 200, 6)
    assert evaluation.shape == (2, 200, 6)
    drives[path] = next(iter(drives.values()))
    with pytest.raises(KittiValidationError, match="Repeated drive"):
        load_splits(tmp_path)
