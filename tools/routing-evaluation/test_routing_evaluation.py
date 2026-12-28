"""Unit tests for Issue #14 offline routing evaluation harness."""

from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from evaluate_routing import (  # noqa: E402
    OfflineCarRouter,
    check_candidate_disqualification,
)

CASES_PATH = Path(__file__).resolve().parents[2] / "docs" / "coverage" / "cases.json"


class RoutingEvaluationTests(unittest.TestCase):
    def setUp(self) -> None:
        data = json.loads(CASES_PATH.read_text(encoding="utf-8"))
        self.graph_spec = data["synthetic_car_graph"]
        self.router = OfflineCarRouter(
            directed_edges=[tuple(e) for e in self.graph_spec["directed_edges"]],
            forbidden_turns=[tuple(t) for t in self.graph_spec["forbidden_turns"]],
        )

    def test_coverage_synthetic_car_graph_routes(self) -> None:
        for case in self.graph_spec["routes"]:
            res = self.router.route(case["from"], case["to"])
            self.assertEqual(res.path, case["path"], msg=f"Failed case {case['id']}")
            self.assertEqual(res.cost, case["cost"], msg=f"Failed cost {case['id']}")
            if case["path"] is not None:
                self.assertEqual(res.status, "OK")
                self.assertTrue(self.router.verify_legal_path(res.path))
            else:
                self.assertEqual(res.status, "NO_ROUTE")

    def test_roundabout_maneuvers_and_one_way_ring(self) -> None:
        # One-way roundabout ring R1 -> R2 -> R3 -> R1
        rb_router = OfflineCarRouter(
            directed_edges=[
                ("IN", "R1", 1.0),
                ("R1", "R2", 1.0),
                ("R2", "R3", 1.0),
                ("R3", "R1", 1.0),
                ("R3", "OUT", 1.0),
            ],
            roundabout_nodes={"R1", "R2", "R3"},
        )
        res = rb_router.route("IN", "OUT")
        self.assertEqual(res.path, ["IN", "R1", "R2", "R3", "OUT"])
        self.assertIn("ROUNDABOUT_VIA_R2", res.maneuvers)

    def test_cancellation_and_cold_offline_restart(self) -> None:
        # Cancelled request must not emit a route
        cancelled = self.router.route("A", "C", cancelled_requests={"req-99"}, request_id="req-99")
        self.assertEqual(cancelled.status, "CANCELLED")
        self.assertIsNone(cancelled.path)

        # Cold offline restart: serialize snapshot and reload fresh router
        snapshot = self.router.to_snapshot_json()
        restarted = OfflineCarRouter.from_snapshot_json(snapshot)
        res = restarted.route("A", "C")
        self.assertEqual(res.path, ["A", "B", "D", "C"])
        self.assertEqual(res.cost, 5.0)

    def test_illegal_shortcut_or_network_disqualifies_candidate(self) -> None:
        ok, _ = check_candidate_disqualification(self.router, ["A", "B", "C"], used_network=False)
        self.assertFalse(ok)
        ok_net, _ = check_candidate_disqualification(self.router, ["A", "B"], used_network=True)
        self.assertFalse(ok_net)


if __name__ == "__main__":
    unittest.main()
