import json
import unittest
from collections import Counter
from dataclasses import replace
from pathlib import Path

from ml.src.data.splits import partition_drives
from ml.src.data.windows import Mount, fit_normalization, generate, normalize
from ml.tests.sync.test_alignment import BOOT, START, STEP, fixture

END = START + 200 * STEP
GOLDEN = json.loads(Path(__file__).with_name("rotated.json").read_text())


class SequenceTests(unittest.TestCase):
    def setUp(self):
        self.archive, self.reference, self.epoch = fixture(count=220)
        self.manifest = partition_drives([{"drive_id": str(i)} for i in range(6)], 12, "v1")
        self.drive = self.manifest["splits"]["train"][0]
        self.archive.manifest.update(
            drive_id=self.drive,
            grouping_id={"driver_group": "group"},
            calibration_ref={"mount_id": "flat", "yaw_resolved": True},
        )
        self.reference["drive_id"] = self.drive
        self.mount = Mount("flat", BOOT, START, END + STEP * 21, GOLDEN["phone_to_flu"])
        for name, rows in self.archive.streams.items():
            for i, row in enumerate(rows):
                row.update(
                    schema_version="1.0.0",
                    source=name.upper(),
                    quality="GOOD",
                    frame="PHONE",
                    units="m/s^2" if name == "accel" else "rad/s",
                    values=GOLDEN[name][i % 8].copy(),
                )
        for i, sample in enumerate(self.epoch["samples"]):
            sample["forward_speed_mps"] = 10 + i / 100
        self.rejected = Counter()

    def windows(self, *ends):
        return list(
            generate(
                self.archive,
                self.reference,
                self.manifest,
                self.mount,
                ends or [END],
                self.rejected,
            )
        )

    def test_golden(self):
        (w,) = self.windows()
        stats = fit_normalization([w])
        self.assertEqual(w.delta_v_forward_mps, 2)
        self.assertEqual(
            (w.drive_id, w.drive_group, w.window_end_time_ns), (self.drive, "group", END)
        )
        self.assertEqual(w.quality_mask, (True,) * 200)
        self.assertEqual(stats["channels"], GOLDEN["channels"])
        for key in ("mean", "std"):
            for actual, expected in zip(stats[key], GOLDEN[key]):
                self.assertAlmostEqual(actual, expected, places=12)
        self.assertEqual([list(row) for row in normalize(w, stats)], GOLDEN["tensor"])
        self.assertFalse(self.rejected)

    def test_causal_hold_and_separate_truth(self):
        (w,) = self.windows()
        self.archive.streams["accel"][201]["values"][0] = 999
        self.archive.streams["gyro"][201]["quality"] = "BAD"
        self.archive.streams["gnss"] = [{"speed": 1000}]
        self.assertEqual(self.windows(), [w])
        self.epoch["samples"][200]["forward_speed_mps"] += 1
        self.archive.streams["gyro"][100]["measurement_time_ns"] += 1
        (new,) = self.windows()
        self.assertEqual(new.delta_v_forward_mps, 3)
        self.assertEqual(new.tensor[99], w.tensor[99][:3] + w.tensor[98][3:])
        self.assertEqual(new.tensor[:99], w.tensor[:99])

    def test_short_gap_and_recovery(self):
        rows = self.archive.streams["accel"]
        del rows[:2]
        self.assertEqual(self.windows(), [])
        del rows[3:5]
        self.assertEqual(len(self.windows(END + 2 * STEP, END + 10 * STEP)), 1)
        self.assertEqual(self.rejected, {"short": 1, "gap": 1})

    def test_boundaries(self):
        row = self.archive.streams["gyro"][55]
        for field, value, reason in (
            ("split", "sealed_test", "boundary"),
            ("quality", "BAD", "quality"),
            ("values", [0, float("nan"), 3], "values"),
            ("frame", "LOCAL_ENU", "frame"),
        ):
            with self.subTest(field=field):
                old = row.copy()
                row[field] = value
                self.assertEqual(self.windows(), [])
                self.assertEqual(self.rejected[reason], 1)
                row.clear()
                row.update(old)
        self.mount = replace(self.mount, valid_until_ns=END)
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected["mount"], 1)

    def test_reference_outage_and_missing_speed(self):
        sample = self.epoch["samples"][99]
        sample["fix_valid"] = False
        self.assertEqual(self.windows(), [])
        sample["fix_valid"] = True
        del self.epoch["samples"][200]["forward_speed_mps"]
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected, {"sync": 1, "speed": 1})

    def test_split_and_metadata_integrity(self):
        (w,) = self.windows()
        stats = fit_normalization([w])
        held = self.manifest["splits"]["sealed_test"][0]
        self.archive.manifest["drive_id"] = self.reference["drive_id"] = held
        (test,) = self.windows()
        with self.assertRaises(ValueError):
            fit_normalization([w, test])
        self.assertEqual(normalize(test, stats), normalize(w, stats))
        stats["mean"][0] += 1
        with self.assertRaises(ValueError):
            normalize(w, stats)
        self.manifest["splits"]["train"].append(held)
        with self.assertRaises(ValueError):
            self.windows()

    def test_vehicle_frame_and_unresolved_yaw(self):
        for row in self.archive.streams["gyro"]:
            row["frame"] = "VEHICLE_FLU"
        self.assertEqual(self.windows()[0].tensor[0][3:], tuple(GOLDEN["gyro"][1]))
        self.archive.manifest["calibration_ref"]["yaw_resolved"] = False
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected["mount"], 1)

    def test_incomplete_tail_and_boot_change(self):
        rows = self.archive.streams["gyro"]
        del rows[200:]
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected["short"], 1)
        for row in rows[120:]:
            row["boot_epoch"] = "second"
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected["gap"], 1)

    def test_reference_interpolation_stays_within_valid_span(self):
        del self.epoch["samples"][200]
        self.assertAlmostEqual(self.windows()[0].delta_v_forward_mps, 2)
        self.epoch["samples"][199]["fix_valid"] = False
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected["sync"], 1)

    def test_gap_threshold(self):
        rows = self.archive.streams["gyro"]
        del rows[100]
        rows[100]["measurement_time_ns"] += 5_000_000
        self.assertEqual(len(self.windows()), 1)
        rows[100]["measurement_time_ns"] += 1
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected, {"gap": 1})

    def test_rotation_and_time_errors(self):
        self.mount = replace(self.mount, phone_to_flu=((1, 0, 0), (0, 1, 0), (0, 0, -1)))
        with self.assertRaises(ValueError):
            self.windows()
        self.mount = replace(self.mount, phone_to_flu=None)
        self.assertEqual(self.windows(), [])
        self.assertEqual(self.rejected, {"frame": 1})
        rows = self.archive.streams["accel"]
        rows[42]["measurement_time_ns"] = rows[41]["measurement_time_ns"]
        with self.assertRaises(ValueError):
            self.windows()
