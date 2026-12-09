// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.corecontrol

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.kernelmanager.KernelManagerUtils
import org.lineageos.breezeparts.utils.FileUtils

class CoreControlActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    CoreControlFragment()
                )
                .commit()
        }
    }
}

class CoreControlFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val switches = mutableListOf<SwitchPreferenceCompat>()
    private var littleCores: List<Int> = (0..5).toList()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.core_control_settings, rootKey)
        val screen = preferenceScreen
        val clusters = KernelManagerUtils.getClusters()
        clusters.firstOrNull()?.let { if (it.cores.isNotEmpty()) littleCores = it.cores }

        for (cluster in clusters) {
            val cat = PreferenceCategory(requireContext()).apply {
                key = "core_cluster_${cluster.policy}"
                title = cluster.label
            }
            screen.addPreference(cat)

            for (cpu in cluster.cores) {
                val sw = SwitchPreferenceCompat(requireContext()).apply {
                    key = "$KEY_PREFIX$cpu"
                    title = getString(R.string.kernel_core_title, cpu)
                    setIcon(R.drawable.ic_cpu_core)
                    isPersistent = false
                    onPreferenceChangeListener = this@CoreControlFragment
                }
                cat.addPreference(sw)
                switches.add(sw)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateSwitches()
    }

    private fun updateSwitches() {
        for (sw in switches) {
            val cpu = cpuOf(sw)
            val toggleable = isToggleable(cpu)
            val online = isCoreOnline(cpu)
            sw.isChecked = online
            sw.isEnabled = toggleable
            sw.setSummary(
                when {
                    !toggleable -> R.string.kernel_core_always_on
                    online -> R.string.kernel_core_online
                    else -> R.string.kernel_core_offline
                }
            )
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val cpu = cpuOf(preference)
        val desired = newValue as Boolean
        if (!desired && cpu in littleCores) {
            val remaining = littleCores.count { it != cpu && isCoreOnline(it) }
            if (remaining < 1) {
                Toast.makeText(
                    requireContext(),
                    R.string.kernel_core_min_little_toast,
                    Toast.LENGTH_SHORT
                ).show()
                return false
            }
        }
        val path = "/sys/devices/system/cpu/cpu$cpu/online"
        val ok = if (FileUtils.fileExists(path) && FileUtils.writeLine(path, if (desired) "1" else "0")) {
            true
        } else if (PreviewMode.isActive && cpu != 0) {
            PreviewMode.coreOnline[cpu] = desired
            true
        } else {
            false
        }
        if (ok) {
            requireContext().getSharedPreferences(
                KernelManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
            ).edit().putBoolean("core_${cpu}_online", desired).apply()
        }
        updateSwitches()
        return false
    }

    private fun isToggleable(cpu: Int): Boolean =
        cpu != 0 && (FileUtils.fileExists("/sys/devices/system/cpu/cpu$cpu/online") || PreviewMode.isActive)

    private fun isCoreOnline(cpu: Int): Boolean {
        val path = "/sys/devices/system/cpu/cpu$cpu/online"
        if (!FileUtils.fileExists(path)) {
            return if (PreviewMode.isActive) PreviewMode.coreOnline[cpu] != false else true
        }
        return runCatching { FileUtils.readOneLine(path)?.trim() == "1" }.getOrDefault(true)
    }

    private fun cpuOf(pref: Preference): Int =
        pref.key.removePrefix(KEY_PREFIX).toInt()

    companion object {
        private const val KEY_PREFIX = "core_"
    }
}
