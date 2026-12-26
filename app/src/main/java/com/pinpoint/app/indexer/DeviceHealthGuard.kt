package com.pinpoint.app.indexer

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

class DeviceHealthGuard(private val context: Context) {

    fun shouldPauseIndexing(): String? {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (batteryIntent != null) {
            val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
            if (!isCharging && pct < MIN_BATTERY_PCT) {
                return "Paused: battery below $MIN_BATTERY_PCT%"
            }
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                return "Paused: device is warm"
            }
        }
        return null
    }

    companion object {
        private const val MIN_BATTERY_PCT = 20
    }
}
