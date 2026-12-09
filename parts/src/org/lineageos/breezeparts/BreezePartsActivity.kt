// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts

import android.content.Intent
import android.os.Bundle
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.breezeparts.battery.BatteryActivity
import org.lineageos.breezeparts.corecontrol.CoreControlActivity
import org.lineageos.breezeparts.gpumanager.GpuManagerActivity
import org.lineageos.breezeparts.kernelmanager.KernelManagerActivity
import org.lineageos.breezeparts.memory.MemoryActivity
import org.lineageos.breezeparts.refreshrate.RefreshRateActivity
import org.lineageos.breezeparts.saturation.SaturationActivity
import org.lineageos.breezeparts.speaker.ClearSpeakerActivity
import org.lineageos.breezeparts.storage.StorageHealthActivity
import org.lineageos.breezeparts.telemetry.TelemetryActivity
import org.lineageos.breezeparts.thermal.ThermalProfilesActivity
import org.lineageos.breezeparts.touch.TouchSettingsActivity

class BreezePartsActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    BreezePartsFragment()
                )
                .commit()
        }
    }
}

class BreezePartsFragment : SettingsBasePreferenceFragment() {

    private val activityRoutes: Map<String, Class<*>> = mapOf(
        "kernel_manager" to KernelManagerActivity::class.java,
        "gpu_manager" to GpuManagerActivity::class.java,
        "core_control" to CoreControlActivity::class.java,
        "live_telemetry" to TelemetryActivity::class.java,
        "thermal_profiles" to ThermalProfilesActivity::class.java,
        "refresh_rate" to RefreshRateActivity::class.java,
        "touch_settings" to TouchSettingsActivity::class.java,
        "saturation" to SaturationActivity::class.java,
        "clear_speaker" to ClearSpeakerActivity::class.java,
        "battery" to BatteryActivity::class.java,
        "memory" to MemoryActivity::class.java,
        "storage_health" to StorageHealthActivity::class.java,
    )

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.breeze_parts_main, rootKey)

        for ((key, target) in activityRoutes) {
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), target))
                true
            }
        }

        if (!PreviewMode.isActive) {
            hideIfMissing("dolby")
        }
    }

    private fun hideIfMissing(key: String) {
        val pref = findPreference<Preference>(key) ?: return
        val intent: Intent = pref.intent ?: return
        val resolved = requireContext().packageManager.resolveActivity(intent, 0)
        pref.isVisible = resolved != null
    }
}
