package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.NotificationManager
import android.os.Build
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TripServiceDeviceTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            add(ACCESS_COARSE_LOCATION)
            add(ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<MainActivity>()

    private fun tap(label: Int) {
        ui.onNodeWithText(ui.activity.getString(label)).performScrollTo().performClick()
    }

    @Test
    fun recreateThenStopUsingPublishedNotification() {
        val manager = requireNotNull(ui.activity.getSystemService(NotificationManager::class.java))
        fun notices() = manager.activeNotifications.filter { it.notification.channelId == TRIP_CHANNEL }
        assertEquals(Access.READY, ui.activity.locationAccess())
        assertEquals(Phase.BROWSE, trips.state.value.phase)
        tap(R.string.preview)
        tap(R.string.start)
        tap(R.string.confirm)
        try {
            ui.waitUntil(15_000) { trips.state.value.phase == Phase.ACTIVE && notices().size == 1 }
            val id = requireNotNull(trips.state.value.id)
            ui.activityRule.scenario.recreate()
            ui.waitForIdle()
            assertEquals(id, trips.state.value.id)
            val action = notices().single().notification.actions.single()
            assertEquals(ui.activity.getString(R.string.stop), action.title.toString())
            action.actionIntent.send()
            ui.waitUntil(10_000) { trips.state.value.phase == Phase.BROWSE && notices().isEmpty() }
        } finally {
            ui.runOnIdle { trips.state.value.id?.let { trips.stop(it) } }
        }
    }
}
