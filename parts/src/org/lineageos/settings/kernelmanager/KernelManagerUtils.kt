/*
 * Copyright (C) 2025 KamiKaonashi
 *           (C) 2026 zylhdrXP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager

import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * CPU frequency / governor control.
 *
 * Clusters are discovered at runtime from /sys/devices/system/cpu/cpufreq/policy*,
 * so this works on any number of clusters (onyx has four: 0, 2, 5, 7) instead of
 * assuming a fixed two-cluster topology.
 */
object KernelManagerUtils {
    internal const val DEFAULT_GOVERNOR = "walt"

    private const val CPU_BASE_PATH = "/sys/devices/system/cpu/cpufreq/policy"
    private const val SCALING_GOVERNOR = "/scaling_governor"
    private const val SCALING_MAX_FREQ = "/scaling_max_freq"
    private const val SCALING_AVAILABLE_GOVERNORS = "/scaling_available_governors"
    private const val SCALING_AVAILABLE_FREQUENCIES = "/scaling_available_frequencies"
    private const val SCALING_BOOST_FREQUENCIES = "/scaling_boost_frequencies"
    private const val BOOST = "/boost"
    private const val CPU_CPUFREQ_DIR = "/sys/devices/system/cpu/cpufreq"

    /** One CPU cluster: its policy number, member cores and a display label. */
    data class Cluster(
        val policy: Int,
        val cores: List<Int>,
        val label: String,
    )

    /** Delta-based CPU utilization sample captured from /proc/stat. */
    data class CpuStatSample(
        val totalTime: Long,
        val idleTime: Long,
        val coreTimes: Map<Int, Pair<Long, Long>>,
    ) {
        fun overallUsageSince(prev: CpuStatSample?): Int? {
            prev ?: return null
            return computeUsagePercent(prev.totalTime, prev.idleTime, totalTime, idleTime)
        }

        fun coreUsageSince(prev: CpuStatSample?, cpu: Int): Int? {
            val prevCore = prev?.coreTimes?.get(cpu) ?: return null
            val curCore = coreTimes[cpu] ?: return null
            return computeUsagePercent(prevCore.first, prevCore.second, curCore.first, curCore.second)
        }
    }

    private data class ThermalZone(
        val type: String,
        val tempFile: File,
    )

    private const val PROC_STAT_PATH = "/proc/stat"
    private const val THERMAL_DIR = "/sys/class/thermal"
    private const val THERMAL_FALLBACK_TEMP = "$THERMAL_DIR/thermal_zone0/temp"

    @Volatile
    private var cachedCpuThermalZones: List<ThermalZone>? = null

    /**
     * Discover every cpufreq policy present on the device, ordered by policy number.
     * Falls back to a single policy 0 entry if the directory cannot be read.
     */
    fun getClusters(): List<Cluster> {
        val policies = runCatching {
            File(CPU_CPUFREQ_DIR)
                .listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
                ?.mapNotNull { it.name.removePrefix("policy").toIntOrNull() }
                ?.sorted()
        }.getOrNull().orEmpty()

        if (policies.isEmpty()) {
            return listOf(Cluster(0, listOf(0), "Cluster 0"))
        }

        return policies.map { policy ->
            val cores = runCatching {
                File("$CPU_BASE_PATH$policy/related_cpus").readText()
                    .trim()
                    .split(Regex("\\s+"))
                    .mapNotNull { it.toIntOrNull() }
            }.getOrDefault(emptyList())

            Cluster(policy, cores, labelFor(cores, policy, policy == policies.last()))
        }
    }

    /**
     * Build a human label from the cores in the cluster. The single-core
     * top cluster is Prime, the lowest Little, anything between Big.
     */
    private fun labelFor(cores: List<Int>, policy: Int, isTop: Boolean): String {
        if (cores.isEmpty()) return "Cluster $policy"
        val first = cores.first()
        val last = cores.last()
        val coreRange = if (cores.size == 1) "CPU $first" else "CPU $first-$last"
        val kind = when {
            first == 0 -> "Little"
            isTop && cores.size == 1 -> "Prime"
            else -> "Big"
        }
        return "$kind ($coreRange)"
    }

    fun getAvailableGovernors(): List<String> {
        val clusters = getClusters()
        val firstPolicy = clusters.firstOrNull()?.policy ?: 0
        return runCatching {
            readFile(CPU_BASE_PATH + firstPolicy + SCALING_AVAILABLE_GOVERNORS)
                .trim().split(Regex("\\s+"))
        }.getOrDefault(
            listOf(DEFAULT_GOVERNOR, "schedutil", "performance", "powersave", "ondemand", "conservative")
        )
    }

    fun getAvailableFrequencies(cluster: Int): List<String>? {
        val base = runCatching {
            readFile(CPU_BASE_PATH + cluster + SCALING_AVAILABLE_FREQUENCIES)
                .trim().split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
        }.getOrNull() ?: return null

        // Prime (policy7) exposes boost OPPs (3.01-3.21 GHz) via scaling_boost_frequencies.
        val boostEnabled = runCatching {
            readFile(CPU_BASE_PATH + cluster + BOOST).trim() != "0"
        }.getOrDefault(true)
        val boost = if (boostEnabled) {
            runCatching {
                readFile(CPU_BASE_PATH + cluster + SCALING_BOOST_FREQUENCIES)
                    .trim().split(Regex("\\s+"))
                    .filter { it.isNotEmpty() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        return (base + boost)
            .distinct()
            .sortedBy { it.toLongOrNull() ?: Long.MAX_VALUE }
    }

    fun getCurrentGovernor(cluster: Int): String {
        return runCatching {
            readFile(CPU_BASE_PATH + cluster + SCALING_GOVERNOR).trim()
        }.getOrDefault(DEFAULT_GOVERNOR)
    }

    fun getCurrentMaxFrequency(cluster: Int): String {
        return runCatching {
            readFile(CPU_BASE_PATH + cluster + SCALING_MAX_FREQ).trim()
        }.getOrDefault(getAvailableFrequencies(cluster)?.lastOrNull() ?: "0")
    }

    fun getCoreCurrentFreqKhz(cpu: Int): Long? {
        val onlineFile = File("/sys/devices/system/cpu/cpu$cpu/online")
        if (onlineFile.exists() && runCatching { onlineFile.readText().trim() != "1" }.getOrDefault(false)) {
            return null
        }
        return readPositiveLong("/sys/devices/system/cpu/cpu$cpu/cpufreq/scaling_cur_freq")
            ?: readPositiveLong("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_cur_freq")
    }

    fun getClusterCurrentFreqKhz(cluster: Cluster): Long? {
        for (cpu in cluster.cores) {
            getCoreCurrentFreqKhz(cpu)?.let { return it }
        }
        return readPositiveLong("$CPU_BASE_PATH${cluster.policy}/scaling_cur_freq")
    }

    fun sampleCpuStats(): CpuStatSample? {
        val lines = runCatching { File(PROC_STAT_PATH).readLines() }.getOrNull() ?: return null
        var total = 0L
        var idle = 0L
        val cores = mutableMapOf<Int, Pair<Long, Long>>()
        for (line in lines) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 5) continue
            val tag = parts[0]
            if (tag == "cpu") {
                val parsed = parseProcStatTimes(parts) ?: continue
                total = parsed.first
                idle = parsed.second
            } else if (tag.startsWith("cpu")) {
                val cpuIndex = tag.removePrefix("cpu").toIntOrNull() ?: continue
                val parsed = parseProcStatTimes(parts) ?: continue
                cores[cpuIndex] = parsed
            }
        }
        return if (total > 0L) CpuStatSample(total, idle, cores) else null
    }

    fun getPeakCpuTempCelsius(): Double? {
        val zones = getCpuThermalZones()
        val cpuMax = zones.filter { it.type.startsWith("cpu-") }
            .mapNotNull { parseThermalCelsius(it.tempFile) }
            .maxOrNull()
        if (cpuMax != null) return cpuMax
        return zones.mapNotNull { parseThermalCelsius(it.tempFile) }.maxOrNull()
            ?: parseThermalCelsius(File(THERMAL_FALLBACK_TEMP))
    }

    fun getClusterTempCelsius(cluster: Cluster): Double? {
        val zones = getCpuThermalZones()
        if (zones.isEmpty()) return null
        val firstCore = cluster.cores.firstOrNull() ?: 0
        val prefixes = when {
            firstCore == 0 -> listOf("cpu-0-", "cpuss-0-")
            cluster.cores.size == 1 -> listOf("cpu-2-", "cpu-1-")
            else -> listOf("cpu-1-", "cpu-2-")
        }
        for (prefix in prefixes) {
            val peak = zones.filter { it.type.startsWith(prefix) }
                .mapNotNull { parseThermalCelsius(it.tempFile) }
                .maxOrNull()
            if (peak != null) return peak
        }
        return null
    }

    fun formatTempCelsius(tempCelsius: Double?): String? {
        tempCelsius ?: return null
        return String.format(Locale.US, "%.1f°C", tempCelsius)
    }

    private fun parseProcStatTimes(parts: List<String>): Pair<Long, Long>? {
        val user = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val nice = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        val system = parts.getOrNull(3)?.toLongOrNull() ?: 0L
        val idle = parts.getOrNull(4)?.toLongOrNull() ?: 0L
        val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
        val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
        val softirq = parts.getOrNull(7)?.toLongOrNull() ?: 0L
        val steal = parts.getOrNull(8)?.toLongOrNull() ?: 0L
        val total = user + nice + system + idle + iowait + irq + softirq + steal
        return if (total > 0L) total to (idle + iowait) else null
    }

    private fun getCpuThermalZones(): List<ThermalZone> {
        cachedCpuThermalZones?.let { return it }
        val discovered = runCatching {
            File(THERMAL_DIR)
                .listFiles { f -> f.name.startsWith("thermal_zone") }
                ?.mapNotNull { zoneDir ->
                    val type = runCatching { File(zoneDir, "type").readText().trim() }.getOrNull()
                    if (type != null && (type.startsWith("cpu-") || type.startsWith("cpuss-"))) {
                        val tempFile = File(zoneDir, "temp")
                        if (tempFile.exists()) ThermalZone(type, tempFile) else null
                    } else {
                        null
                    }
                }
                ?.sortedBy { it.type }
                .orEmpty()
        }.getOrDefault(emptyList())
        if (discovered.isNotEmpty()) {
            cachedCpuThermalZones = discovered
        }
        return discovered
    }

    private fun parseThermalCelsius(tempFile: File): Double? {
        val raw = runCatching { tempFile.readText().trim().toLongOrNull() }.getOrNull() ?: return null
        if (raw <= 0L) return null
        return when {
            raw > 1000L -> raw / 1000.0
            raw > 150L -> raw / 10.0
            else -> raw.toDouble()
        }
    }

    private fun readPositiveLong(path: String): Long? =
        runCatching { File(path).readText().trim().toLongOrNull() }.getOrNull()?.takeIf { it > 0L }

    private fun computeUsagePercent(prevTotal: Long, prevIdle: Long, total: Long, idle: Long): Int? {
        val dTotal = total - prevTotal
        val dIdle = idle - prevIdle
        if (dTotal <= 0L) return null
        return ((100.0 * (dTotal - dIdle) / dTotal).roundToInt()).coerceIn(0, 100)
    }

    fun setGovernor(governor: String) {
        for (cluster in getClusters()) {
            runCatching { writeFile(CPU_BASE_PATH + cluster.policy + SCALING_GOVERNOR, governor) }
        }
    }

    fun setMaxFrequency(cluster: Int, maxFreq: String) {
        runCatching { writeFile(CPU_BASE_PATH + cluster + SCALING_MAX_FREQ, maxFreq) }
    }

    fun resetToDefaults() {
        setGovernor(DEFAULT_GOVERNOR)
        for (cluster in getClusters()) {
            val maxFrequency = getAvailableFrequencies(cluster.policy)
                ?.mapNotNull { freq -> freq.toLongOrNull()?.let { it to freq } }
                ?.maxByOrNull { it.first }
                ?.second
                ?: continue
            setMaxFrequency(cluster.policy, maxFrequency)
        }
    }

    private fun readFile(path: String): String {
        return File(path).readText()
    }

    private fun writeFile(path: String, value: String) {
        File(path).writeText(value)
    }
}
