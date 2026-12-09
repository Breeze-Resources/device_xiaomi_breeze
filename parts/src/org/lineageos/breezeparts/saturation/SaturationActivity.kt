/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.lineageos.breezeparts.saturation

import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.os.ServiceManager
import android.util.Log
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ButtonPreference
import com.android.settingslib.widget.SegmentedButtonPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.breezeparts.Constants
import org.lineageos.breezeparts.CustomSeekBarPreference
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.utils.TileUtils

class SaturationActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    SaturationFragment()
                )
                .commit()
        }
    }
}

class SaturationFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private var sliderPref: CustomSeekBarPreference? = null
    private var presetPref: SegmentedButtonPreference? = null

    private val presetValues = intArrayOf(50, 100, 140)
    private val presetLabels = intArrayOf(
        R.string.saturation_preset_natural,
        R.string.saturation_preset_default,
        R.string.saturation_preset_vibrant,
    )
    private val presetIcons = intArrayOf(
        R.drawable.ic_tune,
        R.drawable.ic_saturation_tile,
        R.drawable.ic_fast_charging,
    )

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.saturation_settings, rootKey)

        sliderPref = findPreference("saturation_slider")
        presetPref = findPreference("saturation_presets")

        sliderPref?.onPreferenceChangeListener = this

        presetPref?.let { seg ->
            for (i in presetValues.indices) {
                seg.setUpButton(i, getString(presetLabels[i]), presetIcons[i])
                seg.setButtonVisibility(i, true)
            }
            seg.setOnButtonClickListener { group, checkedId, isChecked ->
                if (!isChecked) return@setOnButtonClickListener
                val idx = group.indexOfChild(group.findViewById(checkedId))
                if (idx in presetValues.indices) {
                    applySaturation(presetValues[idx])
                    sliderPref?.refresh(presetValues[idx])
                }
            }
        }

        findPreference<ButtonPreference>("saturation_add_tile")?.setOnClickListener {
            TileUtils.requestAddTileService(
                requireContext(),
                SaturationTileService::class.java,
                R.string.saturation_title,
                R.drawable.ic_saturation_tile
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext().applicationContext)
        val cur = prefs.getInt(Constants.KEY_SATURATION, DEFAULT_VALUE)
        applySaturation(cur)
        sliderPref?.refresh(cur)
        syncPresetSelection(cur)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        if (preference == sliderPref) {
            val v = (newValue as Int).coerceIn(0, 200)
            applySaturation(v)
            syncPresetSelection(v)
            return true
        }
        return false
    }

    private fun syncPresetSelection(value: Int) {
        val idx = presetValues.indexOf(value)
        if (idx >= 0) {
            presetPref?.setCheckedIndex(idx)
        }
    }

    private fun applySaturation(value: Int) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext().applicationContext)
        prefs.edit().putInt(Constants.KEY_SATURATION, value).apply()
        val sat = if (value == DEFAULT_VALUE) 1.001f else value / 100.0f
        val sf: IBinder = ServiceManager.getService("SurfaceFlinger") ?: return
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken("android.ui.ISurfaceComposer")
            data.writeFloat(sat)
            sf.transact(1022, data, null, 0)
        } catch (e: RemoteException) {
            Log.e(TAG, "Unable to update display saturation", e)
        } finally {
            data.recycle()
        }
    }

    companion object {
        private const val TAG = "SaturationFragment"
        private const val DEFAULT_VALUE = 100
    }
}
