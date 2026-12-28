package com.aeronavis.core.sensors.health

import android.content.Context
import android.os.PowerManager
import java.util.concurrent.Executor

/**
 * Thin Android API 29+ adapter over [PowerManager] thermal status.
 * Reports [ThermalLevel.UNAVAILABLE] explicitly when the system service is absent.
 */
class AndroidThermalAdapter(private val context: Context) {
    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var registeredListener: PowerManager.OnThermalStatusChangedListener? = null

    fun currentLevel(): ThermalLevel {
        val pm = powerManager ?: return ThermalLevel.UNAVAILABLE
        return mapStatus(pm.currentThermalStatus)
    }

    fun start(executor: Executor, onChange: (ThermalLevel) -> Unit) {
        val pm = powerManager ?: run {
            onChange(ThermalLevel.UNAVAILABLE)
            return
        }
        if (registeredListener != null) return
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            onChange(mapStatus(status))
        }
        registeredListener = listener
        pm.addThermalStatusListener(executor, listener)
        onChange(mapStatus(pm.currentThermalStatus))
    }

    fun stop() {
        val listener = registeredListener ?: return
        powerManager?.removeThermalStatusListener(listener)
        registeredListener = null
    }

    companion object {
        fun mapStatus(status: Int): ThermalLevel = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NONE
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL -> ThermalLevel.CRITICAL
            PowerManager.THERMAL_STATUS_EMERGENCY -> ThermalLevel.EMERGENCY
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalLevel.SHUTDOWN
            else -> ThermalLevel.UNAVAILABLE
        }
    }
}
