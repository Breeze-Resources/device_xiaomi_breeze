// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.touch

import android.content.Context
import android.os.Bundle
import android.os.SystemProperties
import android.provider.Settings
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.R

class TouchSettingsActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PreviewMode.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    TouchSettingsFragment()
                )
                .commit()
        }
    }
}

class TouchSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private var gripPref: ListPreference? = null
    private var dt2wPref: SwitchPreferenceCompat? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        PreviewMode.init(requireContext())
        setPreferencesFromResource(R.xml.touch_settings, rootKey)

        gripPref = findPreference("touch_grip_rejection")
        dt2wPref = findPreference("touch_dt2w")

        gripPref?.onPreferenceChangeListener = this
        dt2wPref?.onPreferenceChangeListener = this
    }

    override fun onResume() {
        super.onResume()
        updateControls()
    }

    private fun updateControls() {
        val currentGrip = readGripMode(requireContext())
        gripPref?.apply {
            value = currentGrip
            summary = when (currentGrip) {
                "90" -> getString(R.string.touch_grip_landscape_90)
                "270" -> getString(R.string.touch_grip_landscape_270)
                else -> getString(R.string.touch_grip_portrait)
            }
        }

        val dt2wOn = if (PreviewMode.isActive) {
            PreviewMode.dt2w
        } else {
            Settings.Secure.getInt(
                requireContext().contentResolver,
                Settings.Secure.DOUBLE_TAP_TO_WAKE,
                0
            ) == 1
        }
        dt2wPref?.isChecked = dt2wOn
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        val ctx = requireContext()
        return when (preference) {
            gripPref -> {
                val mode = newValue as String
                applyGripMode(ctx, mode)
                updateControls()
                false
            }
            dt2wPref -> {
                val enabled = newValue as Boolean
                if (PreviewMode.isActive) {
                    PreviewMode.dt2w = enabled
                } else {
                    runCatching {
                        Settings.Secure.putInt(
                            ctx.contentResolver,
                            Settings.Secure.DOUBLE_TAP_TO_WAKE,
                            if (enabled) 1 else 0
                        )
                    }
                }
                true
            }
            else -> false
        }
    }

    companion object {
        private const val PREFS_NAME = "touch_prefs"
        private const val KEY_GRIP = "tp_grip_enable"
        private const val PROP_GRIP = "sys.tp.grip_enable"

        fun readGripMode(context: Context): String {
            if (PreviewMode.isActive) return PreviewMode.gripMode
            val live = SystemProperties.get(PROP_GRIP, "")
            if (live == "0" || live == "90" || live == "270") return live
            return context.applicationContext.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_GRIP, "0") ?: "0"
        }

        fun applyGripMode(context: Context, mode: String) {
            context.applicationContext.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_GRIP, mode).apply()
            if (PreviewMode.isActive) {
                PreviewMode.gripMode = mode
            } else {
                runCatching { SystemProperties.set(PROP_GRIP, mode) }
            }
        }

        fun applySaved(context: Context) {
            val saved = context.applicationContext.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_GRIP, null) ?: return
            runCatching { SystemProperties.set(PROP_GRIP, saved) }
        }
    }
}
