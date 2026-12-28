"""Auditor for mounted-car field acceptance cohort ledgers."""

from __future__ import annotations


def audit_segment(segment: dict) -> tuple[bool, str]:
    """Reject unscored segments or any segment filled by the phone under test."""
    if segment.get("aborted", False):
        return False, "ABORTED_RUN"
    if not segment.get("independent_reference_valid", False):
        return False, "UNSCORED_REFERENCE_GAP"
    if segment.get("filled_by_phone_under_test", False):
        return False, "INVALID_SELF_REFERENCE"
    return True, "ELIGIBLE_SCORED"
