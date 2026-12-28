package org.aeronavis.app.trip.coordinator

import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.navigation.guidance.*
import com.aeronavis.core.navigation.matching.*
import com.aeronavis.core.navigation.quality.QualityConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aeronavis.app.trip.estimator.*
import org.aeronavis.driving.*
import com.aeronavis.core.voice.VoiceLanguage
import com.aeronavis.core.voice.VoiceNavigationCoordinator
import com.aeronavis.core.voice.TranslationResult
import kotlin.math.cos

internal data class PackId(val region: String, val version: String, val digest: String)
internal enum class Stage { ACQUIRING, ROUTING, GUIDING, PAUSED, REROUTING, ARRIVED, STOPPED }
internal enum class Pause { WEAK, POSITION, AMBIGUOUS, OFF_ROUTE, NO_ROUTE, REGION }

internal data class Journey(
    val tripId: String,
    val pack: PackId,
    val stage: Stage = Stage.ACQUIRING,
    val pending: Long? = null,
    val route: RouteResult? = null,
    val instruction: String? = null,
    val translation: TranslationResult? = null,
    val reason: Pause? = null,
    val diagram: LocalDiagram,
    val lastFix: ReliableFix? = null,
    val nextDistanceM: Double? = null
) {
    val lastReliableNs get() = lastFix?.atNs

    fun drivingView(nowNs: Long): DrivingView {
        val condition = when (stage) {
            Stage.ACQUIRING -> Condition.WAITING
            Stage.ROUTING -> Condition.ROUTING
            Stage.GUIDING -> Condition.GOOD
            Stage.REROUTING -> Condition.REROUTING
            Stage.ARRIVED -> Condition.ARRIVED
            Stage.STOPPED -> Condition.STOPPED
            Stage.PAUSED -> when (reason) {
                Pause.WEAK -> Condition.WEAK
                Pause.AMBIGUOUS -> Condition.FORK
                Pause.OFF_ROUTE -> Condition.OFF_ROUTE
                Pause.NO_ROUTE -> Condition.NO_ROUTE
                Pause.REGION -> Condition.REGION
                Pause.POSITION, null -> Condition.LOST
            }
        }
        return DriveFrame(condition, diagram, route?.geometryNodes.orEmpty(), lastFix,
            translation?.translatedText ?: instruction, nextDistanceM).present(nowNs, QualityConfig().outageTimeoutNs)
    }
}

internal enum class Purpose { LIVE_START, REROUTE }
internal data class Ticket(val pack: PackId, val request: RouteRequest, val poseNs: Long, val purpose: Purpose)
internal data class Reply(val pack: PackId, val route: RouteResult)

internal class TripTranslation(
    val coordinator: VoiceNavigationCoordinator,
    val language: VoiceLanguage,
    private val online: () -> Boolean
) {
    fun isOnline() = try {
        online()
    } catch (_: RuntimeException) {
        false
    }
}

/** Acquired at explicit Start. The service holds this snapshot until all workers exit. */
internal data class LivePlan(
    val pack: PackId,
    val previewId: Long,
    val destination: String,
    val origin: EnuOrigin,
    val diagram: LocalDiagram,
    val candidates: (PublishedPose) -> List<RoadSegmentCandidate>,
    val calculate: suspend (Ticket) -> Reply,
    val healthy: () -> Boolean,
    val translation: TripTranslation? = null,
    val release: suspend () -> Unit
)

/** Called on the service control dispatcher. Only local route computation runs on a worker. */
internal class TripCoordinator(
    private val id: String,
    private val plan: LivePlan,
    private val control: CoroutineDispatcher,
    private val now: () -> Long,
    private val authorized: () -> Boolean,
    private val worker: CoroutineDispatcher = Dispatchers.Default
) {
    private val workers = SupervisorJob()
    private val scope = CoroutineScope(workers + control)
    private val mutable = MutableStateFlow(Journey(id, plan.pack, diagram = plan.diagram))
    val state = mutable.asStateFlow()
    private val quality = QualityConfig()
    private val policy = GuidancePolicyEngine()
    private val scorer = RoadHypothesisScorer()
    private var estimator: TripEstimatorOwner? = null
    private var sequence = plan.previewId
    private var pending: Ticket? = null
    private var work: Job? = null
    private var translating: Job? = null
    private var cue: Cue? = null
    private data class Cue(val request: Long, val index: Int, val text: String)
    private val startedAt = now()
    private var lastObservation = -1L
    private var road: String? = null
    private var consecutive = 0
    private var failedOrigin: String? = null
    private var progress = 0
    private var stopped = false

    private fun fresh(time: Long) = time >= 0 && now() - time in 0 until quality.outageTimeoutNs

    fun location(time: Long, latitude: Double, longitude: Double, accuracy: Double) {
        if (stopped || mutable.value.stage == Stage.ARRIVED || time <= lastObservation) return
        if (!authorized() || time < startedAt || !fresh(time) || latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
            !accuracy.isFinite() || accuracy <= 0
        ) return pause(Pause.POSITION)
        if (accuracy > quality.maxGoodAccuracyM) {
            return pause(if (mutable.value.lastFix == null) Pause.POSITION else Pause.WEAK)
        }
        if (!plan.healthy()) return pause(Pause.REGION)
        if (lastObservation >= 0 && time - lastObservation >= quality.outageTimeoutNs) pause(Pause.POSITION)
        lastObservation = time
        val owner = estimator ?: TripEstimatorOwner(id, plan.origin).also {
            // GPS-only service: never infer a mounted IMU or authorize dead reckoning.
            it.processEvent(EstimatorEvent.MountStatus(id, id, time, yawResolved = false, mountStable = false))
            estimator = it
        }
        val position = localPosition(plan.origin, latitude, longitude)
        val candidate = GnssCandidate(time, position, accuracy)
        val accepted = owner.counters.acceptedGnss
        val pose = owner.processEvent(EstimatorEvent.GnssFix(id, id, time, candidate))
        val radius = pose.horizontalBoundM
        if (pose.sessionId != id || pose.timestampNs != time || !pose.authorizesExactManeuver ||
            owner.counters.acceptedGnss == accepted || radius == null || !radius.isFinite()
        ) return pause(Pause.POSITION)
        val match = scorer.score(plan.candidates(pose), radius)
        val node = match.hypotheses.singleOrNull()?.segmentId
        if (match.isAmbiguous || node == null) return pause(Pause.AMBIGUOUS)
        if (node != road) {
            if (pending != null) pause(Pause.POSITION)
            consecutive = 0
            road = node
        }
        consecutive++
        val xy = pose.positionEnu ?: return pause(Pause.POSITION)
        val current = mutable.value.copy(lastFix = ReliableFix(GroundPoint(xy[0], xy[1]), time))
        val route = current.route
        if (pending != null || route == null) {
            mutable.value = current
            if (pending != null) return
            if (current.reason == Pause.NO_ROUTE && node == failedOrigin) return
            if (consecutive >= quality.recoveryRequiredFixes) dispatch(node, time, Purpose.LIVE_START)
            return
        }
        val index = route.geometryNodes.indexOf(node)
        if (index < progress) {
            // No old cue may survive even the first suspected departure.
            cancelTranslation()
            mutable.value = current.copy(stage = Stage.PAUSED, reason = Pause.OFF_ROUTE,
                instruction = null, translation = null, nextDistanceM = null)
            if (policy.permitsReroute(true, consecutive)) dispatch(node, time, Purpose.REROUTE)
            return
        }
        if (current.stage == Stage.PAUSED && consecutive < quality.recoveryRequiredFixes) {
            mutable.value = current
            return
        }
        guide(route, index, current)
    }

    private fun guide(route: RouteResult, index: Int, current: Journey = mutable.value) {
        progress = index
        val instruction = route.maneuvers.getOrNull(index)?.instruction
        // The fixture only supplies satellite fixes. No mounted sensor contributes to this cue.
        val decision = policy.evaluate(GuidancePolicyInput(
            fixReliable = true, sensorTimingValid = true, mountValid = true,
            candidateManeuvers = listOfNotNull(instruction), networkAvailable = false
        ))
        val arrived = index == route.geometryNodes.lastIndex
        val next = decision.instructionToShow?.takeIf { !arrived && decision.mode == GuidanceMode.ACTIVE }
            ?.let { Cue(route.requestId, index, it) }
        if (next != cue) cancelTranslation()
        mutable.value = current.copy(
            translation = current.translation.takeIf { next != null && next == cue },
            nextDistanceM = route.maneuvers.getOrNull(index)?.distanceM,
            stage = when {
                arrived -> Stage.ARRIVED
                decision.mode == GuidanceMode.ACTIVE -> Stage.GUIDING
                else -> Stage.PAUSED
            },
            route = route, instruction = next?.text, pending = null, reason = null
        )
        refreshTranslation()
    }

    private fun cancelTranslation() {
        cue = null
        translating?.cancel()
        translating = null
    }

    // English is already visible. Only replace the current policy-approved cue.
    private fun refreshTranslation() {
        val config = plan.translation ?: return
        val live = mutable.value
        if (live.stage != Stage.GUIDING) return
        val next = Cue(live.route?.requestId ?: return, progress, live.instruction ?: return)
        if (!config.isOnline()) {
            cancelTranslation()
            if (live.translation != null) mutable.value = live.copy(translation = null)
            return
        }
        if (cue == next) return
        cue = next
        translating = scope.launch {
            val result = runInterruptible(Dispatchers.IO) {
                config.coordinator.translateInstruction(next.text, config.language, isOnline = true)
            }
            val current = mutable.value
            if (result.usedFallback || stopped || cue != next || current.stage != Stage.GUIDING ||
                current.route?.requestId != next.request || current.instruction != next.text ||
                !authorized() || !fresh(lastObservation) || !plan.healthy() || !config.isOnline()) return@launch
            mutable.value = current.copy(translation = result)
        }
    }

    private fun dispatch(node: String, time: Long, purpose: Purpose) {
        val ticket = Ticket(plan.pack, RouteRequest(id, ++sequence, plan.pack.version, node, plan.destination), time, purpose)
        failedOrigin = null
        pending = ticket
        mutable.value = mutable.value.copy(stage = if (purpose == Purpose.REROUTE) Stage.REROUTING else Stage.ROUTING,
            pending = sequence, reason = null, instruction = null, nextDistanceM = null)
        work = scope.launch {
            val result = try {
                withContext(worker) { plan.calculate(ticket) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            complete(ticket, result)
        }
    }

    internal fun complete(ticket: Ticket, reply: Reply?) {
        val request = ticket.request
        if (stopped || ticket != pending || mutable.value.pending != request.requestId) return
        val route = reply?.route
        if (reply != null && (reply.pack != plan.pack || route?.tripId != id ||
                route.requestId != request.requestId || route.regionVersion != plan.pack.version)) return
        pending = null
        work = null
        if (!authorized() || !fresh(lastObservation) || !fresh(ticket.poseNs) || road != request.startNode)
            return pause(Pause.POSITION)
        if (!plan.healthy()) return pause(Pause.REGION)
        if (route == null || route.status != RouteStatus.SUCCESS ||
            route.geometryNodes.firstOrNull() != road || route.geometryNodes.lastOrNull() != plan.destination ||
            route.maneuvers.size != route.geometryNodes.size - 1 ||
            !route.totalDistanceM.isFinite() || route.totalDistanceM < 0 ||
            route.maneuvers.withIndex().any { (i, step) ->
                step.fromNode != route.geometryNodes[i] || step.toNode != route.geometryNodes[i + 1] ||
                    !step.distanceM.isFinite() || step.distanceM < 0 || step.instruction.isBlank()
            }
        ) {
            failedOrigin = request.startNode
            return pause(Pause.NO_ROUTE)
        }
        guide(route, 0)
    }

    fun tick() {
        if (stopped || mutable.value.stage == Stage.ARRIVED) return
        if (!plan.healthy()) return pause(Pause.REGION)
        if (!authorized() || lastObservation >= 0 && !fresh(lastObservation) ||
            pending?.let { !fresh(it.poseNs) } == true) return pause(Pause.POSITION)
        refreshTranslation()
    }

    private fun cancelPending() {
        pending = null
        work?.cancel()
        work = null
    }

    private fun pause(reason: Pause) {
        cancelTranslation()
        cancelPending()
        consecutive = 0
        road = null
        mutable.value = mutable.value.copy(
            stage = Stage.PAUSED, pending = null, instruction = null, translation = null, nextDistanceM = null,
            route = if (reason == Pause.NO_ROUTE || reason == Pause.REGION) null else mutable.value.route,
            reason = reason)
    }

    fun stop(detach: () -> Unit) {
        if (stopped) return
        stopped = true
        mutable.value = Journey(id, plan.pack, Stage.STOPPED, diagram = plan.diagram)
        cancelPending()
        cancelTranslation()
        workers.cancel()
        estimator = null
        try { detach() } finally {
            CoroutineScope(Dispatchers.IO).launch {
                workers.join()
                plan.release()
            }
        }
    }
}

/** Small-area tangent plane for the synthetic pilot. */
internal fun localPosition(origin: EnuOrigin, lat: Double, lon: Double) = doubleArrayOf(
    Math.toRadians(lon - origin.lonDeg) * 6378137.0 * cos(Math.toRadians(origin.latDeg)),
    Math.toRadians(lat - origin.latDeg) * 6378137.0
)
