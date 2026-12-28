package org.aeronavis.app

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import org.aeronavis.app.trip.coordinator.Journey
import org.aeronavis.driving.DrivingScreen

/** Shared by preview and notification re-entry. The service alone owns the trip. */
@Composable
internal fun ActiveDrive(journey: StateFlow<Journey>) {
    val live by journey.collectAsState()
    val now by produceState(SystemClock.elapsedRealtimeNanos(), live.lastReliableNs) {
        while (true) {
            val time = SystemClock.elapsedRealtimeNanos()
            value = time
            val age = (time - (live.lastReliableNs ?: time)).coerceAtLeast(0L)
            delay(1000L - (age / 1_000_000L) % 1000L)
        }
    }
    val view = live.drivingView(maxOf(now, SystemClock.elapsedRealtimeNanos()))
    DrivingScreen(view) { trips.stop(live.tripId) }
}
