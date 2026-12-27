package org.aeronavis.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

class ManifestTest {
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/AndroidManifest.xml"))

    @Test
    fun tripServiceIsPrivateAndAvailableForExplicitStart() {
        val services = manifest.getElementsByTagName("service")
        val trip = (0 until services.length)
            .map { services.item(it) as Element }
            .single { it.getAttribute("android:name") == ".TripService" }

        assertEquals("false", trip.getAttribute("android:exported"))
        assertFalse(trip.getAttribute("android:enabled") == "false")
        assertEquals("location", trip.getAttribute("android:foregroundServiceType"))
    }

    @Test
    fun shellRequestsOnlyForegroundTrackingAndNotifications() {
        val permissions = manifest.getElementsByTagName("uses-permission")
        val names = (0 until permissions.length)
            .map { (permissions.item(it) as Element).getAttribute("android:name") }
        assertEquals(
            setOf(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_LOCATION",
                "android.permission.POST_NOTIFICATIONS",
            ),
            names.toSet(),
        )
    }
}
