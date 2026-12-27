package org.aeronavis.app

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class Access { DENIED, APPROXIMATE, DISABLED, READY }
internal enum class Phase { BROWSE, PREVIEW, STARTING, ACTIVE }

internal data class TripState(
    val phase: Phase = Phase.BROWSE,
    val id: String? = null,
    val failed: Boolean = false,
    val receivedFix: Boolean = false,
)

// Activity events, service commands and location callbacks all run on the main thread.
// A fresh process always starts in Browse. Nothing replays a Start command.
internal class TripController {
    private val mutable = MutableStateFlow(TripState())
    val state = mutable.asStateFlow()
    private var release: (() -> Unit)? = null

    fun preview() {
        if (state.value.phase == Phase.BROWSE) mutable.value = TripState(Phase.PREVIEW)
    }

    fun start(access: Access, visible: Boolean): String? {
        if (!visible || access != Access.READY || state.value.phase != Phase.PREVIEW) return null
        val id = UUID.randomUUID().toString()
        mutable.value = TripState(Phase.STARTING, id)
        return id
    }

    fun attach(id: String, cleanup: () -> Unit): Boolean {
        val current = state.value
        if (current.id != id || current.phase != Phase.STARTING) return false
        release = cleanup
        mutable.value = current.copy(phase = Phase.ACTIVE)
        return true
    }

    fun checkAccess(id: String, access: Access): Boolean {
        if (state.value.id != id) return false
        if (access == Access.READY) return true
        stop(id, failed = true)
        return false
    }

    fun onFix(id: String, access: Access) {
        if (checkAccess(id, access) && state.value.phase == Phase.ACTIVE) {
            mutable.value = state.value.copy(receivedFix = true)
        }
    }

    fun stop(id: String, failed: Boolean = false) {
        if (state.value.id != id) return
        val cleanup = release
        release = null
        mutable.value = if (failed) TripState(Phase.PREVIEW, failed = true) else TripState()
        cleanup?.invoke()
    }
}

internal val trips = TripController()
