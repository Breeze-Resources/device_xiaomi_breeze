// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import android.os.ServiceManager
import android.util.Log
import androidx.preference.PreferenceManager
import org.lineageos.breezeparts.battery.BatteryController
import org.lineageos.breezeparts.gpumanager.GpuManagerUtils
import org.lineageos.breezeparts.kernelmanager.KernelManagerUtils
import org.lineageos.breezeparts.memory.MemoryTuning
import org.lineageos.breezeparts.profiles.AppProfileMonitorService
import org.lineageos.breezeparts.profiles.AppProfilePrefs
import org.lineageos.breezeparts.profiles.XiaomiThermal
import org.lineageos.breezeparts.touch.TouchSettingsFragment
import org.lineageos.breezeparts.utils.FileUtils

class ApplyOnBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_BOOT_COMPLETED
        ) {
            applyCpuSettings(context)
            applyGpuSettings(context)
            MemoryTuning.apply(context)
            BatteryController.applySaved(context)
            TouchSettingsFragment.applySaved(context)

            val profilePrefs = AppProfilePrefs(context)
            if (profilePrefs.globalThermalMode != 0) {
                XiaomiThermal.writeSconfig(profilePrefs.globalThermalMode)
            }
            AppProfileMonitorService.syncServiceState(context)

            if (action == Intent.ACTION_BOOT_COMPLETED) {
                Handler(Looper.getMainLooper()).postDelayed({
                    applySavedSaturation(context)
                }, 5000L)
            }
        }
    }

    private fun applyCpuSettings(context: Context) {
        val prefs = context.getSharedPreferences(
            KernelManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        if (!prefs.getBoolean(KernelManagerUtils.PREF_APPLY_ON_BOOT, false)) return

        val clusters = KernelManagerUtils.getClusters()
        val legacyGov = prefs.getString(KernelManagerUtils.PREF_GOVERNOR, null)
        for (cluster in clusters) {
            val gov = prefs.getString(KernelManagerUtils.govKey(cluster.policy), legacyGov)
            if (!gov.isNullOrEmpty()) {
                KernelManagerUtils.setClusterGovernor(cluster.policy, gov)
            }
            prefs.getString(KernelManagerUtils.maxKey(cluster.policy), null)
                ?.let { KernelManagerUtils.setMaxFrequency(cluster.policy, it) }
            prefs.getString(KernelManagerUtils.minKey(cluster.policy), null)
                ?.let { KernelManagerUtils.setMinFrequency(cluster.policy, it) }
        }

        val littleCores = clusters.firstOrNull()?.cores.orEmpty()
        for (cluster in clusters) {
            for (cpu in cluster.cores) {
                if (cpu == 0) continue
                val key = "core_${cpu}_online"
                if (!prefs.contains(key)) continue
                val desired = prefs.getBoolean(key, true)
                if (!desired && cpu in littleCores) {
                    val remaining = littleCores.count {
                        it != cpu && (it == 0 || FileUtils.readOneLine("/sys/devices/system/cpu/cpu$it/online")?.trim() == "1")
                    }
                    if (remaining < 1) continue
                }
                FileUtils.writeLine("/sys/devices/system/cpu/cpu$cpu/online", if (desired) "1" else "0")
            }
        }
    }

    private fun applyGpuSettings(context: Context) {
        val prefs = context.getSharedPreferences(
            GpuManagerUtils.PREFS_NAME, Context.MODE_PRIVATE
        )
        if (!prefs.getBoolean(GpuManagerUtils.PREF_APPLY_ON_BOOT, false)) return

        val utils = GpuManagerUtils()
        prefs.getString(GpuManagerUtils.PREF_MAX_FREQ, null)
            ?.let { utils.setMaxFrequency(it) }
        prefs.getString(GpuManagerUtils.PREF_MIN_FREQ, null)
            ?.let { utils.setMinFrequency(it) }
        prefs.getString(GpuManagerUtils.PREF_GOVERNOR, null)
            ?.let { utils.setGovernor(it) }
        utils.setBusSplit(prefs.getBoolean(GpuManagerUtils.PREF_BUS_SPLIT, true))
    }

    private fun applySavedSaturation(context: Context) {
        val sharedPrefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        val seekBarValue = sharedPrefs.getInt(Constants.KEY_SATURATION, 100)
        val saturation = if (seekBarValue == 100) 1.001f else seekBarValue / 100.0f
        val surfaceFlinger: IBinder? = ServiceManager.getService("SurfaceFlinger")
        if (surfaceFlinger != null) {
            try {
                val data = Parcel.obtain()
                data.writeInterfaceToken("android.ui.ISurfaceComposer")
                data.writeFloat(saturation)
                surfaceFlinger.transact(1022, data, null, 0)
                data.recycle()
            } catch (e: RemoteException) {
                Log.e("BreezeParts", "Failed to apply saturation", e)
            }
        }
    }
}
