// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.telemetry

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.io.File
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.gpumanager.GpuManagerUtils
import org.lineageos.breezeparts.kernelmanager.KernelManagerUtils

class TelemetryActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    TelemetryFragment()
                )
                .commit()
        }
    }
}

class TelemetryFragment : SettingsBasePreferenceFragment() {

    private val gpu = GpuManagerUtils()
    private val handler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            updateTelemetry()
            if (isResumed) handler.postDelayed(this, 1000L)
        }
    }

    private var cpuPref: Preference? = null
    private var gpuPref: Preference? = null
    private var batteryPref: Preference? = null
    private var memoryPref: Preference? = null
    private var displayPref: Preference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.telemetry_settings, rootKey)
        cpuPref = findPreference("telemetry_cpu")
        gpuPref = findPreference("telemetry_gpu")
        batteryPref = findPreference("telemetry_battery")
        memoryPref = findPreference("telemetry_memory")
        displayPref = findPreference("telemetry_display")
    }

    override fun onResume() {
        super.onResume()
        updateTelemetry()
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, 1000L)
    }

    override fun onPause() {
        handler.removeCallbacks(pollRunnable)
        super.onPause()
    }

    private fun updateTelemetry() {
        val ctx = context ?: return

        val cpuText = KernelManagerUtils.getClusters().joinToString("\n") { c ->
            val curKhz = readText("/sys/devices/system/cpu/cpufreq/policy${c.policy}/scaling_cur_freq")
                ?.toIntOrNull()
                ?: if (PreviewMode.isActive) (PreviewMode.cpuMaxFreq[c.policy]?.toIntOrNull() ?: 1804800) else 0
            val maxKhz = readText("/sys/devices/system/cpu/cpufreq/policy${c.policy}/cpuinfo_max_freq")
                ?.toIntOrNull()
                ?: if (PreviewMode.isActive) (if (c.policy == 0) 1804800 else 2208000) else 0
            val gov = KernelManagerUtils.getCurrentGovernor(c.policy)
            val online = c.cores.count { cpu ->
                val f = File("/sys/devices/system/cpu/cpu$cpu/online")
                when {
                    f.exists() -> runCatching { f.readText().trim() != "0" }.getOrDefault(true)
                    PreviewMode.isActive -> PreviewMode.coreOnline[cpu] != false
                    else -> true
                }
            }
            String.format(
                Locale.US,
                "%s  %d/%d MHz · %s (%d/%d on)",
                c.kind, curKhz / 1000, maxKhz / 1000, gov, online, c.cores.size
            )
        }
        cpuPref?.summary = cpuText

        val gpuCurMhz = (gpu.getCurrentFrequency().toLongOrNull() ?: 0L) / 1_000_000L
        val gpuMaxMhz = (gpu.getCurrentMaxFrequency().toLongOrNull() ?: 0L) / 1_000_000L
        val gpuBusy = gpu.getGpuBusyPercentage()
        val gpuTemp = gpu.getGpuTemperature()
        gpuPref?.title = gpu.getGpuModel()
        gpuPref?.summary = String.format(
            Locale.US,
            "Clock         %d / %d MHz\nLoad          %s\nTemperature   %s °C",
            gpuCurMhz, gpuMaxMhz, gpuBusy, gpuTemp
        )

        val battIntent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = battIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val battPct = if (scale > 0) level * 100 / scale else 0
        val tempC = (battIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val voltageV = (battIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000f
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val currentUa = readText("/sys/class/power_supply/battery/current_now")?.toLongOrNull()
            ?: bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?: 0L
        val currentMa = (currentUa / 1000L).toInt()
        val watts = abs(voltageV * (currentMa / 1000f))
        batteryPref?.summary = String.format(
            Locale.US,
            "Level         %d%%\nVoltage       %.2f V\nCurrent       %d mA\nPower         %.2f W\nTemperature   %.1f °C",
            battPct, voltageV, currentMa, watts, tempC
        )

        val ramTotal = meminfoKb("MemTotal") / 1024L
        val ramAvail = meminfoKb("MemAvailable") / 1024L
        val ramUsed = (ramTotal - ramAvail).coerceAtLeast(0L)
        val swapTotal = meminfoKb("SwapTotal") / 1024L
        val swapFree = meminfoKb("SwapFree") / 1024L
        val swapUsed = (swapTotal - swapFree).coerceAtLeast(0L)
        memoryPref?.summary = String.format(
            Locale.US,
            "RAM used      %d / %d MB\nSwap used     %d / %d MB",
            ramUsed, ramTotal, swapUsed, swapTotal
        )

        val rawFps = readText("/sys/class/drm/sde-crtc-0/measured_fps")
        val matcher = FPS_PATTERN.matcher(rawFps ?: "")
        displayPref?.summary = when {
            matcher.matches() -> "${matcher.group(1)} fps"
            PreviewMode.isActive -> "120.0 fps"
            else -> getString(R.string.unavailable)
        }
    }

    private fun readText(path: String): String? =
        runCatching { File(path).readText().trim() }.getOrNull()

    private fun meminfoKb(key: String): Long =
        readText("/proc/meminfo")
            ?.lineSequence()
            ?.firstOrNull { it.startsWith("$key:") }
            ?.split(Regex("\\s+"))
            ?.getOrNull(1)
            ?.toLongOrNull() ?: 0L

    companion object {
        private val FPS_PATTERN = Pattern.compile(
            "fps: ([0-9]+\\.[0-9]+) duration:[0-9]+ frame_count:[0-9]+"
        )
    }
}
