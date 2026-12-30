"""Deterministic head fitting on validated drive windows. Never opens sealed drives."""

import json
import math
from pathlib import Path

import numpy as np

from ml.src.data.windows import fit_normalization, normalize
from ml.src.data.windows.sequences import Window, _assignment
from ml.src.models.tcn.causal_tcn import CausalSpeedChangeTCN, gaussian_nll_loss

CONFIG = Path(__file__).resolve().parents[3] / "configs" / "tcn_speed_change_v1.json"


def fit_head(windows: list[Window], manifest: dict, destination: Path,
             epochs: int = 50, patience: int = 5) -> dict:
    """Select by calibration NLL. Store a private, non-deployable NumPy checkpoint."""
    if min(epochs, patience) < 1 or destination.exists():
        raise ValueError("Expected positive training limits and a new checkpoint path")
    cfg = json.loads(CONFIG.read_text())
    groups = {}
    seen = set()
    splits = {"train": [], "calibration": []}
    for row in sorted(windows, key=lambda w: (w.drive_id, w.boot_epoch, w.window_end_time_ns)):
        if (row.split not in splits or _assignment(manifest, row.drive_id) != row.split
                or row.manifest_sha256 != manifest["manifest_sha256"]):
            raise ValueError("Sealed or inconsistent drive")
        key = (row.drive_id, row.boot_epoch, row.window_end_time_ns)
        if key in seen or not row.drive_group or groups.setdefault(row.drive_group, row.split) != row.split:
            raise ValueError("Duplicate window or driver leakage")
        seen.add(key)
        if not math.isfinite(row.delta_v_forward_mps) or abs(row.delta_v_forward_mps) > 30:
            raise ValueError("Invalid signed velocity label")
        splits[row.split].append(row)
    for split, rows in splits.items():
        if not rows or {w.drive_id for w in rows} != set(manifest["splits"][split]):
            raise ValueError("Missing drive windows")

    stats = fit_normalization(splits["train"])
    model = CausalSpeedChangeTCN(**{k: cfg[k] for k in
        ("seed", "channels", "kernel_size", "dilations", "sigma_floor_mps")})

    def batches(rows):
        for i in range(0, len(rows), 32):
            batch = rows[i:i+32]
            yield np.asarray([normalize(w, stats) for w in batch]), np.asarray(
                [w.delta_v_forward_mps for w in batch])

    history = []
    best = None
    for epoch in range(epochs):
        train = sum(len(y)*model.train_step_head(x, y, cfg["learning_rate"])["loss"]
                    for x, y in batches(splits["train"])) / len(splits["train"])
        nll = mae = baseline = 0.0
        for x, y in batches(splits["calibration"]):
            mu, sigma = model.forward(x)
            nll += len(y)*gaussian_nll_loss(mu, sigma, y)
            mae += float(np.abs(y-mu).sum())
            baseline += float(np.abs(y).sum())
        count = len(splits["calibration"])
        metrics = {"epoch": epoch, "train_nll": train, "calibration_nll": nll/count,
                       "mae_mps": mae/count, "zero_change_mae_mps": baseline/count}
        if not all(math.isfinite(v) for v in metrics.values()):
            raise ValueError("Non-finite training result")
        history.append(metrics)
        if best is None or nll < best[0]:
            best = nll, epoch, model.head_weight.copy(), model.head_bias.copy()
        elif epoch - best[1] >= patience:
            break

    report = {"config": cfg, "normalization": stats, "best_epoch": best[1], "history": history,
                  "status": "EXPERIMENT_ONLY", "sealed_evaluated": False}
    with destination.open("xb") as stream:
        np.savez(stream, head_weight=best[2], head_bias=best[3],
                 metadata=json.dumps(report, sort_keys=True, allow_nan=False))
    return report
