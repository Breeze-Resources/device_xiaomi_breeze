// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts

import android.content.Context

/**
 * Interactive preview fallback used only when running the standalone `.test`
 * package without system UID or kernel sysfs access. Never active in production.
 */
object PreviewMode {
    @Volatile
    var isActive: Boolean = false
        private set

    fun init(context: Context) {
        isActive = context.applicationInfo.packageName.endsWith(".test")
    }

    var nightCharging: Boolean = false
    var bypassCharging: Boolean = false
    var thermalSconfig: Int = 0
    var thermalBoost: Boolean = false
    var thermalBalance: Boolean = false
    var gripMode: String = "0"
    var dt2w: Boolean = true
    var gpuMinFreq: String = "355000000"
    var gpuMaxFreq: String = "940000000"
    var gpuGov: String = "msm-adreno-tz"
    var gpuBusSplit: Boolean = true
    val cpuMinFreq: MutableMap<Int, String> = mutableMapOf(0 to "691200", 6 to "806400")
    val cpuMaxFreq: MutableMap<Int, String> = mutableMapOf(0 to "1804800", 6 to "2208000")
    val cpuGov: MutableMap<Int, String> = mutableMapOf(0 to "walt", 6 to "walt")
    val coreOnline: MutableMap<Int, Boolean> = (0..7).associateWith { true }.toMutableMap()
}
