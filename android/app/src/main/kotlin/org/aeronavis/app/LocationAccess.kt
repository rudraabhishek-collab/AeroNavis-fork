package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.LocationManager

internal const val TRIP_CHANNEL = "trip"

internal fun Context.locationAccess(): Access {
    if (checkSelfPermission(ACCESS_FINE_LOCATION) != PERMISSION_GRANTED) {
        return if (checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED) {
            Access.APPROXIMATE
        } else Access.DENIED
    }
    val manager = getSystemService(LocationManager::class.java) ?: return Access.DISABLED
    return if (manager.isLocationEnabled && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        Access.READY
    } else Access.DISABLED
}

internal fun Context.notificationsVisible(): Boolean {
    val manager = getSystemService(NotificationManager::class.java) ?: return false
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(TRIP_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}
