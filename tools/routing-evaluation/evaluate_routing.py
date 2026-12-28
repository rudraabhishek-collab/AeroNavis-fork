#!/usr/bin/env python3
"""Deterministic turn-restricted car-graph router and Issue #14 evaluator."""

from __future__ import annotations

import heapq
import json
from dataclasses import dataclass
from typing import Any


@dataclass(frozen=True)
class RouteEvaluationResult:
    status: str  # "OK", "NO_ROUTE", "CANCELLED", "ILLEGAL_MANEUVER"
    path: list[str] | None
    cost: float | None
    maneuvers: list[str]


class OfflineCarRouter:
    """Turn-restricted directed graph router simulating offline car routing rules."""

    def __init__(
        self,
        directed_edges: list[tuple[str, str, float]],
        forbidden_turns: list[tuple[str, str, str]] | None = None,
        roundabout_nodes: set[str] | None = None,
    ) -> None:
        self.adj: dict[str, list[tuple[str, float]]] = {}
        self.edge_set: set[tuple[str, str]] = set()
        for u, v, w in directed_edges:
            self.adj.setdefault(u, []).append((v, float(w)))
            self.edge_set.add((u, v))
        self.forbidden_turns: set[tuple[str, str, str]] = set(forbidden_turns or [])
        self.roundabout_nodes: set[str] = set(roundabout_nodes or [])

    @classmethod
    def from_snapshot_json(cls, payload: str) -> "OfflineCarRouter":
        data = json.loads(payload)
        return cls(
            directed_edges=[tuple(e) for e in data["directed_edges"]],
            forbidden_turns=[tuple(t) for t in data.get("forbidden_turns", [])],
            roundabout_nodes=set(data.get("roundabout_nodes", [])),
        )

    def to_snapshot_json(self) -> str:
        edges = [[u, v, w] for u, nbrs in sorted(self.adj.items()) for v, w in nbrs]
        return json.dumps(
            {
                "directed_edges": edges,
                "forbidden_turns": [list(t) for t in sorted(self.forbidden_turns)],
                "roundabout_nodes": sorted(self.roundabout_nodes),
            }
        )

    def route(
        self,
        start: str,
        goal: str,
        cancelled_requests: set[str] | None = None,
        request_id: str = "req-1",
    ) -> RouteEvaluationResult:
        if cancelled_requests and request_id in cancelled_requests:
            return RouteEvaluationResult("CANCELLED", None, None, [])
        if start == goal:
            return RouteEvaluationResult("OK", [start], 0.0, ["ARRIVE"])

        # State: (cost, current_node, prev_node, path)
        pq: list[tuple[float, str, str | None, list[str]]] = [(0.0, start, None, [start])]
        best_cost: dict[tuple[str | None, str], float] = {(None, start): 0.0}

        while pq:
            if cancelled_requests and request_id in cancelled_requests:
                return RouteEvaluationResult("CANCELLED", None, None, [])
            cost, u, prev, path = heapq.heappop(pq)
            if u == goal:
                return RouteEvaluationResult(
                    "OK", path, cost, self._build_maneuvers(path)
                )
            if cost > best_cost.get((prev, u), float("inf")):
                continue
            for v, w in self.adj.get(u, []):
                if prev is not None and (prev, u, v) in self.forbidden_turns:
                    continue
                new_cost = cost + w
                state = (u, v)
                if new_cost < best_cost.get(state, float("inf")):
                    best_cost[state] = new_cost
                    heapq.heappush(pq, (new_cost, v, u, path + [v]))

        return RouteEvaluationResult("NO_ROUTE", None, None, [])

    def verify_legal_path(self, path: list[str]) -> bool:
        if len(path) < 2:
            return len(path) == 1
        for i in range(len(path) - 1):
            if (path[i], path[i + 1]) not in self.edge_set:
                return False
            if i + 2 < len(path) and (path[i], path[i + 1], path[i + 2]) in self.forbidden_turns:
                return False
        return True

    def _build_maneuvers(self, path: list[str]) -> list[str]:
        maneuvers = ["DEPART"]
        for node in path[1:-1]:
            if node in self.roundabout_nodes:
                maneuvers.append(f"ROUNDABOUT_VIA_{node}")
            else:
                maneuvers.append(f"CONTINUE_VIA_{node}")
        maneuvers.append("ARRIVE")
        return maneuvers


def check_candidate_disqualification(
    router: OfflineCarRouter,
    candidate_path: list[str] | None,
    used_network: bool = False,
) -> tuple[bool, str]:
    """Disqualify any candidate that uses network or produces an illegal shortcut."""
    if used_network:
        return False, "Disqualified: network dependency detected"
    if candidate_path is not None and not router.verify_legal_path(candidate_path):
        return False, "Disqualified: illegal shortcut (one-way or forbidden turn violated)"
    return True, "Legal offline candidate"
