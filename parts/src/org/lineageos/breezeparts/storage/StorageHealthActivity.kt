/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.lineageos.breezeparts.storage

import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ButtonPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import java.io.File
import java.util.Locale
import org.lineageos.breezeparts.R
import org.lineageos.breezeparts.utils.FileUtils

class StorageHealthActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    StorageHealthFragment()
                )
                .commit()
        }
    }
}

class StorageHealthFragment : SettingsBasePreferenceFragment() {

    private var capacityPref: Preference? = null
    private var ufsInfoPref: Preference? = null
    private var gcButton: ButtonPreference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.storage_health_settings, rootKey)

        capacityPref = findPreference("storage_capacity")
        ufsInfoPref = findPreference("storage_ufs_info")
        gcButton = findPreference("storage_manual_gc")

        val gcNode = activeGcNode()
        gcButton?.isVisible = gcNode != null
        gcButton?.setOnClickListener {
            val node = activeGcNode()
            val ok = node != null && FileUtils.writeLine(node, "1")
            Toast.makeText(
                requireContext(),
                if (ok) R.string.storage_manual_gc_triggered else R.string.storage_manual_gc_failed,
                Toast.LENGTH_SHORT
            ).show()
            updateUi()
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    private fun updateUi() {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        capacityPref?.title = formatGb(used)
        capacityPref?.summary = getString(
            R.string.storage_health_of_total,
            formatGb(total),
            formatGb(free)
        )

        val vendor = readSysfs(UFS_MANUFACTURER)
        val product = readSysfs(UFS_PRODUCT)
        val model = listOfNotNull(vendor, product).joinToString(" ").ifEmpty { "—" }
        val rev = readSysfs(UFS_PRODUCT_REV) ?: "—"
        val eol = formatEol(readSysfs(UFS_EOL_INFO)) ?: "—"
        val lifeA = formatLifeTime(readSysfs(UFS_LIFE_A)) ?: "—"
        val lifeB = formatLifeTime(readSysfs(UFS_LIFE_B)) ?: "—"
        val hidColor = readSysfs(UFS_HID_COLOR) ?: "—"
        val hidVer = readSysfs(UFS_HID_VERSION) ?: "—"

        ufsInfoPref?.summary = String.format(
            Locale.US,
            "Model          %s\nRevision       %s\nPre-EOL        %s\nWear (Type A)  %s\nWear (Type B)  %s\nHID status     %s\nUFSHID version %s",
            model, rev, eol, lifeA, lifeB, hidColor, hidVer
        )
    }

    private fun activeGcNode(): String? =
        listOf(UFS_HID_TRIGGER, UFS_MANUAL_GC).firstOrNull { File(it).canWrite() }

    private fun readSysfs(path: String): String? =
        runCatching { File(path).readText().trim().takeIf { it.isNotEmpty() } }.getOrNull()

    private fun parseHexInt(raw: String?): Int? {
        val s = raw?.trim() ?: return null
        return if (s.startsWith("0x", ignoreCase = true)) {
            s.substring(2).toIntOrNull(16)
        } else {
            s.toIntOrNull()
        }
    }

    private fun formatEol(raw: String?): String? = when (parseHexInt(raw)) {
        1 -> "Normal (<80%)"
        2 -> "Warning (80%+)"
        3 -> "Urgent (90%+)"
        else -> raw
    }

    private fun formatLifeTime(raw: String?): String? {
        val v = parseHexInt(raw) ?: return raw
        return when (v) {
            in 1..10 -> "${(v - 1) * 10}–${v * 10}% used"
            11 -> "Exceeded (>100%)"
            else -> raw
        }
    }

    private fun formatGb(bytes: Long): String =
        String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))

    companion object {
        private const val UFS_BASE = "/sys/devices/platform/soc/1d84000.ufshc"
        private const val UFS_EOL_INFO = "$UFS_BASE/health_descriptor/eol_info"
        private const val UFS_LIFE_A = "$UFS_BASE/health_descriptor/life_time_estimation_a"
        private const val UFS_LIFE_B = "$UFS_BASE/health_descriptor/life_time_estimation_b"
        private const val UFS_MANUFACTURER = "$UFS_BASE/string_descriptors/manufacturer_name"
        private const val UFS_PRODUCT = "$UFS_BASE/string_descriptors/product_name"
        private const val UFS_PRODUCT_REV = "$UFS_BASE/string_descriptors/product_revision"
        private const val UFS_HID_COLOR = "$UFS_BASE/ufshid/color"
        private const val UFS_HID_VERSION = "$UFS_BASE/ufshid/version"
        private const val UFS_HID_TRIGGER = "$UFS_BASE/ufshid/trigger"
        private const val UFS_MANUAL_GC = "$UFS_BASE/manual_gc"
    }
}
