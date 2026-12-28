package com.aeronavis.core.fusion.experimental

data class ModelVelocityOutput(
    val windowEndTimeNs: Long,
    val windowHash: Long,
    val deltaSpeedMps: Double,
    val uncertaintyMps: Double,
    val aligned: Boolean
)

data class ExperimentalReplayResult(
    val usedModel: Boolean,
    val inflatedVarianceMps2: Double?,
    val fallbackToBaseline: Boolean,
    val rejectionReason: String? = null
)
