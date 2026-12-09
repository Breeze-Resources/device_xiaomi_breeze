// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.refreshrate

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.io.File
import java.util.concurrent.Executors
import java.util.regex.Pattern
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.profiles.AppProfileMonitorService
import org.lineageos.breezeparts.profiles.AppProfilePrefs
import org.lineageos.breezeparts.profiles.loadLaunchableApps

class RefreshRateActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    RefreshRateFragment()
                )
                .commit()
        }
    }
}

class RefreshRateFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var prefs: AppProfilePrefs
    private var measuredFpsPref: Preference? = null
    private var mainSwitch: MainSwitchPreference? = null
    private var appsCategory: PreferenceCategory? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var previewSampleIdx = 0

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.refresh_rate_settings, rootKey)
        prefs = AppProfilePrefs(requireContext())

        measuredFpsPref = findPreference("measured_fps")
        mainSwitch = findPreference("refresh_rate_enable")
        appsCategory = findPreference("refresh_rate_apps")

        measuredFpsPref?.setOnPreferenceClickListener {
            refreshMeasuredFps()
            true
        }

        mainSwitch?.isChecked = prefs.refreshRateEnabled
        mainSwitch?.onPreferenceChangeListener = this
        appsCategory?.isEnabled = prefs.refreshRateEnabled

        loadApps()
    }

    override fun onResume() {
        super.onResume()
        refreshMeasuredFps()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refreshMeasuredFps() {
        val raw = runCatching { File(MEASURED_FPS_NODE).readText().trim() }.getOrNull()
        val matcher = FPS_PATTERN.matcher(raw ?: "")
        if (matcher.matches()) {
            measuredFpsPref?.summary = getString(R.string.measured_fps_summary, matcher.group(1))
        } else if (PreviewMode.isActive) {
            val samples = arrayOf("120.0", "90.0", "60.0")
            val valStr = samples[previewSampleIdx % samples.size]
            previewSampleIdx++
            measuredFpsPref?.summary = getString(R.string.measured_fps_summary, valStr)
        } else {
            measuredFpsPref?.summary = getString(R.string.unavailable)
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        if (preference != mainSwitch) return false
        val isChecked = newValue as Boolean
        prefs.refreshRateEnabled = isChecked
        appsCategory?.isEnabled = isChecked
        AppProfileMonitorService.syncServiceState(requireContext())
        return true
    }

    private fun loadApps() {
        val ctx = requireContext().applicationContext
        val entries = arrayOf<CharSequence>(
            getString(R.string.refresh_rate_auto),
            "60 Hz",
            "90 Hz",
            "120 Hz"
        )
        val entryValues = arrayOf<CharSequence>("0", "60", "90", "120")

        executor.execute {
            val apps = loadLaunchableApps(ctx)
            mainHandler.post {
                val cat = appsCategory ?: return@post
                if (!isAdded) return@post
                cat.removeAll()
                for (app in apps) {
                    val curHz = prefs.getAppRefreshRate(app.pkg)
                    val lp = ListPreference(requireContext()).apply {
                        key = "rr_${app.pkg}"
                        title = app.label
                        icon = app.icon
                        this.entries = entries
                        this.entryValues = entryValues
                        value = curHz.toString()
                        summary = if (curHz == 0) getString(R.string.refresh_rate_auto) else "$curHz Hz"
                        dialogTitle = app.label
                        isPersistent = false
                        setOnPreferenceChangeListener { pref, newVal ->
                            val hz = (newVal as String).toIntOrNull() ?: 0
                            prefs.setAppRefreshRate(app.pkg, hz)
                            pref.summary = if (hz == 0) getString(R.string.refresh_rate_auto) else "$hz Hz"
                            AppProfileMonitorService.syncServiceState(requireContext())
                            true
                        }
                    }
                    cat.addPreference(lp)
                }
            }
        }
    }

    companion object {
        private const val MEASURED_FPS_NODE = "/sys/class/drm/sde-crtc-0/measured_fps"
        private val FPS_PATTERN = Pattern.compile(
            "fps: ([0-9]+\\.[0-9]+) duration:[0-9]+ frame_count:[0-9]+"
        )
    }
}
