// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.battery

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.util.Locale
import org.lineageos.breezeparts.CustomSeekBarPreference
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R

class BatteryActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    BatteryFragment()
                )
                .commit()
        }
    }
}

class BatteryFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private var nightChargingSwitch: SwitchPreferenceCompat? = null
    private var limitSwitch: SwitchPreferenceCompat? = null
    private var limitSlider: CustomSeekBarPreference? = null
    private var bypassSwitch: SwitchPreferenceCompat? = null
    private var currentLimitSlider: CustomSeekBarPreference? = null
    private var applyOnBootSwitch: SwitchPreferenceCompat? = null
    private var statusPref: Preference? = null

    private val handler = Handler(Looper.getMainLooper())
    private val statusPoll = object : Runnable {
        override fun run() {
            updateStatus()
            if (isResumed) handler.postDelayed(this, 2000L)
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.battery_settings, rootKey)

        nightChargingSwitch = findPreference("night_charging")
        limitSwitch = findPreference("battery_limit_enabled")
        limitSlider = findPreference("battery_limit_level")
        bypassSwitch = findPreference("battery_bypass")
        currentLimitSlider = findPreference("battery_current_limit")
        applyOnBootSwitch = findPreference("battery_apply_on_boot")
        statusPref = findPreference("battery_status")

        nightChargingSwitch?.isVisible = BatteryController.isNightChargingSupported()

        val limitSupported = BatteryController.isChargeLimitSupported()
        limitSwitch?.isVisible = limitSupported
        limitSlider?.isVisible = limitSupported

        bypassSwitch?.isVisible = BatteryController.isBypassSupported()

        val currentMax = BatteryController.readCurrentLimitMax()
        currentLimitSlider?.apply {
            isVisible = currentMax > 0
            if (currentMax > 0) {
                min = 0
                max = currentMax
            }
        }

        listOfNotNull(
            nightChargingSwitch,
            limitSwitch,
            limitSlider,
            bypassSwitch,
            currentLimitSlider,
            applyOnBootSwitch
        ).forEach { it.onPreferenceChangeListener = this }
    }

    override fun onResume() {
        super.onResume()
        updateControls()
        updateStatus()
        handler.removeCallbacks(statusPoll)
        handler.postDelayed(statusPoll, 2000L)
    }

    override fun onPause() {
        handler.removeCallbacks(statusPoll)
        super.onPause()
    }

    private fun updateControls() {
        val ctx = requireContext()

        val night = BatteryController.readNightCharging()
        nightChargingSwitch?.isChecked = night == true
        nightChargingSwitch?.isEnabled = night != null && BatteryController.canSetNightCharging()
        nightChargingSwitch?.summary = if (night == null) {
            getString(R.string.unavailable)
        } else {
            getString(R.string.night_charging_summary)
        }

        val liveLimit = BatteryController.readLimit()
        val limitOn = liveLimit in BatteryController.MIN_LIMIT..BatteryController.MAX_LIMIT
        val savedLevel = BatteryController.prefs(ctx)
            .getInt(BatteryController.KEY_LIMIT_LEVEL, BatteryController.DEFAULT_LIMIT)
        val displayLevel = if (limitOn) liveLimit else savedLevel

        limitSwitch?.isChecked = limitOn
        limitSlider?.apply {
            isVisible = BatteryController.isChargeLimitSupported() && limitOn
            refresh(displayLevel)
        }

        bypassSwitch?.isChecked = BatteryController.readBypass()
        if (BatteryController.readCurrentLimitMax() > 0) {
            currentLimitSlider?.refresh(BatteryController.readCurrentLimit())
        }
        applyOnBootSwitch?.isChecked = BatteryController.isApplyOnBoot(ctx)
    }

    private fun updateStatus() {
        val soh = BatteryController.readSoh()?.let { "$it%" } ?: "—"
        val cycles = BatteryController.readNode("cycle_count")
            ?: if (PreviewMode.isActive) "142" else "—"
        val chargeType = BatteryController.readNode("charge_type")
            ?: if (PreviewMode.isActive) "Fast (QC 3.0)" else "—"
        val night = if (BatteryController.readNightCharging() == true) "Active (80% hold)" else "Off"
        val bypass = if (BatteryController.readBypass()) "Active" else "Off"
        statusPref?.summary = String.format(
            Locale.US,
            "Health (SOH)   %s\nCycles         %s\nCharge type    %s\nNight charge   %s\nBypass         %s",
            soh, cycles, chargeType, night, bypass
        )
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val ctx = requireContext()
        return when (preference) {
            nightChargingSwitch -> {
                val enabled = newValue as Boolean
                if (!BatteryController.applyNightCharging(ctx, enabled)) {
                    Toast.makeText(ctx, R.string.write_failed, Toast.LENGTH_SHORT).show()
                }
                updateControls()
                updateStatus()
                false
            }
            limitSwitch -> {
                val enabled = newValue as Boolean
                val level = BatteryController.prefs(ctx)
                    .getInt(BatteryController.KEY_LIMIT_LEVEL, BatteryController.DEFAULT_LIMIT)
                BatteryController.applyLimit(ctx, enabled, level)
                updateControls()
                updateStatus()
                false
            }
            limitSlider -> {
                val level = newValue as Int
                BatteryController.applyLimit(ctx, true, level)
                updateStatus()
                true
            }
            bypassSwitch -> {
                val enabled = newValue as Boolean
                if (!BatteryController.applyBypass(ctx, enabled)) {
                    Toast.makeText(ctx, R.string.write_failed, Toast.LENGTH_SHORT).show()
                }
                updateControls()
                updateStatus()
                false
            }
            currentLimitSlider -> {
                val ok = BatteryController.applyCurrentLimit(ctx, newValue as Int)
                if (!ok) updateControls()
                ok
            }
            applyOnBootSwitch -> {
                BatteryController.setApplyOnBoot(ctx, newValue as Boolean)
                true
            }
            else -> false
        }
    }
}
