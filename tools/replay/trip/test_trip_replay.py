"""Unit tests for complete trip-lifecycle outage replay."""

import unittest

from tools.replay.trip.trip_replay import TripEvent, replay_trip


class TripReplayTests(unittest.TestCase):
    def test_matched_runs_are_identical_and_network_loss_stays_active(self) -> None:
        events = [
            TripEvent(1_000_000_000, network_available=False, gnss_available=True, mount_valid=True, pos_en=(10.0, 20.0)),
        ]
        r1 = replay_trip(events)
        r2 = replay_trip(events)
        self.assertEqual(r1, r2)
        self.assertEqual(r1[0]["guidance"], "ACTIVE")

    def test_reflected_fix_and_restart_do_not_resume_or_reroute(self) -> None:
        events = [
            TripEvent(1_000_000_000, True, True, True, pos_en=(10.0, 20.0)),
            TripEvent(2_000_000_000, True, True, True, is_reflected=True, pos_en=(99.0, 99.0)),
            TripEvent(3_000_000_000, True, False, True, restarted=True),
        ]
        out = replay_trip(events)
        from dataclasses import replace
        self.assertEqual(out, replay_trip([replace(e, is_reflected=False) for e in events]))
        self.assertEqual(out[1]["reason"], "REFLECTED_FIX_REJECTED")
        self.assertEqual(out[1]["reroutes"], 0)
        self.assertIsNone(out[2]["pos_en"])
        self.assertEqual(out[2]["reason"], "PROCESS_RESTART")


if __name__ == "__main__":
    unittest.main()
