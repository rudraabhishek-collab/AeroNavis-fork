package org.aeronavis.app.motion.adapter

import kotlin.math.roundToInt

data class VehicleImuSample(
    val measurementTimeNs: Long,
    val bootEpoch: String,
    val accelMps2: FloatArray,
    val gyroRads: FloatArray
)

data class QuantizationSpec(
    val scale: Double,
    val zeroPoint: Int
) {
    init {
        require(scale.isFinite() && scale > 0.0) { "Quantization scale must be > 0" }
        require(zeroPoint in -128..127) { "INT8 zeroPoint must be in [-128, 127]" }
    }

    fun quantizeInt8(value: Double): Byte {
        val q = (value / scale).roundToInt() + zeroPoint
        return q.coerceIn(-128, 127).toByte()
    }

    fun dequantizeInt8(q: Byte): Double = (q.toInt() - zeroPoint) * scale
}

data class MotionAdapterConfig(
    val schemaVersion: String = "1.0.0",
    val preprocessingVersion: String = "1.0.0",
    val normMean: DoubleArray = DoubleArray(6),
    val normStd: DoubleArray = DoubleArray(6) { 1.0 },
    val maxRawGapNs: Long = 25_000_000L,
    val maxResultAgeNs: Long = 150_000_000L
) {
    init {
        require(normMean.size == 6 && normStd.size == 6) { "Expected 6-channel normalization stats" }
        require(normMean.all { it.isFinite() })
        require(normStd.all { it.isFinite() && it > 0.0 }) { "Normalization std must be > 0" }
    }
}

sealed class WindowBuildResult {
    data class ReadyFloat32(
        val windowEndTimeNs: Long,
        val bootEpoch: String,
        val flatValues: FloatArray
    ) : WindowBuildResult()

    data class ReadyInt8(
        val windowEndTimeNs: Long,
        val bootEpoch: String,
        val flatValues: ByteArray
    ) : WindowBuildResult()

    data class Invalid(val reason: String) : WindowBuildResult()
}

data class ExperimentalMotionObservation(
    val windowEndTimeNs: Long,
    val deltaVForwardMps: Double,
    val sigmaMps: Double
)

sealed class AdapterOutputResult {
    data class Accepted(val observation: ExperimentalMotionObservation) : AdapterOutputResult()
    data class Dropped(val reason: String) : AdapterOutputResult()
}

/**
 * Matches Android VEHICLE_FLU 200x6 windows and LiteRT outputs to the frozen
 * Python training contract (docs/contracts/motion/PREPROCESSING_AND_MODEL_CONTRACT.md).
 */
class MotionWindowAdapter(
    private val config: MotionAdapterConfig = MotionAdapterConfig()
) {
    private val buffer = ArrayList<VehicleImuSample>(200)
    private var activeEpoch: String? = null

    fun clear() {
        buffer.clear()
        activeEpoch = null
    }

    fun pendingSize(): Int = buffer.size

    fun ingestSample(
        sample: VehicleImuSample,
        yawResolved: Boolean,
        mountStable: Boolean
    ): String? {
        if (!yawResolved || !mountStable) {
            clear()
            return "ALIGNMENT_OR_MOUNT_INVALID"
        }
        if (sample.accelMps2.size != 3 || sample.gyroRads.size != 3) {
            clear()
            return "INVALID_CHANNEL_COUNT"
        }
        if (sample.accelMps2.any { !it.isFinite() } || sample.gyroRads.any { !it.isFinite() }) {
            clear()
            return "NON_FINITE_SAMPLE"
        }
        if (activeEpoch != null && activeEpoch != sample.bootEpoch) {
            clear()
            return "BOOT_EPOCH_CHANGED"
        }
        if (buffer.isNotEmpty()) {
            val prevTs = buffer.last().measurementTimeNs
            val dt = sample.measurementTimeNs - prevTs
            if (dt <= 0L) {
                clear()
                return "NON_MONOTONIC_TIMESTAMP"
            }
            if (dt > config.maxRawGapNs) {
                clear()
                return "TIMESTAMP_GAP"
            }
        }
        activeEpoch = sample.bootEpoch
        if (buffer.size == 200) {
            buffer.removeAt(0)
        }
        buffer.add(sample)
        return null
    }

    fun buildWindow(quantization: QuantizationSpec? = null): WindowBuildResult {
        if (buffer.size != 200) {
            return WindowBuildResult.Invalid("INCOMPLETE_WINDOW (${buffer.size}/200)")
        }
        val epoch = activeEpoch ?: return WindowBuildResult.Invalid("MISSING_BOOT_EPOCH")
        if (buffer.zipWithNext().any { (a,b) -> b.measurementTimeNs - a.measurementTimeNs != 10_000_000L })
            return WindowBuildResult.Invalid("EXPECTED_100HZ_GRID")
        val endTs = buffer.last().measurementTimeNs

        val normalized = DoubleArray(1200)
        for (t in 0 until 200) {
            val s = buffer[t]
            val raw6 = doubleArrayOf(
                s.accelMps2[0].toDouble(),
                s.accelMps2[1].toDouble(),
                s.accelMps2[2].toDouble(),
                s.gyroRads[0].toDouble(),
                s.gyroRads[1].toDouble(),
                s.gyroRads[2].toDouble()
            )
            val base = t * 6
            for (c in 0 until 6) {
                normalized[base + c] = (raw6[c] - config.normMean[c]) / config.normStd[c]
            }
        }

        return if (quantization == null) {
            WindowBuildResult.ReadyFloat32(
                windowEndTimeNs = endTs,
                bootEpoch = epoch,
                flatValues = FloatArray(1200) { idx -> normalized[idx].toFloat() }
            )
        } else {
            WindowBuildResult.ReadyInt8(
                windowEndTimeNs = endTs,
                bootEpoch = epoch,
                flatValues = ByteArray(1200) { idx -> quantization.quantizeInt8(normalized[idx]) }
            )
        }
    }

    fun decodeAndRouteFloatOutput(
        schemaVersion: String,
        preprocessingVersion: String,
        windowEndTimeNs: Long,
        currentTimeNs: Long,
        deltaVForwardMps: Double,
        sigmaMps: Double
    ): AdapterOutputResult {
        if (schemaVersion != config.schemaVersion || preprocessingVersion != config.preprocessingVersion) {
            return AdapterOutputResult.Dropped("INCOMPATIBLE_CONTRACT_VERSION")
        }
        if (windowEndTimeNs < 0 || currentTimeNs < windowEndTimeNs || currentTimeNs - windowEndTimeNs > config.maxResultAgeNs) {
            return AdapterOutputResult.Dropped("STALE_OUTPUT")
        }
        if (!deltaVForwardMps.isFinite() || !sigmaMps.isFinite()) {
            return AdapterOutputResult.Dropped("NON_FINITE_OUTPUT")
        }
        if (deltaVForwardMps !in -30.0..30.0 || sigmaMps !in 0.01..20.0) {
            return AdapterOutputResult.Dropped("OUT_OF_PHYSICAL_BOUNDS")
        }
        return AdapterOutputResult.Accepted(
            ExperimentalMotionObservation(
                windowEndTimeNs = windowEndTimeNs,
                deltaVForwardMps = deltaVForwardMps,
                sigmaMps = sigmaMps
            )
        )
    }

    fun decodeAndRouteInt8Output(
        schemaVersion: String,
        preprocessingVersion: String,
        windowEndTimeNs: Long,
        currentTimeNs: Long,
        rawOutput: ByteArray,
        quantization: QuantizationSpec
    ): AdapterOutputResult {
        if (rawOutput.size != 2) {
            return AdapterOutputResult.Dropped("INVALID_OUTPUT_SHAPE")
        }
        val dv = quantization.dequantizeInt8(rawOutput[0])
        val sig = quantization.dequantizeInt8(rawOutput[1])
        return decodeAndRouteFloatOutput(
            schemaVersion = schemaVersion,
            preprocessingVersion = preprocessingVersion,
            windowEndTimeNs = windowEndTimeNs,
            currentTimeNs = currentTimeNs,
            deltaVForwardMps = dv,
            sigmaMps = sig
        )
    }
}
