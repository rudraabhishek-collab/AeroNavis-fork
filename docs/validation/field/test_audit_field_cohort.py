"""Unit tests for the field cohort auditor."""

import unittest

from docs.validation.field.audit_field_cohort import (
    HEADER,
    SCENARIOS,
    audit_ledger,
    audit_segment,
    interval_totals,
)


class FieldCohortAuditTests(unittest.TestCase):
    def test_eligible_segment_passes(self) -> None:
        ok, reason = audit_segment(
            {"independent_reference_valid": True, "filled_by_phone_under_test": False}
        )
        self.assertTrue(ok)
        self.assertEqual(reason, "ELIGIBLE_SCORED")

    def test_reference_gap_and_self_fill_are_rejected(self) -> None:
        ok1, r1 = audit_segment({"independent_reference_valid": False})
        ok2, r2 = audit_segment(
            {"independent_reference_valid": True, "filled_by_phone_under_test": True}
        )
        self.assertFalse(ok1)
        self.assertEqual(r1, "UNSCORED_REFERENCE_GAP")
        self.assertFalse(ok2)
        self.assertEqual(r2, "INVALID_SELF_REFERENCE")

    def test_missing_or_string_flags_are_not_evidence(self):
        for row in (
            {"independent_reference_valid": True},
            {
                "independent_reference_valid": "false",
                "filled_by_phone_under_test": False,
            },
        ):
            self.assertFalse(audit_segment(row)[0])


class LedgerTests(unittest.TestCase):
    def setUp(self):
        # Test-only Markdown held in memory. Never write these rows into the field ledger.
        self.table = "## Physical run records\n| " + HEADER.replace("|", " | ") + " |\n"
        self.table += "| --- " * len(HEADER.split("|")) + "|\n"
        self.rows = [
            f"| test-{scenario}-{i} | {scenario} | {mode} | physical | verified | rigid | "
            "passenger_signed | RTK-GNSS/INS | aligned | no | 45 | 15 | accepted |"
            for scenario in SCENARIOS
            for i, mode in enumerate(["offline"] * 3 + ["connected"] * 2)
        ]

    def audit(self, rows):
        return audit_ledger(self.table + "\n".join(rows))

    def test_reconcile_private_reference_intervals(self):
        segment = {
            "start_ms": 0,
            "end_ms": 20000,
            "accuracy_m": 0.5,
            "independent_reference_valid": True,
            "filled_by_phone_under_test": False,
        }
        last = dict(segment, start_ms=35000, end_ms=60000)
        run = {"duration_ms": 60000, "intervals": [segment, last]}
        records = {row.split("|")[1].strip(): run for row in self.rows}
        table = self.table + "\n".join(self.rows)
        self.assertEqual(interval_totals(run), (45, 15))
        self.assertFalse(audit_ledger(table, records)[1])
        self.assertTrue(audit_ledger(table, {})[1])
        last["accuracy_m"] = 0.51
        self.assertEqual(interval_totals(run), (20, 40))
        self.assertTrue(audit_ledger(table, records)[1])

    def test_invalid_intervals_cannot_contribute(self):
        segment = {
            "start_ms": 0,
            "end_ms": 1000,
            "accuracy_m": 0.1,
            "independent_reference_valid": True,
            "filled_by_phone_under_test": False,
        }
        for bad in (
            {"aborted": True},
            {"filled_by_phone_under_test": True},
            {"end_ms": 1001},
            {"start_ms": -1},
        ):
            with self.assertRaises(ValueError):
                interval_totals(
                    {"duration_ms": 1000, "intervals": [dict(segment, **bad)]}
                )
        with self.assertRaises(ValueError):
            interval_totals({"duration_ms": 1000, "intervals": [segment, segment]})

    def test_complete_table_reports_gaps(self):
        report, errors = self.audit(self.rows)
        self.assertEqual(errors, [])
        self.assertIn("Accepted-run gaps=300s", report[-1])

    def test_external_benchmark_cannot_supply_field_coverage(self):
        rows = [row.replace("| physical |", "| IO-VNBD |") for row in self.rows]
        report, errors = self.audit(rows)
        self.assertTrue(any("Source" in error for error in errors))
        for scenario in SCENARIOS:
            self.assertIn(f"{scenario}: offline=0, connected=0", report)

    def test_missing_coverage_and_duplicates_hold(self):
        for rows in (
            [],
            self.rows[:-1],
            self.rows + self.rows[:1],
            [row.replace("connected", "offline") for row in self.rows],
        ):
            self.assertTrue(self.audit(rows)[1])
        self.assertTrue(audit_ledger("unrelated document")[1])

    def test_invalid_evidence_holds_without_echoing_trip_ids(self):
        for old, new in (
            ("physical", "simulated"),
            ("verified", "unknown"),
            ("passenger_signed", "driver"),
            ("RTK-GNSS/INS", "phone"),
            ("aligned", "unknown"),
            ("no", "yes"),
            ("45", "nan"),
            ("15", "-1"),
            ("15", "inf"),
            ("rigid", "unknown"),
        ):
            with self.subTest(new=new):
                bad = self.rows[0].replace(f"| {old} |", f"| {new} |")
                report, errors = self.audit([bad] + self.rows[1:])
                self.assertTrue(errors)
                self.assertNotIn("test-open_sky", str(report + errors))

    def test_aborted_and_excluded_runs_are_visible_but_never_count(self):
        for status in ("aborted", "excluded"):
            excluded = self.rows[0].replace("accepted", status)
            self.assertTrue(self.audit([excluded] + self.rows[1:])[1])
            report, errors = self.audit(
                [excluded.replace("| 45 |", "| 0 |")] + self.rows[1:]
            )
            self.assertIn(f"{status}=1", report[-1])
            self.assertTrue(errors)


if __name__ == "__main__":
    unittest.main()
