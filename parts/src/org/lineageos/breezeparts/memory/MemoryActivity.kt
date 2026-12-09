/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.lineageos.breezeparts.memory

import android.content.Context
import android.os.Bundle
import android.os.SystemProperties
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ButtonPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.io.File
import java.util.Locale
import org.lineageos.breezeparts.CustomSeekBarPreference
import org.lineageos.breezeparts.R

class MemoryActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    MemoryFragment()
                )
                .commit()
        }
    }
}

object MemoryTuning {
    const val PREFS = "memory_tuning"
    const val KEY_SWAPPINESS = "swappiness"
    const val KEY_CACHE_PRESSURE = "vfs_cache_pressure"
    const val PROP_SWAPPINESS = "sys.parts.mem.swappiness"
    const val PROP_CACHE_PRESSURE = "sys.parts.mem.cache"
    const val DEFAULT_SWAPPINESS = 100
    const val DEFAULT_CACHE_PRESSURE = 100

    fun apply(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_SWAPPINESS)) {
            SystemProperties.set(
                PROP_SWAPPINESS,
                prefs.getInt(KEY_SWAPPINESS, DEFAULT_SWAPPINESS).toString()
            )
        }
        if (prefs.contains(KEY_CACHE_PRESSURE)) {
            SystemProperties.set(
                PROP_CACHE_PRESSURE,
                prefs.getInt(KEY_CACHE_PRESSURE, DEFAULT_CACHE_PRESSURE).toString()
            )
        }
    }
}

class MemoryFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private var statusPref: Preference? = null
    private var swappinessPref: CustomSeekBarPreference? = null
    private var cachePref: CustomSeekBarPreference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.memory_settings, rootKey)

        statusPref = findPreference("memory_status")
        swappinessPref = findPreference("memory_swappiness")
        cachePref = findPreference("memory_cache_pressure")

        swappinessPref?.onPreferenceChangeListener = this
        cachePref?.onPreferenceChangeListener = this

        findPreference<ButtonPreference>("memory_reset")?.setOnClickListener {
            val prefs = requireContext().applicationContext
                .getSharedPreferences(MemoryTuning.PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putInt(MemoryTuning.KEY_SWAPPINESS, MemoryTuning.DEFAULT_SWAPPINESS)
                .putInt(MemoryTuning.KEY_CACHE_PRESSURE, MemoryTuning.DEFAULT_CACHE_PRESSURE)
                .apply()
            MemoryTuning.apply(requireContext())
            updateUi()
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    private fun updateUi() {
        val prefs = requireContext().applicationContext
            .getSharedPreferences(MemoryTuning.PREFS, Context.MODE_PRIVATE)
        swappinessPref?.refresh(
            prefs.getInt(MemoryTuning.KEY_SWAPPINESS, MemoryTuning.DEFAULT_SWAPPINESS)
        )
        cachePref?.refresh(
            prefs.getInt(MemoryTuning.KEY_CACHE_PRESSURE, MemoryTuning.DEFAULT_CACHE_PRESSURE)
        )

        val memTotal = meminfoKb("MemTotal")
        val memAvail = meminfoKb("MemAvailable")
        val swapTotal = meminfoKb("SwapTotal")
        val swapFree = meminfoKb("SwapFree")
        val swapUsed = if (swapTotal != null && swapFree != null) swapTotal - swapFree else null
        val algo = zramAlgorithm() ?: "—"
        val ratio = zramRatio() ?: "—"

        statusPref?.summary = String.format(
            Locale.US,
            "RAM total     %s\nRAM available %s\nSwap total    %s\nSwap used     %s\nZRAM algo     %s\nCompression   %s",
            formatMb(memTotal),
            formatMb(memAvail),
            formatMb(swapTotal),
            formatMb(swapUsed),
            algo,
            ratio
        )
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val prefs = requireContext().applicationContext
            .getSharedPreferences(MemoryTuning.PREFS, Context.MODE_PRIVATE)
        val value = newValue as Int
        return when (preference) {
            swappinessPref -> {
                prefs.edit().putInt(MemoryTuning.KEY_SWAPPINESS, value).apply()
                MemoryTuning.apply(requireContext())
                true
            }
            cachePref -> {
                prefs.edit().putInt(MemoryTuning.KEY_CACHE_PRESSURE, value).apply()
                MemoryTuning.apply(requireContext())
                true
            }
            else -> false
        }
    }

    private fun readFile(path: String): String? =
        runCatching { File(path).readText().trim() }.getOrNull()

    private fun meminfoKb(key: String): Long? =
        readFile("/proc/meminfo")
            ?.lineSequence()
            ?.firstOrNull { it.startsWith("$key:") }
            ?.split(Regex("\\s+"))
            ?.getOrNull(1)
            ?.toLongOrNull()

    private fun formatMb(kb: Long?): String = kb?.let { "${it / 1024} MB" } ?: "—"

    private fun zramAlgorithm(): String? =
        readFile("/sys/block/zram0/comp_algorithm")?.let { line ->
            Regex("\\[(.+?)]").find(line)?.groupValues?.get(1) ?: line
        }

    private fun zramRatio(): String? {
        val stat = readFile("/sys/block/zram0/mm_stat")?.split(Regex("\\s+")) ?: return null
        val original = stat.getOrNull(0)?.toLongOrNull() ?: return null
        val compressed = stat.getOrNull(1)?.toLongOrNull() ?: return null
        if (compressed <= 0L) return null
        return String.format(Locale.US, "%.2f : 1", original.toDouble() / compressed)
    }
}
