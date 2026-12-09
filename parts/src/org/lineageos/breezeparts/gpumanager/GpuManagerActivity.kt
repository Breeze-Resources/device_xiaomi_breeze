// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.gpumanager

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ButtonPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.util.Locale
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R

class GpuManagerActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    GpuManagerFragment()
                )
                .commit()
        }
    }
}

class GpuManagerFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val gpu = GpuManagerUtils()
    private val handler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            updateLiveStatus()
            if (isResumed) handler.postDelayed(this, 2000L)
        }
    }

    private var statusPref: Preference? = null
    private var minFreqPref: ListPreference? = null
    private var maxFreqPref: ListPreference? = null
    private var govPref: ListPreference? = null
    private var busSplitPref: SwitchPreferenceCompat? = null
    private var applyOnBootPref: SwitchPreferenceCompat? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.gpu_manager_settings, rootKey)

        statusPref = findPreference("gpu_live_status")
        minFreqPref = findPreference("gpu_min_freq")
        maxFreqPref = findPreference("gpu_max_freq")
        govPref = findPreference("gpu_governor")
        busSplitPref = findPreference("gpu_bus_split")
        applyOnBootPref = findPreference("gpu_apply_on_boot")

        listOfNotNull(minFreqPref, maxFreqPref, govPref, busSplitPref, applyOnBootPref).forEach {
            it.onPreferenceChangeListener = this
        }

        findPreference<ButtonPreference>("gpu_reset")?.setOnClickListener {
            val prefs = requireContext().getSharedPreferences(
                GpuManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
            )
            val keepBoot = prefs.getBoolean(GpuManagerUtils.PREF_APPLY_ON_BOOT, false)
            prefs.edit().clear()
                .putBoolean(GpuManagerUtils.PREF_APPLY_ON_BOOT, keepBoot)
                .apply()
            gpu.resetToDefaults()
            updateControls()
            updateLiveStatus()
        }
    }

    override fun onResume() {
        super.onResume()
        updateControls()
        updateLiveStatus()
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, 2000L)
    }

    override fun onPause() {
        handler.removeCallbacks(pollRunnable)
        super.onPause()
    }

    private fun updateLiveStatus() {
        val model = gpu.getGpuModel()
        val curFreq = GpuManagerUtils.formatFreqHz(gpu.getCurrentFrequency())
        val busy = gpu.getGpuBusyPercentage()
        val temp = gpu.getGpuTemperature()
        val pwr = gpu.getThermalPowerLevel()
        statusPref?.title = model
        statusPref?.summary = String.format(
            Locale.US,
            "Frequency     %s\nLoad          %s\nTemperature   %s °C\nThermal level %s",
            curFreq, busy, temp, pwr
        )
    }

    private fun updateControls() {
        val freqs = gpu.getAvailableFrequencies()?.toList().orEmpty()
        if (freqs.isEmpty()) {
            minFreqPref?.isEnabled = false
            maxFreqPref?.isEnabled = false
        } else {
            val entries = freqs.map { GpuManagerUtils.formatFreqHz(it) }.toTypedArray<CharSequence>()
            val values = freqs.toTypedArray<CharSequence>()
            val curMin = gpu.getCurrentMinFrequency()
            val curMax = gpu.getCurrentMaxFrequency()

            minFreqPref?.apply {
                this.entries = entries
                this.entryValues = values
                value = curMin
                summary = GpuManagerUtils.formatFreqHz(curMin)
                isEnabled = true
            }
            maxFreqPref?.apply {
                this.entries = entries
                this.entryValues = values
                value = curMax
                summary = GpuManagerUtils.formatFreqHz(curMax)
                isEnabled = true
            }
        }

        val govs = gpu.getAvailableGovernors().toList()
        val curGov = gpu.getCurrentGovernor()
        govPref?.apply {
            entries = govs.toTypedArray<CharSequence>()
            entryValues = govs.toTypedArray<CharSequence>()
            value = curGov
            summary = curGov.ifEmpty { getString(R.string.kernel_value_unavailable) }
            isEnabled = govs.isNotEmpty()
        }

        busSplitPref?.isChecked = gpu.getBusSplit()

        val prefs = requireContext().getSharedPreferences(
            GpuManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        applyOnBootPref?.isChecked = prefs.getBoolean(GpuManagerUtils.PREF_APPLY_ON_BOOT, false)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val prefs = requireContext().getSharedPreferences(
            GpuManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        return when (preference) {
            minFreqPref -> {
                val freq = newValue as String
                val curMax = gpu.getCurrentMaxFrequency().toLongOrNull() ?: Long.MAX_VALUE
                if ((freq.toLongOrNull() ?: 0L) > curMax) {
                    gpu.setMaxFrequency(freq)
                    prefs.edit().putString(GpuManagerUtils.PREF_MAX_FREQ, freq).apply()
                }
                if (gpu.setMinFrequency(freq)) {
                    prefs.edit().putString(GpuManagerUtils.PREF_MIN_FREQ, freq).apply()
                }
                updateControls()
                false
            }
            maxFreqPref -> {
                val freq = newValue as String
                val curMin = gpu.getCurrentMinFrequency().toLongOrNull() ?: 0L
                if ((freq.toLongOrNull() ?: Long.MAX_VALUE) < curMin) {
                    gpu.setMinFrequency(freq)
                    prefs.edit().putString(GpuManagerUtils.PREF_MIN_FREQ, freq).apply()
                }
                if (gpu.setMaxFrequency(freq)) {
                    prefs.edit().putString(GpuManagerUtils.PREF_MAX_FREQ, freq).apply()
                }
                updateControls()
                false
            }
            govPref -> {
                val gov = newValue as String
                if (gpu.setGovernor(gov)) {
                    prefs.edit().putString(GpuManagerUtils.PREF_GOVERNOR, gov).apply()
                }
                updateControls()
                false
            }
            busSplitPref -> {
                val enabled = newValue as Boolean
                if (gpu.setBusSplit(enabled)) {
                    prefs.edit().putBoolean(GpuManagerUtils.PREF_BUS_SPLIT, enabled).apply()
                }
                updateControls()
                false
            }
            applyOnBootPref -> {
                prefs.edit().putBoolean(GpuManagerUtils.PREF_APPLY_ON_BOOT, newValue as Boolean).apply()
                true
            }
            else -> false
        }
    }
}
