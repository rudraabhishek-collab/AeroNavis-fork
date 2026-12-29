# AeroNavis | System design

## Integration boundary on 29 December 2026

The working tree based on cc1857a remains on HOLD. The downstream descriptions include target architecture. For current evidence see the [remediation register](reports/AERONAVIS_BUG_AND_DEFECT_REGISTER.md) and [test record](reports/AERONAVIS_TEST_AND_ACCURACY_VALIDATION.md).

The app entry offers opt-in history and local notices. Debug preview holds a pinned synthetic pack through search, preview, routing and stop. Release lacks an approved pack reader and provisioning flow. The renderer laboratory is separate. Do not expose the schematic pilot for driving.

The foreground service owns GPS and a dedicated capture looper. The estimator serializes validated updates. Only satellite positions may drive the pilot. Ordered accelerometer and gyro pairs also feed device-frame propagation in isolation with a recent rotation vector and speed/course fix. Vehicle alignment, a live inertial posterior and nonzero outage authorization remain open. Model and voice failure cannot supply a position.

The summary feature shares Kotlin source with Android, avoiding desktop UI dependencies. An application-scoped database uses the bundled SQLite driver and migration 1→2. Save and consent generation checks share a transaction. Only aggregates go into this database. Debug voice is optional and requires a separately configured gateway. See [service integration](../android/TRIP_SERVICE.md).


## Critical path

```mermaid
flowchart TD
    Pack[Verified region snapshot] --> Map[Local vector renderer]
    Pack --> Search[Local name and pin lookup]
    Pack --> Router[Car routing and maneuver engine]
    Search --> Router
    Sensors[Timestamped IMU] --> Align[Alignment and health checks]
    Align --> Filter[Error-state filter]
    Fix[GNSS fixes and status] --> Gate[Freshness and innovation checks]
    Gate --> Filter
    Filter --> Match[Road candidates and uncertainty]
    Router --> Match
    Match --> Policy[Guidance decision]
    Policy --> UI[Compose navigation view]
    Map --> UI
    Policy --> Summary[Local summary]
```

The foreground service owns the trip. A single ordered estimator processes time-critical events outside the UI thread. The UI observes latest state via StateFlow. Conflate display updates only. Flag sensor queue overflow as a gap. Cancel superseded route jobs and reject results for obsolete trip, request or pack versions. Keep rendering, routing and storage workers separate. No remote dependency belongs in this graph.

## Fix state and guidance state

| State | Entry evidence | Permitted response |
|---|---|---|
| WAITING | No trusted anchor, reboot or invalid state | Plan manually. Require a fresh consistent fix sequence to start. |
| GOOD | Timely consistent fixes with acceptable residuals and accuracy | Fuse accepted observations. Guide on a supported road hypothesis. |
| DEGRADED | Poor quality, stale interval beginning or rejected innovation | Reject outliers, downweight usable weak observations and widen bounds. |
| OUTAGE | No usable fix within the tested freshness window | Propagate only while alignment, time, uncertainty and sensor health pass. |
| RECOVERY | Fresh fixes return after degradation or outage | Check a sequence against motion and independent quality indicators. Fall back on renewed loss. |

Use fix age since last accepted observation even if callbacks continue. Start experiments at a 1 Hz expected fix cadence with a three-second outage timer and three consistent recovery fixes. Tune by device and freeze before test. Allow direct loss from GOOD. Satellite count and signal strength alone cannot establish accuracy. A stuck gate after prolonged drift needs a separate check of mutually consistent high-quality fixes, followed by explicit reinitialization and route review. Never move the estimator gradually along an invented path.

Score plausible road segments by distance with pose and map uncertainty, heading when observable, connectivity, turn restrictions and feasible travel since the previous epoch. Include an unmatched candidate. Do not feed a display snap back into the filter. Test parallel carriageways, stacked roads and missing links. Preserve multiple candidates until evidence separates them.

Guidance can be **active**, **estimated** or **paused** independently of connectivity. During estimation issue only maneuvers shared by all credible hypotheses with compatible timing. Pause if the position interval crosses the decision point, candidates disagree, sensors fail or the tested horizon expires. Disable automatic rerouting until a reliable sequence confirms departure. With no validated horizon the default is immediate pause on loss of trustworthy position.

## Optional Google 3D satellite view

The proposed experience is a parked destination preview. Start with a standalone feasibility evaluation of Maps 3D SDK for Android. Explicitly select SATELLITE for imagery or HYBRID for labels. Verify photorealistic coverage at actual launch destinations, Play services, compatible graphics, billing, SDK maturity and cost per preview. A tilted flat satellite layer does not demonstrate 3D coverage.

Google's general terms restrict caching, similar navigation products and use with or near non-Google maps. A separate tab alone does not establish permission. Require a documented determination covering the exact application, geography, agreement and data flows before any integration. Keep the feature disabled if unresolved. Assess an independently licensed imagery source for offline use only with explicit redistribution rights and a storage budget.

If permitted, open only on explicit request outside active guidance. Disclose provider requests before loading. Preserve attribution. Never transfer Google content into offline packs, search, training or routing. No background prefetch. On network loss, unsupported hardware, missing coverage, quota error or proposed eight-second timeout, release the view and offer Return to plan. Restore local state without sharing Google-derived content. See [source notes](RESEARCH_FEASIBILITY_RISKS.md).
