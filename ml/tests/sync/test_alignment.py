"""Synthetic event pairs and timing-only independent reference data."""

import copy
import json
import math
import unittest
from pathlib import Path

from ml.src.data.archive.reader import TripArchive, read_trip_archive
from ml.src.data.sync import Clock, align_drive

BOOT = "550e8400-e29b-41d4-a716-446655440000"
ORIGIN = 1_700_000_000_000_000  # microseconds
START = 1_250_000_000  # phone nanoseconds at the first common event
STEP = 10_000_000


def fixture(count=100, drift_ppm=0):
    def row(i):
        return {"boot_epoch": BOOT, "measurement_time_ns": START + STEP * i,
                "arrival_time_ns": START + STEP * i + 80_000_000, "utc_display_time_ms": 0}

    def event(i):
        return {"trusted": True, "reference_time": ORIGIN + 10_000 * i,
                "phone_elapsed_ns": START + i * (STEP + 10 * drift_ppm),
                "uncertainty_ns": 100_000}

    streams = {name: [row(i) for i in range(count + 1)] for name in ("accel", "gyro")}
    archive = TripArchive({"drive_id": "synthetic-20", "schema_version": "1.0.0",
                           "consent_eligibility": {"consent_ref_id": "private-example"}}, streams)
    epoch = {
        "events": [event(i) for i in range(0, count + 1, count // 10)],
        "samples": [{"reference_time": ORIGIN + 10_000 * i, "fix_valid": True,
                     "accuracy_m": 0.5} for i in range(count + 1)],
        "outages": [],
    }
    reference = {"drive_id": archive.drive_id, "schema_version": "1.0.0", "independent": True,
                 "source_version": "synthetic-v1", "reference_time_unit": "us",
                 "max_timing_error_ns": 2_000_000, "max_abs_drift_ppm": 500,
                 "max_reference_gap_ns": 25_000_000, "antenna_to_imu_flu_cm": [10, -20, 3],
                 "epochs": {BOOT: epoch}}
    return archive, reference, epoch


def timing_trial():
    archive, reference, epoch = fixture(count=6000, drift_ppm=100)
    for i, error in enumerate([0, 200, -200, 100, -100, 80_000, -100, 100, -200, 200, 0]):
        epoch["events"][i]["phone_elapsed_ns"] += error * 1000
    epoch["outages"] = [[ORIGIN + 20_000_000, ORIGIN + 35_000_000]]
    return align_drive(archive, reference)


class AlignmentTests(unittest.TestCase):
    def test_recovers_offset_drift_rejects_outlier_and_masks_outage(self):
        result = timing_trial()
        epoch = result["epochs"][BOOT]
        fit = epoch["fit"]
        self.assertEqual(fit["outlier_indices"], [5])
        self.assertAlmostEqual(fit["drift_ppm"], 100)
        self.assertEqual(fit["timing_uncertainty_ns"], 300_000)
        self.assertEqual(result["unavailable_ns"], 15_001_500_000)
        self.assertEqual(epoch["clock"]["phone_origin_ns"], START)
        self.assertEqual(Clock(**epoch["clock"]).map_ns(ORIGIN * 1000), START)
        for i, t in enumerate(epoch["reference_phone_ns"]):
            self.assertLess(abs(t - (START + 10_001_000 * i)), STEP)
            self.assertEqual(epoch["reference_valid"][i], not 2000 <= i < 3500)
            for mask in epoch["truth_valid"].values():
                self.assertEqual(mask[i], not 2001 <= i <= 3500)

    def test_verified_archive_and_sidecar_stay_separate(self):
        path = Path(__file__).resolve().parents[3] / "datasets/schemas/archive/fixtures/synthetic_valid"
        archive = read_trip_archive(path)
        original = copy.deepcopy(archive)
        _, ref, epoch = fixture()
        ref["drive_id"] = archive.drive_id
        for event in epoch["events"]:
            event["phone_elapsed_ns"] -= START - 1_000_000_000
        result = align_drive(archive, ref)
        self.assertEqual(archive, original)
        self.assertEqual(result["drive_id"], archive.drive_id)
        self.assertEqual(result["antenna_to_imu_flu_cm"], [10, -20, 3])
        self.assertEqual(result["unavailable_ns"], 0)
        self.assertEqual(result["epochs"][BOOT]["truth_valid"]["gyro"], [True, True])
        for private in ("consent", "grouping_id", "gnss", "values", "arrival_time"):
            self.assertNotIn(private, json.dumps(result))

    def test_no_extrapolation_or_untrusted_endpoints(self):
        archive, ref, epoch = fixture()
        epoch["events"][0]["trusted"] = False
        epoch["events"].pop()
        out = align_drive(archive, ref)["epochs"][BOOT]
        self.assertIsNone(out["reference_phone_ns"][9])
        self.assertIsNone(out["reference_phone_ns"][91])
        self.assertEqual(out["unavailable_ns"], 20 * STEP)
        self.assertEqual(sum(out["truth_valid"]["accel"]), 81)

    def test_reference_quality_and_missing_samples_break_interpolation(self):
        archive, ref, epoch = fixture()
        epoch["samples"][10]["accuracy_m"] = 0.5001
        epoch["samples"][20]["fix_valid"] = False
        epoch["samples"][30]["accuracy_m"] = math.nan
        del epoch["samples"][41:50]
        out = align_drive(archive, ref)["epochs"][BOOT]
        self.assertEqual(out["flags"], {"long_gap": 1, "poor_accuracy": 2, "lost_fix": 1})
        self.assertEqual(out["unavailable_ns"], 16 * STEP)
        invalid = [i for i, value in enumerate(out["truth_valid"]["gyro"]) if not value]
        self.assertEqual(invalid, [10, 20, 30, *range(41, 50)])

    def test_declared_gap_between_valid_endpoints_blocks_short_interpolation(self):
        archive, ref, epoch = fixture()
        del epoch["samples"][1]
        self.assertTrue(align_drive(archive, ref)["epochs"][BOOT]["truth_valid"]["accel"][1])
        epoch["outages"] = [[ORIGIN + 5_000, ORIGIN + 15_000]]
        result = align_drive(archive, ref)["epochs"][BOOT]
        self.assertEqual(result["truth_valid"]["accel"][:3], [True, False, True])
        self.assertEqual(result["unavailable_ns"], 2 * STEP)

    def test_reboot_resets_clock_and_missing_boot_stays_unscored(self):
        archive, ref, epoch = fixture()
        for rows in archive.streams.values():
            rows.extend({"boot_epoch": "second", "measurement_time_ns": i * STEP} for i in range(101))
        result = align_drive(archive, ref)
        self.assertEqual(result["duration_ns"], 2_000_000_000)
        self.assertEqual(result["unavailable_ns"], 1_000_000_000)
        self.assertFalse(any(result["epochs"]["second"]["truth_valid"]["gyro"]))
        second = ref["epochs"]["second"] = copy.deepcopy(epoch)
        for event in second["events"]:
            event["phone_elapsed_ns"] -= START
        result = align_drive(archive, ref)
        self.assertEqual(result["epochs"]["second"]["clock"]["phone_origin_ns"], 0)
        self.assertEqual(result["unavailable_ns"], 0)

    def test_ambiguous_or_unreliable_sync_fails_closed(self):
        for case in ("drift_limit", "insufficient_events", "timing_uncertain", "no_consensus"):
            with self.subTest(case=case):
                archive, ref, epoch = fixture()
                if case == "drift_limit":
                    for i, event in enumerate(epoch["events"]):
                        event["phone_elapsed_ns"] += i * 1_000_000
                elif case == "insufficient_events":
                    epoch["events"] = epoch["events"][:1]
                elif case == "timing_uncertain":
                    epoch["events"][0]["uncertainty_ns"] = STEP
                else:
                    epoch["events"] = epoch["events"][:3]
                    epoch["events"][1]["phone_elapsed_ns"] += STEP
                result = align_drive(archive, ref)["epochs"][BOOT]
                self.assertEqual(result["fit"]["reason"], case)
                self.assertEqual(result["unavailable_ns"], 100 * STEP)
                self.assertFalse(any(result["truth_valid"]["gyro"]))

    def test_invalid_sources_units_and_order_are_rejected(self):
        archive, ref, epoch = fixture()
        for key, value in [("independent", False), ("drive_id", "other"),
                           ("reference_time_unit", "seconds"), ("antenna_to_imu_flu_cm", [0, 0]),
                           ("max_reference_gap_ns", True)]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                align_drive(archive, dict(ref, **{key: value}))
        epoch["samples"].reverse()
        with self.assertRaises(ValueError):
            align_drive(archive, ref)

    def test_equivalent_clock_units_and_two_event_fit(self):
        archive, ref, epoch = fixture(drift_ppm=-75)
        epoch["events"] = epoch["events"][::10]
        expected = align_drive(archive, ref)["epochs"]
        self.assertEqual(expected[BOOT]["fit"]["drift_ppm"], -75)
        for unit in ("ns", "ms"):
            converted = copy.deepcopy(ref)
            converted["reference_time_unit"] = unit
            source = converted["epochs"][BOOT]
            for row in source["events"] + source["samples"]:
                t = row["reference_time"]
                row["reference_time"] = t * 1000 if unit == "ns" else t // 1000
            self.assertEqual(align_drive(archive, converted)["epochs"], expected)

    def test_jitter_and_large_reference_epoch(self):
        archive, ref, epoch = fixture(count=6000, drift_ppm=-80)
        for i, event in enumerate(epoch["events"]):
            event["phone_elapsed_ns"] += (i * 127 % 601 - 300) * 1000
        result = align_drive(archive, ref)["epochs"][BOOT]
        errors = [abs(t - START - i * (STEP - 800))
                  for i, t in enumerate(result["reference_phone_ns"])]
        self.assertLess(max(errors), STEP)
        self.assertGreater(result["fit"]["rms_residual_ns"], 0)

    def test_empty_reference_and_imu_gap(self):
        archive, ref, epoch = fixture()
        del archive.streams["accel"][2:10]
        epoch["samples"] = []
        result = align_drive(archive, ref)["epochs"][BOOT]
        self.assertEqual(result["imu_gap_count"], {"accel": 1, "gyro": 0})
        self.assertEqual(result["unavailable_ns"], result["duration_ns"])
        self.assertEqual(len(result["truth_valid"]["accel"]), 93)
