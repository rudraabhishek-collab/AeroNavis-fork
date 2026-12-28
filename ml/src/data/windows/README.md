# Mounted IMU windows (#22)

Use Python 3.10+ from the repository root. Pass a consent-checked archive from
`read_trip_archive`, its private [reference sidecar](../sync/README.md), and
the frozen [split manifest](../splits/README.md). Supply independent signed
`forward_speed_mps` at the IMU origin on the reference sample rows. The
timing-only sidecar alone cannot produce speed labels.

For each stable mount interval, pass a `Mount` with the archived mount ID,
boot epoch, inclusive alignment time and exclusive invalidation time from the
alignment record. End the interval on slip, handling or loss of alignment.
For PHONE data supply the recorded 3×3 phone-to-vehicle rotation in row order.
VEHICLE_FLU data already has this rotation applied.

```python
from collections import Counter
from ml.src.data.windows import generate, fit_normalization, normalize

rejected = Counter()
windows = generate(archive, reference, manifest, mount, ends_ns, rejected)
training = list(windows)  # small training example
stats = fit_normalization(training)
inputs = [normalize(w, stats) for w in training]
labels = [w.delta_v_forward_mps for w in training]
print(dict(rejected))
```

For production fitting, stream all training drives in a fixed order through
one call to `fit_normalization`. Save its JSON result alongside the model.
Use the same metadata for every split. Each accepted tick contributes once
per window to population moments. The digest covers sorted compact JSON
excluding the digest field itself. Keep archives, labels and drive IDs private.

## Timing and rejection

Choose window ends in boot-relative measurement nanoseconds. At each of the
200 ticks from end − 1.99 s through end, take the latest measurement at or
before that tick independently per stream. The first sample used must be
within the two-second interval and the final tick must have a measurement in
its last 10 ms. Reject raw gaps over 25 ms. No future IMU sample is used.
Only the label path interpolates independent speed, within one continuous
valid span, at end and end − 2.00 s. Subtract start speed from end speed.

Each result keeps the drive ID, driver group, split, boot, end time and quality
mask outside the model tensor. All 200 mask entries must pass. Each rejected
candidate increments its first failure reason in the supplied Counter.
Invalid archive clocks, rotations or split manifests stop the drive.
The generator consumes one verified interval and one drive per call.

## Reproduce the synthetic check

Run `python3 -m unittest discover -s ml/tests` and
`python3 docs/contracts/motion/check_motion_contract.py`.
The [shared JSON fixture](../../../tests/windows/rotated.json) uses eight
repeating PHONE samples per stream. Start at index 0 at the label anchor,
then use indices 1 through 200 modulo 8. The expected single-batch float32
tensor is stored as 200 rows of six channels. Python matched every element
and recovered +2 m/s from 10 to 12 m/s. Android can load the same fixture
for #43. These checks use synthetic data only.
