# AI/ML Research & Export (`ml/`)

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
