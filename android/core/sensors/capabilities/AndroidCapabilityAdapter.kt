package com.aeronavis.core.sensors.capabilities

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock

/**
 * Queries hardware availability without requesting new runtime permissions.
 */
class AndroidCapabilityAdapter(private val context: Context) {

    fun queryCapabilities(
        latestGnssStatus: GnssStatus? = null,
        gnssStatusTimeNs: Long? = null
    ): DeviceCapabilities {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        val accel = if (sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
            SignalAvailability.OBSERVED
        } else {
            SignalAvailability.UNAVAILABLE
        }

        val gyro = if (sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
            SignalAvailability.OBSERVED
        } else {
            SignalAvailability.UNAVAILABLE
        }

        val pressure = if (sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null) {
            SignalAvailability.OBSERVED
        } else {
            SignalAvailability.UNAVAILABLE
        }

        val gnss = when {
            locationManager == null -> SignalAvailability.UNKNOWN
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> SignalAvailability.OBSERVED
            else -> SignalAvailability.UNAVAILABLE
        }

        val rawGnss = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            SignalAvailability.OBSERVED
        } else {
            SignalAvailability.UNKNOWN
        }

        val irnss = extractIrnss(latestGnssStatus, gnssStatusTimeNs)

        return CapabilityEvaluator.evaluate(
            accelerometer = accel,
            gyroscope = gyro,
            pressure = pressure,
            gnssProvider = gnss,
            rawGnssMeasurements = rawGnss,
            irnss = irnss,
            measurementTimeNs = SystemClock.elapsedRealtimeNanos()
        )
    }

    private fun extractIrnss(status: GnssStatus?, timeNs: Long?): IrnssObservation {
        if (status == null || timeNs == null) {
            return IrnssObservation(status = SignalAvailability.UNKNOWN)
        }
        var observed = 0
        var usedInFix = 0
        for (i in 0 until status.satelliteCount) {
            if (status.getConstellationType(i) == GnssStatus.CONSTELLATION_IRNSS) {
                observed++
                if (status.usedInFix(i)) {
                    usedInFix++
                }
            }
        }
        return IrnssObservation(
            status = SignalAvailability.OBSERVED,
            observedCount = observed,
            usedInFixCount = usedInFix,
            measurementTimeNs = timeNs
        )
    }
}
