// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.profiles

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import java.io.File
import org.lineageos.breezeparts.PreviewMode

data class InstalledAppItem(
    val label: String,
    val pkg: String,
    val icon: Drawable?
)

enum class ThermalProfile(val key: String, val sconfigValue: Int) {
    DEFAULT("default", 0),
    BATTERY("battery", 1),
    BROWSER("browser", 11),
    CAMERA("camera", 8),
    VIDEO("video", 14),
    GAMING("gaming", 9),
    BENCHMARK("benchmark", 10);

    companion object {
        fun fromKey(key: String?): ThermalProfile =
            entries.firstOrNull { it.key == key } ?: DEFAULT

        fun fromSconfig(value: Int): ThermalProfile =
            entries.firstOrNull { it.sconfigValue == value } ?: DEFAULT
    }
}

object XiaomiThermal {
    const val SCONFIG_PATH = "/sys/class/thermal/thermal_message/sconfig"
    const val BOOST_PATH = "/sys/class/thermal/thermal_message/boost"
    const val BALANCE_PATH = "/sys/class/thermal/thermal_message/balance_mode"

    fun isSconfigAvailable(): Boolean = File(SCONFIG_PATH).exists() || PreviewMode.isActive
    fun isBoostAvailable(): Boolean = File(BOOST_PATH).exists() || PreviewMode.isActive
    fun isBalanceAvailable(): Boolean = File(BALANCE_PATH).exists() || PreviewMode.isActive

    fun readSconfig(): Int {
        val raw = runCatching { File(SCONFIG_PATH).readText().trim().toInt() }.getOrNull()
        if (raw != null) return raw
        return if (PreviewMode.isActive) PreviewMode.thermalSconfig else 0
    }

    fun writeSconfig(mode: Int): Boolean {
        val ok = runCatching { File(SCONFIG_PATH).writeText(mode.toString()); true }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.thermalSconfig = mode
            return true
        }
        return ok
    }

    fun readBoost(): Boolean {
        val raw = runCatching { File(BOOST_PATH).readText().trim() == "1" }.getOrNull()
        if (raw != null) return raw
        return PreviewMode.isActive && PreviewMode.thermalBoost
    }

    fun writeBoost(enabled: Boolean): Boolean {
        val ok = runCatching {
            File(BOOST_PATH).writeText(if (enabled) "1" else "0")
            true
        }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.thermalBoost = enabled
            return true
        }
        return ok
    }

    fun readBalance(): Boolean {
        val raw = runCatching { File(BALANCE_PATH).readText().trim() == "1" }.getOrNull()
        if (raw != null) return raw
        return PreviewMode.isActive && PreviewMode.thermalBalance
    }

    fun writeBalance(enabled: Boolean): Boolean {
        val ok = runCatching {
            File(BALANCE_PATH).writeText(if (enabled) "1" else "0")
            true
        }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.thermalBalance = enabled
            return true
        }
        return ok
    }
}

class AppProfilePrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var refreshRateEnabled: Boolean
        get() = prefs.getBoolean(KEY_RR_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_RR_ENABLED, value).apply()

    var thermalEnabled: Boolean
        get() = prefs.getBoolean(KEY_THERMAL_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_THERMAL_ENABLED, value).apply()

    var globalThermalMode: Int
        get() = prefs.getInt(KEY_GLOBAL_THERMAL, 0)
        set(value) = prefs.edit().putInt(KEY_GLOBAL_THERMAL, value).apply()

    fun getAppRefreshRate(pkg: String): Int =
        prefs.getInt(RR_PREFIX + pkg, 0)

    fun setAppRefreshRate(pkg: String, hz: Int) {
        val editor = prefs.edit()
        if (hz <= 0) editor.remove(RR_PREFIX + pkg) else editor.putInt(RR_PREFIX + pkg, hz)
        editor.apply()
    }

    fun getAppThermalProfile(pkg: String): ThermalProfile =
        ThermalProfile.fromKey(prefs.getString(THERMAL_PREFIX + pkg, ThermalProfile.DEFAULT.key))

    fun setAppThermalProfile(pkg: String, profile: ThermalProfile) {
        val editor = prefs.edit()
        if (profile == ThermalProfile.DEFAULT) {
            editor.remove(THERMAL_PREFIX + pkg)
        } else {
            editor.putString(THERMAL_PREFIX + pkg, profile.key)
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "breeze_app_profiles"
        private const val KEY_RR_ENABLED = "rr_enabled"
        private const val KEY_THERMAL_ENABLED = "thermal_enabled"
        private const val KEY_GLOBAL_THERMAL = "global_thermal_sconfig"
        private const val RR_PREFIX = "rr_"
        private const val THERMAL_PREFIX = "thermal_"
    }
}

fun loadLaunchableApps(context: Context): List<InstalledAppItem> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != context.packageName }
        .map { info ->
            val icon = runCatching { info.loadIcon(pm) }.getOrNull()
            InstalledAppItem(info.loadLabel(pm).toString(), info.packageName, icon)
        }
        .sortedBy { it.label.lowercase() }
}
