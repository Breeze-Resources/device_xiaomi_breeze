// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.thermal

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.util.concurrent.Executors
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.profiles.AppProfileMonitorService
import org.lineageos.breezeparts.profiles.AppProfilePrefs
import org.lineageos.breezeparts.profiles.ThermalProfile
import org.lineageos.breezeparts.profiles.XiaomiThermal
import org.lineageos.breezeparts.profiles.loadLaunchableApps

class ThermalProfilesActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    ThermalProfilesFragment()
                )
                .commit()
        }
    }
}

class ThermalProfilesFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var prefs: AppProfilePrefs
    private var globalSconfigPref: ListPreference? = null
    private var boostSwitch: SwitchPreferenceCompat? = null
    private var balanceSwitch: SwitchPreferenceCompat? = null
    private var mainSwitch: MainSwitchPreference? = null
    private var appsCategory: PreferenceCategory? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.thermal_profiles_settings, rootKey)
        prefs = AppProfilePrefs(requireContext())

        globalSconfigPref = findPreference("thermal_global_sconfig")
        boostSwitch = findPreference("thermal_boost")
        balanceSwitch = findPreference("thermal_balance_mode")
        mainSwitch = findPreference("thermal_enable")
        appsCategory = findPreference("thermal_apps")

        val profiles = ThermalProfile.entries
        globalSconfigPref?.apply {
            isVisible = XiaomiThermal.isSconfigAvailable()
            entries = profiles.map { labelFor(it) }.toTypedArray<CharSequence>()
            entryValues = profiles.map { it.sconfigValue.toString() }.toTypedArray<CharSequence>()
            onPreferenceChangeListener = this@ThermalProfilesFragment
        }

        boostSwitch?.apply {
            isVisible = XiaomiThermal.isBoostAvailable()
            onPreferenceChangeListener = this@ThermalProfilesFragment
        }

        balanceSwitch?.apply {
            isVisible = XiaomiThermal.isBalanceAvailable()
            onPreferenceChangeListener = this@ThermalProfilesFragment
        }

        mainSwitch?.isChecked = prefs.thermalEnabled
        mainSwitch?.onPreferenceChangeListener = this
        appsCategory?.isEnabled = prefs.thermalEnabled

        loadApps()
    }

    override fun onResume() {
        super.onResume()
        refreshXiaomiThermalControls()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refreshXiaomiThermalControls() {
        val currentMode = XiaomiThermal.readSconfig()
        val matched = ThermalProfile.fromSconfig(currentMode)
        globalSconfigPref?.apply {
            value = matched.sconfigValue.toString()
            summary = labelFor(matched)
        }
        boostSwitch?.isChecked = XiaomiThermal.readBoost()
        balanceSwitch?.isChecked = XiaomiThermal.readBalance()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        return when (preference) {
            globalSconfigPref -> {
                val mode = (newValue as String).toIntOrNull() ?: 0
                if (XiaomiThermal.writeSconfig(mode)) {
                    prefs.globalThermalMode = mode
                } else {
                    Toast.makeText(requireContext(), R.string.write_failed, Toast.LENGTH_SHORT).show()
                }
                refreshXiaomiThermalControls()
                false
            }
            boostSwitch -> {
                val enabled = newValue as Boolean
                if (!XiaomiThermal.writeBoost(enabled)) {
                    Toast.makeText(requireContext(), R.string.write_failed, Toast.LENGTH_SHORT).show()
                }
                refreshXiaomiThermalControls()
                false
            }
            balanceSwitch -> {
                val enabled = newValue as Boolean
                if (!XiaomiThermal.writeBalance(enabled)) {
                    Toast.makeText(requireContext(), R.string.write_failed, Toast.LENGTH_SHORT).show()
                }
                refreshXiaomiThermalControls()
                false
            }
            mainSwitch -> {
                val isChecked = newValue as Boolean
                prefs.thermalEnabled = isChecked
                appsCategory?.isEnabled = isChecked
                AppProfileMonitorService.syncServiceState(requireContext())
                true
            }
            else -> false
        }
    }

    private fun labelFor(profile: ThermalProfile): String = when (profile) {
        ThermalProfile.DEFAULT -> getString(R.string.thermal_default)
        ThermalProfile.BATTERY -> getString(R.string.kprofiles_mode_battery)
        ThermalProfile.BROWSER -> getString(R.string.thermal_browser)
        ThermalProfile.CAMERA -> getString(R.string.thermal_camera)
        ThermalProfile.VIDEO -> getString(R.string.thermal_video)
        ThermalProfile.GAMING -> getString(R.string.thermal_gaming)
        ThermalProfile.BENCHMARK -> getString(R.string.thermal_benchmark)
    }

    private fun loadApps() {
        val ctx = requireContext().applicationContext
        val profiles = ThermalProfile.entries
        val entries = profiles.map { labelFor(it) }.toTypedArray<CharSequence>()
        val entryValues = profiles.map { it.key }.toTypedArray<CharSequence>()

        executor.execute {
            val apps = loadLaunchableApps(ctx)
            mainHandler.post {
                val cat = appsCategory ?: return@post
                if (!isAdded) return@post
                cat.removeAll()
                for (app in apps) {
                    val cur = prefs.getAppThermalProfile(app.pkg)
                    val lp = ListPreference(requireContext()).apply {
                        key = "thermal_${app.pkg}"
                        title = app.label
                        icon = app.icon
                        this.entries = entries
                        this.entryValues = entryValues
                        value = cur.key
                        summary = labelFor(cur)
                        dialogTitle = app.label
                        isPersistent = false
                        setOnPreferenceChangeListener { pref, newVal ->
                            val chosen = ThermalProfile.fromKey(newVal as String)
                            prefs.setAppThermalProfile(app.pkg, chosen)
                            pref.summary = labelFor(chosen)
                            AppProfileMonitorService.syncServiceState(requireContext())
                            true
                        }
                    }
                    cat.addPreference(lp)
                }
            }
        }
    }
}
