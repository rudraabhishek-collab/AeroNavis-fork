import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.navigation.matching.RoadSegmentCandidate
import com.aeronavis.core.voice.*
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.aeronavis.app.trip.coordinator.*
import org.aeronavis.driving.*
import org.aeronavis.storage.history.*
import org.aeronavis.summary.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import kotlin.coroutines.ContinuationInterceptor

// Only synthetic data. Never emit identifier, payload, log text or exception details.
class PrivacyAudit {
    private class Memory : HistoryDao {
        var prefs: PrivacyPreferencesEntity? = null
        val rows = mutableListOf<NavigationSessionEntity>()
        var beforeInsert: () -> Unit = {}
        override suspend fun insertSession(session: NavigationSessionEntity) {
            beforeInsert()
            rows.add(session)
        }
        override suspend fun listActiveSessions(nowUtcMs: Long) = rows.filter { it.expiresAtUtcMs > nowUtcMs }
        override suspend fun deleteSession(sessionId: String) = rows.count { it.sessionId == sessionId }
            .also { rows.removeAll { row -> row.sessionId == sessionId } }
        override suspend fun deleteAllSessions() = rows.size.also { rows.clear() }
        override suspend fun purgeExpired(nowUtcMs: Long): Int {
            val count = rows.size
            rows.removeAll { it.expiresAtUtcMs <= nowUtcMs }
            return count - rows.size
        }
        override suspend fun getPreferences() = prefs
        override suspend fun upsertPreferences(prefs: PrivacyPreferencesEntity) { this.prefs = prefs }
    }

    private val metrics = TripStopMetrics(4000, 4_000_000_000, 100.0, 0.0, 0, 0, null, "STOP")

    @Test fun isolatedTrips() = runBlocking {
        val evidence = File("build/privacy.csv")
        evidence.writeText("history,voice,rowsBeforeClear,requests,markerInHttp,markerInConsole,rowsAfterClear\n")
        for (history in listOf(false, true)) for (voice in listOf(false, true)) {
            val dao = Memory()
            val repo = TripHistoryRepository(dao)
            assertFalse(repo.getPreferences().historyEnabled)
            if (history) repo.setHistoryEnabled(true)
            val capture = repo.beginTrip("CAR", 0, 0)
            val marker = capture.sessionId
            val saved: Int
            val output = ByteArrayOutputStream()
            val out = System.out
            val err = System.err
            val requests = mutableListOf<String>()
            val released = CompletableDeferred<Unit>()
            try {
                System.setOut(PrintStream(output))
                System.setErr(PrintStream(output))
                val client = OkHttpClient.Builder().addInterceptor { chain ->
                    val req = chain.request()
                    val buffer = Buffer()
                    req.body!!.writeTo(buffer)
                    val body = buffer.readUtf8()
                    requests.add(req.url.toString() + req.headers + body)
                    val payload = JsonParser.parseString(body).asJsonObject
                    check(payload.keySet() == setOf("text","source_language_code","target_language_code"))
                    check(payload["text"].asString == "Turn right")
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                        .body("""{"original_text":"Turn right","translated_text":"दाएँ मुड़ें"}""".toResponseBody()).build()
                }.build()
                val translator = MayuraTranslator("https://proxy.invalid", client)
                val config = TripTranslation(VoiceNavigationCoordinator(null, translator = translator),
                    VoiceLanguage.HI_IN) { true }
                val map = LocalDiagram(mapOf("A" to GroundPoint(0.0, 0.0), "B" to GroundPoint(100.0, 0.0)),
                    listOf("A" to "B"), "Synthetic")
                val pack = PackId("fixture", "1", "synthetic")
                val plan = LivePlan(pack, 1, "B", EnuOrigin(0.0,0.0,0.0), map,
                    accepts = LocalCarRouter(map.nodes.keys, listOf(GraphEdge("A", "B", 100.0)))::accepts,
                    candidates = { listOf(RoadSegmentCandidate("A", 0.0, 0.0, true, true)) },
                    calculate = { ticket ->
                        Reply(pack, RouteResult(marker, ticket.request.requestId, pack.version, RouteStatus.SUCCESS,
                            listOf(Maneuver("Turn right", 100.0, "A", "B")), 100.0, listOf("A", "B")))
                    }, healthy = { true }, translation = config.takeIf { voice }, release = { released.complete(Unit) })
                var now = 0L
                val trip = TripCoordinator(marker, plan, coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
                    { now }, { true })
                try {
                    repeat(3) {
                        now += 1_000_000_000L
                        trip.location(now, 0.0, 0.0, 4.0)
                    }
                    withTimeout(5000) {
                        trip.state.first { it.stage == Stage.GUIDING && (!voice || it.translation != null) }
                    }
                } finally {
                    trip.stop {}
                    withTimeout(5000) { released.await() }
                }
                val completion = SummaryController.open(repo, clockUtcMs = { 4000L }).completeTrip(capture, metrics)
                assertTrue(completion.tripStopped)
                saved = dao.rows.size
                assertEquals(if (history) 1 else 0, saved)
                assertTrue(dao.rows.all { it.sessionId == marker })
                assertEquals(if (voice) 1 else 0, requests.size)
                assertFalse(requests.any { marker in it })
                repo.setHistoryEnabled(false)
                assertTrue(dao.rows.isEmpty())
            } finally {
                System.setOut(out)
                System.setErr(err)
            }
            assertFalse(marker in output.toString("UTF-8"))
            evidence.appendText("$history,$voice,$saved,${requests.size},false,false,${dao.rows.size}\n")
        }
    }

    @Test fun saveFailureDoesNotBlockStop() = kotlinx.coroutines.runBlocking {
        val dao = Memory()
        val repo = TripHistoryRepository(dao)
        repo.setHistoryEnabled(true)
        dao.beforeInsert = { throw IOException("Synthetic storage failure") }
        val result = SummaryController.open(repo).completeTrip(repo.beginTrip("CAR",0,0), metrics)
        assertTrue(result.tripStopped && result.saveStatus is SaveStatusUi.Failed && dao.rows.isEmpty())
    }
}
