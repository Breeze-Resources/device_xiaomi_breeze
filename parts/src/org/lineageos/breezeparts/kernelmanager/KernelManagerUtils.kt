// SPDX-License-Identifier: Apache-2.0

package org.lineageos.breezeparts.kernelmanager

import java.io.File
import org.lineageos.breezeparts.PreviewMode

object KernelManagerUtils {
    internal const val DEFAULT_GOVERNOR = "walt"
    const val PREFS_NAME = "kernel_manager_settings"
    const val PREF_GOVERNOR = "governor"
    const val PREF_APPLY_ON_BOOT = "apply_on_boot"

    fun minKey(policy: Int) = "policy${policy}_min_freq"
    fun maxKey(policy: Int) = "policy${policy}_max_freq"
    fun govKey(policy: Int) = "policy${policy}_governor"

    private const val CPU_BASE_PATH = "/sys/devices/system/cpu/cpufreq/policy"
    private const val SCALING_GOVERNOR = "/scaling_governor"
    private const val SCALING_MIN_FREQ = "/scaling_min_freq"
    private const val SCALING_MAX_FREQ = "/scaling_max_freq"
    private const val SCALING_AVAILABLE_GOVERNORS = "/scaling_available_governors"
    private const val SCALING_AVAILABLE_FREQUENCIES = "/scaling_available_frequencies"
    private const val CPU_CPUFREQ_DIR = "/sys/devices/system/cpu/cpufreq"

    private const val MSM_PERF_MIN = "/sys/kernel/msm_performance/parameters/cpu_min_freq"
    private const val MSM_PERF_MAX = "/sys/kernel/msm_performance/parameters/cpu_max_freq"
    private const val FREQ_QOS_MAX = Int.MAX_VALUE.toLong()

    private val PREVIEW_LITTLE_FREQS = arrayOf("691200", "940800", "1190400", "1516800", "1804800")
    private val PREVIEW_BIG_FREQS = arrayOf("806400", "1171200", "1516800", "1843200", "2208000")
    private val PREVIEW_GOVS = arrayOf("walt", "schedutil", "performance", "powersave")

    data class Cluster(
        val policy: Int,
        val cores: List<Int>,
        val kind: String,
        val label: String,
    )

    private fun hasMsmPerf(): Boolean =
        File(MSM_PERF_MIN).exists() && File(MSM_PERF_MAX).exists()

    private fun clusterForPolicy(policy: Int): Cluster? =
        getClusters().firstOrNull { it.policy == policy }

    private fun cpuMap(cores: List<Int>, khz: Long): String =
        cores.joinToString(" ") { "$it:$khz" }

    private fun parseCpuMap(raw: String?, cpu: Int): Long? {
        if (raw.isNullOrBlank()) return null
        for (tok in raw.trim().split(Regex("\\s+"))) {
            val colon = tok.indexOf(':')
            if (colon <= 0) continue
            val id = tok.substring(0, colon).toIntOrNull() ?: continue
            if (id == cpu) return tok.substring(colon + 1).toLongOrNull()
        }
        return null
    }

    fun getClusters(): List<Cluster> {
        val policies = runCatching {
            File(CPU_CPUFREQ_DIR)
                .listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
                ?.mapNotNull { it.name.removePrefix("policy").toIntOrNull() }
                ?.sorted()
        }.getOrNull().orEmpty()

        if (policies.isEmpty()) {
            if (PreviewMode.isActive) {
                return listOf(
                    Cluster(0, (0..5).toList(), "Little", "Little (CPU 0-5)"),
                    Cluster(6, (6..7).toList(), "Big", "Big (CPU 6-7)"),
                )
            }
            return listOf(Cluster(0, listOf(0), "Little", "Little (CPU 0)"))
        }

        return policies.map { policy ->
            val cores = runCatching {
                File("$CPU_BASE_PATH$policy/related_cpus").readText()
                    .trim()
                    .split(Regex("\\s+"))
                    .mapNotNull { it.toIntOrNull() }
            }.getOrDefault(emptyList()).ifEmpty { listOf(policy) }

            val kind = kindFor(cores, policy, policy == policies.last())
            val label = labelFor(cores, policy, kind)
            Cluster(policy, cores, kind, label)
        }
    }

    private fun kindFor(cores: List<Int>, policy: Int, isTop: Boolean): String {
        if (policy == 0) return "Little"
        if (cores.size == 1 && isTop) return "Prime"
        return "Big"
    }

    private fun labelFor(cores: List<Int>, policy: Int, kind: String): String {
        if (cores.size <= 1) return "$kind (CPU $policy)"
        val sequential = cores.zipWithNext().all { (a, b) -> b == a + 1 }
        val span = if (sequential) "${cores.first()}-${cores.last()}" else cores.joinToString(",")
        return "$kind (CPU $span)"
    }

    fun getAvailableFrequencies(cluster: Int): Array<String>? {
        val raw = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_AVAILABLE_FREQUENCIES).readText()
        }.getOrNull()
        val parsed = raw?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }
            ?.sortedBy { it.toLongOrNull() ?: 0L }
            ?.toTypedArray()
        if (!parsed.isNullOrEmpty()) return parsed
        if (PreviewMode.isActive) {
            return if (cluster == 0) PREVIEW_LITTLE_FREQS else PREVIEW_BIG_FREQS
        }
        return null
    }

    fun getAvailableGovernors(cluster: Int): Array<String> {
        val raw = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_AVAILABLE_GOVERNORS).readText()
        }.getOrNull()
        val parsed = raw?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.toTypedArray()
        if (!parsed.isNullOrEmpty()) return parsed
        if (PreviewMode.isActive) return PREVIEW_GOVS
        return emptyArray()
    }

    fun getCurrentGovernor(cluster: Int): String {
        val live = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_GOVERNOR).readText().trim()
        }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.cpuGov[cluster] ?: DEFAULT_GOVERNOR
        return DEFAULT_GOVERNOR
    }

    fun getCurrentMinFrequency(cluster: Int): String {
        val freqs = getAvailableFrequencies(cluster)?.toList().orEmpty()
        val lowest = freqs.firstOrNull()?.toLongOrNull() ?: 0L
        val highest = freqs.lastOrNull()?.toLongOrNull() ?: Long.MAX_VALUE
        if (hasMsmPerf()) {
            val firstCpu = clusterForPolicy(cluster)?.cores?.firstOrNull() ?: cluster
            val raw = runCatching { File(MSM_PERF_MIN).readText() }.getOrNull()
            val v = parseCpuMap(raw, firstCpu)
            if (v != null) {
                return snapDown(freqs, v.coerceIn(lowest, highest))
            }
        }
        val live = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_MIN_FREQ).readText().trim()
        }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.cpuMinFreq[cluster] ?: freqs.firstOrNull() ?: "0"
        return freqs.firstOrNull() ?: "0"
    }

    fun getCurrentMaxFrequency(cluster: Int): String {
        val freqs = getAvailableFrequencies(cluster)?.toList().orEmpty()
        val lowest = freqs.firstOrNull()?.toLongOrNull() ?: 0L
        val highest = freqs.lastOrNull()?.toLongOrNull() ?: Long.MAX_VALUE
        if (hasMsmPerf()) {
            val firstCpu = clusterForPolicy(cluster)?.cores?.firstOrNull() ?: cluster
            val raw = runCatching { File(MSM_PERF_MAX).readText() }.getOrNull()
            val v = parseCpuMap(raw, firstCpu)
            val effective = if (v == null || v <= 0L || v >= highest) highest else v.coerceIn(lowest, highest)
            return snapDown(freqs, effective)
        }
        val live = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_MAX_FREQ).readText().trim()
        }.getOrNull()
        if (!live.isNullOrEmpty()) return live
        if (PreviewMode.isActive) return PreviewMode.cpuMaxFreq[cluster] ?: freqs.lastOrNull() ?: "0"
        return freqs.lastOrNull() ?: "0"
    }

    private fun snapDown(freqs: List<String>, target: Long): String {
        if (freqs.isEmpty()) return target.toString()
        var best = freqs.first()
        for (f in freqs) {
            val n = f.toLongOrNull() ?: continue
            if (n <= target) best = f
        }
        return best
    }

    fun setGovernor(governor: String) {
        for (cluster in getClusters()) {
            setClusterGovernor(cluster.policy, governor)
        }
    }

    fun setClusterGovernor(cluster: Int, governor: String): Boolean {
        val ok = runCatching {
            File(CPU_BASE_PATH + cluster + SCALING_GOVERNOR).writeText(governor)
            true
        }.getOrDefault(false)
        if (!ok && PreviewMode.isActive) {
            PreviewMode.cpuGov[cluster] = governor
            return true
        }
        return ok
    }

    fun setMinFrequency(cluster: Int, minFreq: String): Boolean {
        val khz = minFreq.toLongOrNull() ?: return false
        var ok = false
        if (hasMsmPerf()) {
            val cores = clusterForPolicy(cluster)?.cores ?: listOf(cluster)
            ok = runCatching {
                File(MSM_PERF_MIN).writeText(cpuMap(cores, khz))
                true
            }.getOrDefault(false)
        }
        if (!ok) {
            ok = runCatching {
                File(CPU_BASE_PATH + cluster + SCALING_MIN_FREQ).writeText(minFreq)
                true
            }.getOrDefault(false)
        }
        if (!ok && PreviewMode.isActive) {
            PreviewMode.cpuMinFreq[cluster] = minFreq
            return true
        }
        return ok
    }

    fun setMaxFrequency(cluster: Int, maxFreq: String): Boolean {
        val khz = maxFreq.toLongOrNull() ?: return false
        var ok = false
        if (hasMsmPerf()) {
            val cores = clusterForPolicy(cluster)?.cores ?: listOf(cluster)
            ok = runCatching {
                File(MSM_PERF_MAX).writeText(cpuMap(cores, khz))
                true
            }.getOrDefault(false)
        }
        if (!ok) {
            ok = runCatching {
                File(CPU_BASE_PATH + cluster + SCALING_MAX_FREQ).writeText(maxFreq)
                true
            }.getOrDefault(false)
        }
        if (!ok && PreviewMode.isActive) {
            PreviewMode.cpuMaxFreq[cluster] = maxFreq
            return true
        }
        return ok
    }

    fun formatFreqKhz(khzStr: String): String {
        val khz = khzStr.toLongOrNull() ?: return khzStr
        return if (khz >= 1_000_000L) {
            String.format("%.2f GHz", khz / 1_000_000.0)
        } else {
            "${khz / 1000L} MHz"
        }
    }

    fun resetToDefaults() {
        setGovernor(DEFAULT_GOVERNOR)
        for (cluster in getClusters()) {
            if (hasMsmPerf()) {
                runCatching { File(MSM_PERF_MAX).writeText(cpuMap(cluster.cores, FREQ_QOS_MAX)) }
                runCatching { File(MSM_PERF_MIN).writeText(cpuMap(cluster.cores, 0L)) }
            }
            val freqs = getAvailableFrequencies(cluster.policy) ?: continue
            freqs.lastOrNull()?.let { setMaxFrequency(cluster.policy, it) }
            freqs.firstOrNull()?.let { setMinFrequency(cluster.policy, it) }
        }
    }
}
