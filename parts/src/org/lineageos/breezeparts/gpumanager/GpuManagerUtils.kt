// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.gpumanager

import java.io.File
import org.lineageos.breezeparts.PreviewMode

class GpuManagerUtils {

    companion object {
        const val PREFS_NAME = "gpu_manager_settings"
        const val PREF_MIN_FREQ = "min_freq"
        const val PREF_MAX_FREQ = "max_freq"
        const val PREF_GOVERNOR = "governor"
        const val PREF_BUS_SPLIT = "bus_split"
        const val PREF_APPLY_ON_BOOT = "apply_on_boot"

        private const val GPU_BASE_PATH = "/sys/class/kgsl/kgsl-3d0"
        private const val GPU_MODEL = "$GPU_BASE_PATH/gpu_model"
        private const val GPU_AVAILABLE_FREQUENCIES = "$GPU_BASE_PATH/gpu_available_frequencies"
        private const val GPU_MIN_FREQ = "$GPU_BASE_PATH/devfreq/min_freq"
        private const val GPU_MAX_FREQ = "$GPU_BASE_PATH/devfreq/max_freq"
        private const val GPU_MIN_PWRLEVEL = "$GPU_BASE_PATH/min_pwrlevel"
        private const val GPU_MAX_PWRLEVEL = "$GPU_BASE_PATH/max_pwrlevel"
        private const val GPU_GOVERNOR = "$GPU_BASE_PATH/devfreq/governor"
        private const val GPU_AVAILABLE_GOVERNORS = "$GPU_BASE_PATH/devfreq/available_governors"
        private const val GPU_CURRENT_FREQ = "$GPU_BASE_PATH/gpuclk"
        private const val GPU_BUS_SPLIT = "$GPU_BASE_PATH/bus_split"
        private const val GPU_BUSY_PERCENTAGE = "$GPU_BASE_PATH/gpu_busy_percentage"
        private const val GPU_TEMP = "$GPU_BASE_PATH/temp"
        private const val GPU_THERMAL_PWRLEVEL = "$GPU_BASE_PATH/thermal_pwrlevel"

        private val PREVIEW_FREQS = arrayOf("355000000", "490000000", "650000000", "820000000", "940000000")
        private val PREVIEW_GOVS = arrayOf("msm-adreno-tz", "performance", "powersave", "simple_ondemand")

        fun formatFreqHz(hzStr: String): String {
            val hz = hzStr.toLongOrNull() ?: return hzStr
            return if (hz > 0) "${hz / 1_000_000L} MHz" else hzStr
        }
    }

    private fun freqsDescending(): List<String> =
        getAvailableFrequencies()
            ?.mapNotNull { s -> s.toLongOrNull()?.let { it to s } }
            ?.sortedByDescending { it.first }
            ?.map { it.second }
            .orEmpty()

    private fun freqsAscending(): List<String> =
        getAvailableFrequencies()
            ?.mapNotNull { s -> s.toLongOrNull()?.let { it to s } }
            ?.sortedBy { it.first }
            ?.map { it.second }
            .orEmpty()

    private fun hasPwrlevel(): Boolean =
        File(GPU_MIN_PWRLEVEL).exists() && File(GPU_MAX_PWRLEVEL).exists()

    fun getAvailableFrequencies(): Array<String>? {
        val raw = runCatching { File(GPU_AVAILABLE_FREQUENCIES).readText() }.getOrNull()
        val parsed = raw?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }
            ?.sortedBy { it.toLongOrNull() ?: 0L }?.toTypedArray()
        if (!parsed.isNullOrEmpty()) return parsed
        if (PreviewMode.isActive) return PREVIEW_FREQS
        return null
    }

    fun getAvailableGovernors(): Array<String> {
        val raw = runCatching { File(GPU_AVAILABLE_GOVERNORS).readText() }.getOrNull()
        val parsed = raw?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.toTypedArray()
        if (!parsed.isNullOrEmpty()) return parsed
        if (PreviewMode.isActive) return PREVIEW_GOVS
        return emptyArray()
    }

    fun getCurrentGovernor(): String {
        val live = runCatching { File(GPU_GOVERNOR).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.gpuGov
        return ""
    }

    fun getCurrentFrequency(): String {
        val live = runCatching { File(GPU_CURRENT_FREQ).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.gpuMinFreq
        return "0"
    }

    fun getCurrentMinFrequency(): String {
        val desc = freqsDescending()
        if (hasPwrlevel() && desc.isNotEmpty()) {
            val idx = runCatching { File(GPU_MIN_PWRLEVEL).readText().trim().toInt() }.getOrNull()
            if (idx != null && idx in desc.indices) return desc[idx]
        }
        val live = runCatching { File(GPU_MIN_FREQ).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.gpuMinFreq
        return getAvailableFrequencies()?.firstOrNull() ?: "0"
    }

    fun getCurrentMaxFrequency(): String {
        val desc = freqsDescending()
        if (hasPwrlevel() && desc.isNotEmpty()) {
            val idx = runCatching { File(GPU_MAX_PWRLEVEL).readText().trim().toInt() }.getOrNull()
            if (idx != null && idx in desc.indices) return desc[idx]
        }
        val live = runCatching { File(GPU_MAX_FREQ).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.gpuMaxFreq
        return getAvailableFrequencies()?.lastOrNull() ?: "0"
    }

    fun getGpuModel(): String {
        val live = runCatching { File(GPU_MODEL).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return "Adreno (TM) 619"
        return "Adreno GPU"
    }

    fun getGpuBusyPercentage(): String {
        val live = runCatching { File(GPU_BUSY_PERCENTAGE).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return "24%"
        return "0%"
    }

    fun getGpuTemperature(): String {
        val live = runCatching { File(GPU_TEMP).readText().trim().toIntOrNull()?.let { "${it / 1000}" } }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return "37"
        return "—"
    }

    fun getThermalPowerLevel(): String {
        val live = runCatching { File(GPU_THERMAL_PWRLEVEL).readText().trim() }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return "0"
        return "0"
    }

    fun getBusSplit(): Boolean {
        val f = File(GPU_BUS_SPLIT)
        if (f.exists()) return runCatching { f.readText().trim() == "1" }.getOrDefault(true)
        if (PreviewMode.isActive) return PreviewMode.gpuBusSplit
        return true
    }

    fun setMinFrequency(freq: String): Boolean {
        val desc = freqsDescending()
        var ok = false
        if (hasPwrlevel() && desc.isNotEmpty()) {
            val idx = desc.indexOf(freq)
            if (idx >= 0) {
                ok = runCatching { File(GPU_MIN_PWRLEVEL).writeText(idx.toString()); true }.getOrDefault(false)
            }
        }
        if (!ok) ok = runCatching { File(GPU_MIN_FREQ).writeText(freq); true }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.gpuMinFreq = freq
            return true
        }
        return ok
    }

    fun setMaxFrequency(freq: String): Boolean {
        val desc = freqsDescending()
        var ok = false
        if (hasPwrlevel() && desc.isNotEmpty()) {
            val idx = desc.indexOf(freq)
            if (idx >= 0) {
                ok = runCatching { File(GPU_MAX_PWRLEVEL).writeText(idx.toString()); true }.getOrDefault(false)
            }
        }
        if (!ok) ok = runCatching { File(GPU_MAX_FREQ).writeText(freq); true }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.gpuMaxFreq = freq
            return true
        }
        return ok
    }

    fun setGovernor(gov: String): Boolean {
        val ok = runCatching { File(GPU_GOVERNOR).writeText(gov); true }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.gpuGov = gov
            return true
        }
        return ok
    }

    fun setBusSplit(enabled: Boolean): Boolean {
        val ok = runCatching { File(GPU_BUS_SPLIT).writeText(if (enabled) "1" else "0"); true }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.gpuBusSplit = enabled
            return true
        }
        return ok
    }

    fun resetToDefaults() {
        val asc = freqsAscending()
        asc.lastOrNull()?.let { setMaxFrequency(it) }
        asc.firstOrNull()?.let { setMinFrequency(it) }
        if (getAvailableGovernors().contains("msm-adreno-tz")) setGovernor("msm-adreno-tz")
        setBusSplit(true)
    }
}
