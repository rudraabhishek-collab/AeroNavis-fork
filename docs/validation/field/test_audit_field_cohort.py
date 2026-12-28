"""Unit tests for the field cohort auditor."""

import unittest

from docs.validation.field.audit_field_cohort import audit_segment


class FieldCohortAuditTests(unittest.TestCase):
    def test_eligible_segment_passes(self) -> None:
        ok, reason = audit_segment({"independent_reference_valid": True, "filled_by_phone_under_test": False})
        self.assertTrue(ok)
        self.assertEqual(reason, "ELIGIBLE_SCORED")

    def test_reference_gap_and_self_fill_are_rejected(self) -> None:
        ok1, r1 = audit_segment({"independent_reference_valid": False})
        ok2, r2 = audit_segment({"independent_reference_valid": True, "filled_by_phone_under_test": True})
        self.assertFalse(ok1)
        self.assertEqual(r1, "UNSCORED_REFERENCE_GAP")
        self.assertFalse(ok2)
        self.assertEqual(r2, "INVALID_SELF_REFERENCE")


if __name__ == "__main__":
    unittest.main()
