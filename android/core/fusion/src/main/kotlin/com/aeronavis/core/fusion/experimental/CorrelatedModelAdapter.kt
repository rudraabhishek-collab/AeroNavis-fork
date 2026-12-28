package com.aeronavis.core.fusion.experimental

/**
 * Experimental replay adapter for correlated ML velocity assistance.
 * Deduplicates repeated identical windows, inflates variance for overlapping
 * windows, and falls back identically to baseline when model output is absent.
 */
class CorrelatedModelAdapter(
    private val maxAgeNs: Long = 500_000_000L, // 500 ms
    private val overlapInflationFactor: Double = 2.5
) {
    private var lastWindowHash: Long? = null
    private var lastWindowEndNs: Long? = null

    fun evaluate(
        nowNs: Long,
        output: ModelVelocityOutput?
    ): ExperimentalReplayResult {
        if (output == null) {
            return ExperimentalReplayResult(
                usedModel = false,
                inflatedVarianceMps2 = null,
                fallbackToBaseline = true,
                rejectionReason = "MODEL_ABSENT"
            )
        }

        if (!output.aligned) {
            return ExperimentalReplayResult(
                usedModel = false,
                inflatedVarianceMps2 = null,
                fallbackToBaseline = true,
                rejectionReason = "UNALIGNED_MODEL"
            )
        }

        if (nowNs - output.windowEndTimeNs > maxAgeNs) {
            return ExperimentalReplayResult(
                usedModel = false,
                inflatedVarianceMps2 = null,
                fallbackToBaseline = true,
                rejectionReason = "STALE_PREDICTION"
            )
        }

        if (!output.uncertaintyMps.isFinite() || output.uncertaintyMps <= 0.0 || !output.deltaSpeedMps.isFinite()) {
            return ExperimentalReplayResult(
                usedModel = false,
                inflatedVarianceMps2 = null,
                fallbackToBaseline = true,
                rejectionReason = "INVALID_RANGE"
            )
        }

        if (output.windowHash == lastWindowHash || output.windowEndTimeNs == lastWindowEndNs) {
            return ExperimentalReplayResult(
                usedModel = false,
                inflatedVarianceMps2 = null,
                fallbackToBaseline = true,
                rejectionReason = "DUPLICATE_CORRELATED_WINDOW"
            )
        }

        lastWindowHash = output.windowHash
        lastWindowEndNs = output.windowEndTimeNs

        val baseVar = output.uncertaintyMps * output.uncertaintyMps
        return ExperimentalReplayResult(
            usedModel = true,
            inflatedVarianceMps2 = baseVar * overlapInflationFactor,
            fallbackToBaseline = false,
            rejectionReason = null
        )
    }
}
