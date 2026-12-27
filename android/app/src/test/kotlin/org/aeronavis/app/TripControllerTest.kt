package org.aeronavis.app

import org.junit.Assert.*
import org.junit.Test

class TripControllerTest {
    private val controller = TripController()
    private val state get() = controller.state.value
    private var released = 0

    private fun start(): String {
        controller.preview()
        val id = requireNotNull(controller.start(Access.READY, visible = true))
        assertTrue(controller.attach(id) { released++ })
        return id
    }

    @Test
    fun noStartWithoutVisiblePreviewAndPreciseAccess() {
        assertNull(controller.start(Access.READY, true))
        controller.preview()
        for (access in listOf(Access.DENIED, Access.APPROXIMATE, Access.DISABLED)) {
            assertNull(controller.start(access, true))
            assertEquals(Phase.PREVIEW, state.phase)
        }
        assertNull(controller.start(Access.READY, false))
        assertEquals(Phase.PREVIEW, state.phase)
        assertNotNull(controller.start(Access.READY, true))
    }

    @Test
    fun duplicateStartRotationAndScreenOffDoNotReplaceTheOwner() {
        controller.preview()
        val id = requireNotNull(controller.start(Access.READY, true))
        assertNull(controller.start(Access.READY, true))
        assertTrue(controller.attach(id) { released++ })
        assertFalse(controller.attach(id) { fail("duplicate registration") })
        assertNull(controller.start(Access.READY, true))
        // No UI observer is needed for service callbacks. Reattachment reads current state.
        controller.onFix(id, Access.READY)
        assertTrue(controller.state.value.receivedFix)
        assertEquals(id, state.id)
        assertEquals(0, released)
        controller.stop(id)
        controller.stop(id)
        controller.onFix(id, Access.READY)
        assertEquals(TripState(), state)
        assertEquals(1, released)
    }

    @Test
    fun revokeDuringOutageOrCallbackReleasesOnceAndRejectsLateFixes() {
        for (access in listOf(Access.DENIED, Access.APPROXIMATE, Access.DISABLED)) {
            val id = start()
            val before = released
            if (access == Access.APPROXIMATE) controller.onFix(id, access)
            else assertFalse(controller.checkAccess(id, access))
            controller.onFix(id, Access.READY)
            controller.stop(id)
            assertEquals(before + 1, released)
            assertEquals(TripState(Phase.PREVIEW, failed = true), state)
        }
    }

    @Test
    fun staleNotificationAndOldCallbacksCannotAffectReplacementTrip() {
        val old = start()
        controller.stop(old)
        val current = start()
        assertNotEquals(old, current)
        controller.stop(old)
        controller.onFix(old, Access.READY)
        controller.checkAccess(old, Access.DENIED)
        assertEquals(TripState(Phase.ACTIVE, current), state)
        assertEquals(1, released)
    }

    @Test
    fun failedLaunchOrCancelledStartCannotAttachLater() {
        controller.preview()
        val id = requireNotNull(controller.start(Access.READY, true))
        controller.stop(id, failed = true)
        assertFalse(controller.attach(id) { fail() })
        assertEquals(Phase.PREVIEW, state.phase)
        val retry = requireNotNull(controller.start(Access.READY, true))
        controller.stop(retry)
        assertFalse(controller.attach(retry) { fail() })
        assertEquals(TripState(), state)
    }

    @Test
    fun processLossNeverReplaysStart() {
        val id = start()
        val fresh = TripController()
        assertFalse(fresh.attach(id) { fail() })
        assertEquals(TripState(), fresh.state.value)
    }
}
