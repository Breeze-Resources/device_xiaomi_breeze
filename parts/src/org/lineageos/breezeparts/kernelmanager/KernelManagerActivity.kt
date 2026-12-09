// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.kernelmanager

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ButtonPreference
import com.android.settingslib.widget.SegmentedButtonPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.io.File
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.corecontrol.CoreControlActivity

class KernelManagerActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    KernelManagerFragment()
                )
                .commit()
        }
    }
}

class KernelManagerFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val clusterIcons = intArrayOf(
        R.drawable.ic_cpu_little,
        R.drawable.ic_cpu_big,
        R.drawable.ic_cpu_prime,
        R.drawable.ic_cpu_prime,
    )

    private var clusters: List<KernelManagerUtils.Cluster> = emptyList()
    private var clusterIndex = 0

    private var clusterPref: SegmentedButtonPreference? = null
    private var cpuMinPref: ListPreference? = null
    private var cpuMaxPref: ListPreference? = null
    private var cpuGovPref: ListPreference? = null
    private var coreControlPref: Preference? = null
    private var applyOnBootPref: SwitchPreferenceCompat? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.kernel_manager_settings, rootKey)

        clusters = KernelManagerUtils.getClusters()
        clusterPref = findPreference("kernel_cpu_cluster")
        cpuMinPref = findPreference("kernel_cpu_min")
        cpuMaxPref = findPreference("kernel_cpu_max")
        cpuGovPref = findPreference("kernel_cpu_governor")
        coreControlPref = findPreference("kernel_core_control")
        applyOnBootPref = findPreference("km_apply_on_boot")

        coreControlPref?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), CoreControlActivity::class.java))
            true
        }

        setupClusterSelector()

        listOfNotNull(cpuMinPref, cpuMaxPref, cpuGovPref, applyOnBootPref).forEach {
            it.onPreferenceChangeListener = this
        }

        findPreference<ButtonPreference>("kernel_reset")?.setOnClickListener {
            val prefs = requireContext().getSharedPreferences(
                KernelManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
            )
            val keepBoot = prefs.getBoolean(KernelManagerUtils.PREF_APPLY_ON_BOOT, false)
            prefs.edit().clear()
                .putBoolean(KernelManagerUtils.PREF_APPLY_ON_BOOT, keepBoot)
                .apply()
            KernelManagerUtils.resetToDefaults()
            updateUi()
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    private fun setupClusterSelector() {
        val seg = clusterPref ?: return
        if (clusters.size < 2) {
            seg.isVisible = false
            return
        }
        val n = minOf(clusters.size, 4)
        for (i in 0 until 4) {
            if (i < n) {
                seg.setUpButton(i, clusters[i].kind, clusterIcons[i])
            }
            seg.setButtonVisibility(i, i < n)
        }
        seg.setCheckedIndex(clusterIndex)
        seg.setOnButtonClickListener { group, checkedId, isChecked ->
            if (!isChecked) return@setOnButtonClickListener
            val idx = group.indexOfChild(group.findViewById(checkedId))
            if (idx in clusters.indices && idx != clusterIndex) {
                clusterIndex = idx
                updateUi()
            }
        }
    }

    private fun updateUi() {
        if (clusters.isEmpty()) return
        val cluster = clusters[clusterIndex]
        val freqs = KernelManagerUtils.getAvailableFrequencies(cluster.policy)?.toList().orEmpty()

        val minP = cpuMinPref
        val maxP = cpuMaxPref
        if (freqs.isEmpty()) {
            minP?.isEnabled = false
            maxP?.isEnabled = false
            minP?.setSummary(R.string.kernel_value_unavailable)
            maxP?.setSummary(R.string.kernel_value_unavailable)
        } else {
            val entries = freqs.map { KernelManagerUtils.formatFreqKhz(it) }.toTypedArray<CharSequence>()
            val values = freqs.toTypedArray<CharSequence>()
            val curMin = KernelManagerUtils.getCurrentMinFrequency(cluster.policy)
            val curMax = KernelManagerUtils.getCurrentMaxFrequency(cluster.policy)

            minP?.apply {
                this.entries = entries
                this.entryValues = values
                value = curMin
                summary = KernelManagerUtils.formatFreqKhz(curMin)
                dialogTitle = "${getString(R.string.cpu_min_freq_title)} · ${cluster.kind}"
                isEnabled = true
            }
            maxP?.apply {
                this.entries = entries
                this.entryValues = values
                value = curMax
                summary = KernelManagerUtils.formatFreqKhz(curMax)
                dialogTitle = "${getString(R.string.cpu_max_freq_title)} · ${cluster.kind}"
                isEnabled = true
            }
        }

        val govs = KernelManagerUtils.getAvailableGovernors(cluster.policy).toList()
        val curGov = KernelManagerUtils.getCurrentGovernor(cluster.policy)
        cpuGovPref?.apply {
            entries = govs.toTypedArray<CharSequence>()
            entryValues = govs.toTypedArray<CharSequence>()
            value = curGov
            summary = curGov
            dialogTitle = "${getString(R.string.cpu_governor_title)} · ${cluster.kind}"
            isEnabled = govs.isNotEmpty()
        }

        val totalCores = clusters.sumOf { it.cores.size }.coerceAtLeast(1)
        val onlineCores = clusters.sumOf { c ->
            c.cores.count { cpu ->
                val f = File("/sys/devices/system/cpu/cpu$cpu/online")
                when {
                    f.exists() -> runCatching { f.readText().trim() == "1" }.getOrDefault(true)
                    PreviewMode.isActive -> PreviewMode.coreOnline[cpu] != false
                    else -> true
                }
            }
        }
        coreControlPref?.summary = getString(R.string.kernel_core_control_summary, onlineCores, totalCores)

        val prefs = requireContext().getSharedPreferences(
            KernelManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        applyOnBootPref?.isChecked = prefs.getBoolean(KernelManagerUtils.PREF_APPLY_ON_BOOT, false)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val prefs = requireContext().getSharedPreferences(
            KernelManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        val cluster = clusters.getOrNull(clusterIndex) ?: return false
        return when (preference) {
            cpuMinPref -> {
                val freq = newValue as String
                val curMax = KernelManagerUtils.getCurrentMaxFrequency(cluster.policy).toLongOrNull() ?: Long.MAX_VALUE
                if ((freq.toLongOrNull() ?: 0L) > curMax) {
                    KernelManagerUtils.setMaxFrequency(cluster.policy, freq)
                    prefs.edit().putString(KernelManagerUtils.maxKey(cluster.policy), freq).apply()
                }
                if (KernelManagerUtils.setMinFrequency(cluster.policy, freq)) {
                    prefs.edit().putString(KernelManagerUtils.minKey(cluster.policy), freq).apply()
                }
                updateUi()
                false
            }
            cpuMaxPref -> {
                val freq = newValue as String
                val curMin = KernelManagerUtils.getCurrentMinFrequency(cluster.policy).toLongOrNull() ?: 0L
                if ((freq.toLongOrNull() ?: Long.MAX_VALUE) < curMin) {
                    KernelManagerUtils.setMinFrequency(cluster.policy, freq)
                    prefs.edit().putString(KernelManagerUtils.minKey(cluster.policy), freq).apply()
                }
                if (KernelManagerUtils.setMaxFrequency(cluster.policy, freq)) {
                    prefs.edit().putString(KernelManagerUtils.maxKey(cluster.policy), freq).apply()
                }
                updateUi()
                false
            }
            cpuGovPref -> {
                val gov = newValue as String
                if (KernelManagerUtils.setClusterGovernor(cluster.policy, gov)) {
                    prefs.edit().putString(KernelManagerUtils.govKey(cluster.policy), gov).apply()
                }
                updateUi()
                false
            }
            applyOnBootPref -> {
                prefs.edit().putBoolean(KernelManagerUtils.PREF_APPLY_ON_BOOT, newValue as Boolean).apply()
                true
            }
            else -> false
        }
    }
}
