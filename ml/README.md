# AI/ML Research & Export (`ml/`)

## Remediation evidence for the 100 Hz contract

No compatible licensed real cohort was found. IO-VNBD at approximately 10 Hz is excluded from the 100 Hz model. This checkout contains the review decision and no IO-VNBD importer. Do not reconstruct missing ticks. Keep archives, reference tracks, private manifests and checkpoints outside Git.

1. In Python, pass approved private archive directories to `ml.src.data.archive.intake.screen` with source, version and license_reference. The existing reader verifies consent and checksums. The screen reports per-epoch cadence, rejects undersized or slow streams and detects duplicated IMU content. Its timing screen alone cannot establish licensing, mount stability or valid labels.
2. Freeze drive assignments with `partition_drives` including protected grouping, lineage and content hashes. Follow [window preparation](src/data/windows/README.md) using an independent signed forward speed reference and approved PHONE-to-FLU rotation. Only training windows fit normalization.
3. Call `ml.src.models.tcn.training.fit_head(windows, manifest, destination)` on all train and calibration drives. This experiment keeps the original seeded NumPy TCN backbone frozen. It selects output-head parameters by calibration NLL, compares velocity-change MAE to zero change and writes an exclusive NPZ with weights, config, normalization and history. It rejects sealed input, duplicate windows, split leakage, missing drives and nonfinite metrics. It does not train the full backbone or evaluate sealed trips.
4. The current exporter reconstructs the synthetic checkpoint, independently of that NPZ. The synthetic float comparison passed and INT8 failed. Never install these outputs. The promotion gate requires the exact independent roster, valid statistics, eligible runtime manifest, artifact digest, tensor verification and LiteRT invocation. Obtain an independently frozen roster, test the trained checkpoint export bridge and repeat on the declared Android tier. No trained release model or new model card exists.


Optional PyTorch TCN motion-assistance experiments, held-out evaluation, and LiteRT (CPU float & INT8) export.

- **Owner:** `@shahkhushi0307`
- **Subdirectories:**
  - `src/` — Reusable preprocessing, windowing, model definitions, and evaluation metrics
  - `configs/` — Reproducible experiment configurations
  - `scripts/` — Training, replay evaluation, and LiteRT export entry points
  - `tests/` — Unit tests using small synthetic fixtures only (no large datasets in Git)

For #22, see [mounted IMU windows](src/data/windows/README.md) for causal sampling, training-only normalization and the shared Android fixture.

For independent scoring, see [IMU and reference clock alignment](src/data/sync/README.md) for the private export command, validity masks and synthetic results.

For #40, see [LiteRT float32 & INT8 export](scripts/export/README.md) and the [comparison report](scripts/export/EXPORT_COMPARISON_REPORT.md) for compatibility checks, tolerances, and measured INT8 rejection evidence.

## Local Python Setup & Tests (`#175`)

Create an isolated virtual environment (`.venv/` is gitignored) and install the dependencies in [requirements.txt](requirements.txt):

```sh
python3 -m venv .venv
.venv/bin/python -m pip install --upgrade pip
.venv/bin/python -m pip install -r ml/requirements.txt
```

Run the full `ml/tests/` suite from the repository root:

```sh
PYTHONPATH=. .venv/bin/python -m unittest discover -s ml/tests -v
```

See [docs/TRD.md](../docs/TRD.md) §4, [docs/RESEARCH_FEASIBILITY_RISKS.md](../docs/RESEARCH_FEASIBILITY_RISKS.md), and [CONTRIBUTING.md](../CONTRIBUTING.md) §12.
