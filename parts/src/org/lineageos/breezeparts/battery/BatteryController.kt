// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.battery

import android.content.Context
import java.io.File
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.utils.FileUtils

/**
 * Xiaomi breeze battery controls:
 * - Night charging (/sys/class/power_supply/battery/night_charging)
 * - Bypass / Pause charging (/sys/class/qcom-battery/input_suspend)
 * - Charge control limit when exposed by kernel power_supply
 */
object BatteryController {
    const val PREFS_NAME = "battery_prefs"
    const val KEY_NIGHT_CHARGING = "night_charging"
    const val KEY_LIMIT_ENABLED = "charge_limit_enabled"
    const val KEY_LIMIT_LEVEL = "charge_limit_level"
    const val KEY_BYPASS = "bypass_charging"
    const val KEY_CURRENT_LIMIT = "charge_current_limit"
    const val KEY_APPLY_ON_BOOT = "battery_apply_on_boot"

    const val MIN_LIMIT = 60
    const val MAX_LIMIT = 99
    const val DEFAULT_LIMIT = 80
    private const val HYSTERESIS = 5

    private const val BATTERY = "/sys/class/power_supply/battery"
    private const val BMS = "/sys/class/power_supply/bms"
    private const val QCOM_BATTERY = "/sys/class/qcom-battery"
    private const val NIGHT_CHARGING = "$BATTERY/night_charging"
    private const val INPUT_SUSPEND = "$QCOM_BATTERY/input_suspend"
    private const val END_THRESHOLD = "$BATTERY/charge_control_end_threshold"
    private const val START_THRESHOLD = "$BATTERY/charge_control_start_threshold"
    private const val CURRENT_LIMIT = "$BATTERY/charge_control_limit"
    private const val CURRENT_LIMIT_MAX = "$BATTERY/charge_control_limit_max"

    fun isNightChargingSupported(): Boolean =
        File(NIGHT_CHARGING).exists() || PreviewMode.isActive

    fun readNightCharging(): Boolean? {
        if (File(NIGHT_CHARGING).exists()) {
            return when (runCatching { FileUtils.readOneLine(NIGHT_CHARGING)?.trim() }.getOrNull()) {
                "1" -> true
                "0" -> false
                else -> null
            }
        }
        return if (PreviewMode.isActive) PreviewMode.nightCharging else null
    }

    fun canSetNightCharging(): Boolean =
        File(NIGHT_CHARGING).canWrite() || PreviewMode.isActive

    fun applyNightCharging(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_NIGHT_CHARGING, enabled).apply()
        if (File(NIGHT_CHARGING).exists()) {
            return FileUtils.writeLine(NIGHT_CHARGING, if (enabled) "1\n" else "0\n") &&
                readNightCharging() == enabled
        }
        if (PreviewMode.isActive) {
            PreviewMode.nightCharging = enabled
            return true
        }
        return false
    }

    fun isBypassSupported(): Boolean =
        File(INPUT_SUSPEND).exists() || PreviewMode.isActive

    fun readBypass(): Boolean {
        if (File(INPUT_SUSPEND).exists()) {
            return runCatching { FileUtils.readOneLine(INPUT_SUSPEND)?.trim() == "1" }.getOrDefault(false)
        }
        return if (PreviewMode.isActive) PreviewMode.bypassCharging else false
    }

    fun applyBypass(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_BYPASS, enabled).apply()
        if (File(INPUT_SUSPEND).exists()) {
            return FileUtils.writeLine(INPUT_SUSPEND, if (enabled) "1" else "0")
        }
        if (PreviewMode.isActive) {
            PreviewMode.bypassCharging = enabled
            return true
        }
        return false
    }

    fun isChargeLimitSupported(): Boolean =
        File(END_THRESHOLD).exists()

    fun readLimit(): Int =
        runCatching { FileUtils.readOneLine(END_THRESHOLD)?.trim()?.toInt() }.getOrNull() ?: 0

    fun applyLimit(context: Context, enabled: Boolean, limit: Int) {
        val clamped = limit.coerceIn(MIN_LIMIT, MAX_LIMIT)
        prefs(context).edit()
            .putBoolean(KEY_LIMIT_ENABLED, enabled)
            .putInt(KEY_LIMIT_LEVEL, clamped)
            .apply()
        if (File(END_THRESHOLD).exists()) {
            if (enabled) {
                FileUtils.writeLine(START_THRESHOLD, (clamped - HYSTERESIS).toString())
                FileUtils.writeLine(END_THRESHOLD, clamped.toString())
            } else {
                FileUtils.writeLine(START_THRESHOLD, "0")
                FileUtils.writeLine(END_THRESHOLD, "0")
            }
        }
    }

    fun readCurrentLimitMax(): Int =
        runCatching { FileUtils.readOneLine(CURRENT_LIMIT_MAX)?.trim()?.toInt() }.getOrNull() ?: 0

    fun readCurrentLimit(): Int =
        runCatching { FileUtils.readOneLine(CURRENT_LIMIT)?.trim()?.toInt() }.getOrNull() ?: 0

    fun applyCurrentLimit(context: Context, value: Int): Boolean {
        prefs(context).edit().putInt(KEY_CURRENT_LIMIT, value).apply()
        if (!File(CURRENT_LIMIT).exists()) return false
        return FileUtils.writeLine(CURRENT_LIMIT, value.toString())
    }

    fun readNode(name: String): String? =
        runCatching { FileUtils.readOneLine("$BATTERY/$name")?.trim() }.getOrNull()

    fun readSoh(): String? =
        readNode("soh")
            ?: runCatching { FileUtils.readOneLine("$BMS/soh")?.trim() }.getOrNull()
            ?: if (PreviewMode.isActive) "98" else null

    fun readQuickChargeType(): String? =
        runCatching { FileUtils.readOneLine("$QCOM_BATTERY/quick_charge_type")?.trim() }.getOrNull()

    fun prefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isApplyOnBoot(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APPLY_ON_BOOT, true)

    fun setApplyOnBoot(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APPLY_ON_BOOT, enabled).apply()
    }

    fun applySaved(context: Context) {
        if (!isApplyOnBoot(context)) return
        val p = prefs(context)
        if (p.contains(KEY_NIGHT_CHARGING) && isNightChargingSupported()) {
            applyNightCharging(context, p.getBoolean(KEY_NIGHT_CHARGING, false))
        }
        if (p.contains(KEY_BYPASS) && isBypassSupported()) {
            applyBypass(context, p.getBoolean(KEY_BYPASS, false))
        }
        if (isChargeLimitSupported()) {
            val enabled = p.getBoolean(KEY_LIMIT_ENABLED, false)
            val level = p.getInt(KEY_LIMIT_LEVEL, DEFAULT_LIMIT)
            applyLimit(context, enabled, level)
        }
        val currentLimit = p.getInt(KEY_CURRENT_LIMIT, 0)
        if (readCurrentLimitMax() > 0 && currentLimit > 0) {
            applyCurrentLimit(context, currentLimit)
        }
    }
}
