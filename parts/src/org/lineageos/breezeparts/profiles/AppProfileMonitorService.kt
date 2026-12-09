// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.profiles

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.Service
import android.app.TaskStackListener
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.IPowerManager
import android.os.PowerManager
import android.os.ServiceManager
import android.provider.Settings
import android.util.Log
import kotlin.math.roundToInt
import org.lineageos.breezeparts.PreviewMode
import org.lineageos.breezeparts.gpumanager.GpuManagerUtils
import org.lineageos.breezeparts.kernelmanager.KernelManagerUtils

class AppProfileMonitorService : Service() {

    private lateinit var prefs: AppProfilePrefs
    private lateinit var power: PowerManager
    private lateinit var displayManager: DisplayManager
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val gpuUtils = GpuManagerUtils()

    private var activeRefreshRate: Int = 0
    private var savedMinRefresh: Float? = null
    private var savedPeakRefresh: Float? = null

    private var activeThermal: ThermalProfile = ThermalProfile.DEFAULT
    private var fixedPerfApplied = false
    private var savedSconfig: Int? = null

    private val taskStackListener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            handler.post { evaluateForeground(null) }
        }

        override fun onTaskMovedToFront(taskInfo: ActivityManager.RunningTaskInfo) {
            val pkg = taskInfo.topActivity?.packageName
            handler.post { evaluateForeground(pkg) }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> handler.post {
                    restoreRefreshRate()
                    restoreThermalProfile()
                }
                Intent.ACTION_SCREEN_ON -> handler.post { evaluateForeground(null) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        PreviewMode.init(this)
        prefs = AppProfilePrefs(this)
        power = getSystemService(PowerManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        thread = HandlerThread(TAG).apply { start() }
        handler = Handler(thread.looper)

        runCatching {
            ActivityTaskManager.getService().registerTaskStackListener(taskStackListener)
        }.onFailure { Log.w(TAG, "registerTaskStackListener failed", it) }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)

        handler.post { evaluateForeground(null) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.post { evaluateForeground(null) }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching {
            ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener)
        }
        runCatching { unregisterReceiver(screenReceiver) }
        handler.post {
            restoreRefreshRate()
            restoreThermalProfile()
        }
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun evaluateForeground(hintPkg: String?) {
        val rrOn = prefs.refreshRateEnabled
        val thermalOn = prefs.thermalEnabled
        if (!rrOn && !thermalOn) {
            restoreRefreshRate()
            restoreThermalProfile()
            stopSelf()
            return
        }
        if (!power.isInteractive) {
            restoreRefreshRate()
            restoreThermalProfile()
            return
        }

        val foreground = hintPkg ?: focusedPackageName()

        if (rrOn && foreground != null) {
            val targetHz = prefs.getAppRefreshRate(foreground)
            if (targetHz > 0) applyRefreshRate(targetHz) else restoreRefreshRate()
        } else {
            restoreRefreshRate()
        }

        if (thermalOn && foreground != null) {
            val targetProfile = prefs.getAppThermalProfile(foreground)
            if (targetProfile != ThermalProfile.DEFAULT) {
                applyThermalProfile(targetProfile)
            } else {
                restoreThermalProfile()
            }
        } else {
            restoreThermalProfile()
        }
    }

    private fun focusedPackageName(): String? = runCatching {
        ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName
    }.getOrNull()

    private fun exactRateFor(targetHz: Int): Float {
        val modes = runCatching { displayManager.getDisplay(0)?.supportedModes }.getOrNull()
        val match = modes?.firstOrNull { it.refreshRate.roundToInt() == targetHz }
        return match?.refreshRate ?: targetHz.toFloat()
    }

    private fun applyRefreshRate(hz: Int) {
        if (activeRefreshRate == hz) return
        val resolver = contentResolver
        if (savedMinRefresh == null) {
            savedMinRefresh = Settings.System.getFloat(resolver, MIN_REFRESH, -1f)
            savedPeakRefresh = Settings.System.getFloat(resolver, PEAK_REFRESH, -1f)
        }
        val exact = exactRateFor(hz)
        runCatching {
            Settings.System.putFloat(resolver, MIN_REFRESH, exact)
            Settings.System.putFloat(resolver, PEAK_REFRESH, exact)
            activeRefreshRate = hz
        }
    }

    private fun restoreRefreshRate() {
        if (activeRefreshRate == 0) return
        val resolver = contentResolver
        runCatching {
            savedMinRefresh?.let { restoreFloatSetting(resolver, MIN_REFRESH, it) }
            savedPeakRefresh?.let { restoreFloatSetting(resolver, PEAK_REFRESH, it) }
        }
        savedMinRefresh = null
        savedPeakRefresh = null
        activeRefreshRate = 0
    }

    private fun restoreFloatSetting(resolver: ContentResolver, key: String, value: Float) {
        if (value < 0f) {
            Settings.System.putString(resolver, key, null)
        } else {
            Settings.System.putFloat(resolver, key, value)
        }
    }

    private fun applyThermalProfile(profile: ThermalProfile) {
        if (activeThermal == profile) return
        if (activeThermal == ThermalProfile.DEFAULT) {
            savedSconfig = XiaomiThermal.readSconfig()
        }

        XiaomiThermal.writeSconfig(profile.sconfigValue)

        when (profile) {
            ThermalProfile.BATTERY -> {
                setFixedPerformance(false)
                capBigCluster("1516800")
                capGpu("490000000")
            }
            ThermalProfile.BROWSER -> {
                setFixedPerformance(false)
                capBigCluster("1843200")
                resetGpuMax()
            }
            ThermalProfile.VIDEO -> {
                setFixedPerformance(false)
                capBigCluster("1651200")
                capGpu("490000000")
            }
            ThermalProfile.CAMERA -> {
                setFixedPerformance(false)
                capBigCluster("1843200")
                capGpu("650000000")
            }
            ThermalProfile.GAMING -> {
                setFixedPerformance(false)
                resetCpuMax()
                resetGpuMax()
            }
            ThermalProfile.BENCHMARK -> {
                resetCpuMax()
                resetGpuMax()
                setFixedPerformance(true)
            }
            ThermalProfile.DEFAULT -> {
                restoreThermalProfile()
                return
            }
        }
        activeThermal = profile
    }

    private fun restoreThermalProfile() {
        if (activeThermal == ThermalProfile.DEFAULT) return
        if (fixedPerfApplied) setFixedPerformance(false)
        resetCpuMax()
        resetGpuMax()
        XiaomiThermal.writeSconfig(savedSconfig ?: prefs.globalThermalMode)
        savedSconfig = null
        activeThermal = ThermalProfile.DEFAULT
    }

    private fun capBigCluster(targetKhz: String) {
        val big = KernelManagerUtils.getClusters().lastOrNull() ?: return
        val avail = KernelManagerUtils.getAvailableFrequencies(big.policy).orEmpty()
        val chosen = avail.firstOrNull { (it.toLongOrNull() ?: 0L) >= (targetKhz.toLongOrNull() ?: 0L) }
            ?: avail.lastOrNull() ?: return
        KernelManagerUtils.setMaxFrequency(big.policy, chosen)
    }

    private fun resetCpuMax() {
        for (c in KernelManagerUtils.getClusters()) {
            KernelManagerUtils.getAvailableFrequencies(c.policy)?.lastOrNull()?.let {
                KernelManagerUtils.setMaxFrequency(c.policy, it)
            }
        }
    }

    private fun capGpu(targetHz: String) {
        val avail = gpuUtils.getAvailableFrequencies().orEmpty()
        val chosen = avail.firstOrNull { (it.toLongOrNull() ?: 0L) >= (targetHz.toLongOrNull() ?: 0L) }
            ?: avail.lastOrNull() ?: return
        gpuUtils.setMaxFrequency(chosen)
    }

    private fun resetGpuMax() {
        gpuUtils.getAvailableFrequencies()?.lastOrNull()?.let { gpuUtils.setMaxFrequency(it) }
    }

    private fun setFixedPerformance(enabled: Boolean) {
        runCatching {
            IPowerManager.Stub.asInterface(ServiceManager.getService(Context.POWER_SERVICE))
                .setPowerMode(MODE_FIXED_PERFORMANCE, enabled)
            fixedPerfApplied = enabled
        }
    }

    companion object {
        private const val TAG = "AppProfileMonitor"
        private const val MODE_FIXED_PERFORMANCE = 3
        private const val MIN_REFRESH = "min_refresh_rate"
        private const val PEAK_REFRESH = "peak_refresh_rate"

        fun syncServiceState(context: Context) {
            if (PreviewMode.isActive) return
            val prefs = AppProfilePrefs(context)
            val intent = Intent(context, AppProfileMonitorService::class.java)
            if (prefs.refreshRateEnabled || prefs.thermalEnabled) {
                runCatching { context.startService(intent) }
            } else {
                runCatching { context.stopService(intent) }
            }
        }
    }
}
