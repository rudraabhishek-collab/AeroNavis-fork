package org.aeronavis.app

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Disabled in the manifest until the trip lifecycle is implemented in #11. */
class TripService : Service() {
    override fun onBind(intent: Intent): IBinder? = null
}
