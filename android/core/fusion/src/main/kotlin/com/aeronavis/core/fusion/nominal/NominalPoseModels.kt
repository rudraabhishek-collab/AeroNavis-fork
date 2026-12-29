package com.aeronavis.core.fusion.nominal

data class EnuOrigin(
    val latDeg: Double,
    val lonDeg: Double,
    val altM: Double
)

data class NominalState(
    val timestampNs: Long,
    val origin: EnuOrigin,
    val positionEnu: DoubleArray,
    val velocityEnu: DoubleArray,
    val quaternionWxyz: DoubleArray, // Hamilton [w, x, y, z], body-to-ENU
    val accelBiasMps2: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
    val gyroBiasRadPerSec: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
    val lastGnssNs: Long? = null
)
