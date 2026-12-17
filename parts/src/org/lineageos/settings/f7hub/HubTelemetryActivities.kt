/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.lineageos.settings.R

private const val BATTERY = "/sys/class/power_supply/battery"

private fun readNumber(path: String): Long? =
    runCatching { File(path).bufferedReader().use { it.readLine()?.trim()?.toLongOrNull() } }.getOrNull()

private fun batteryIntent(context: Context): Intent? =
    runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()

private fun Intent?.nonNegative(key: String): Int? =
    this?.getIntExtra(key, -1)?.takeIf { it >= 0 }

private data class BatteryMetrics(
    val cycles: Int?,
    val fullMah: Double?,
    val designMah: Double?,
    val volts: Double?,
    val amps: Double?,
    val degrees: Double?,
)

private fun batteryMetrics(context: Context): BatteryMetrics {
    val battery = batteryIntent(context)
    val bm = context.getSystemService(BatteryManager::class.java)
    return BatteryMetrics(
        battery.nonNegative(BatteryManager.EXTRA_CYCLE_COUNT)
            ?: readNumber("$BATTERY/cycle_count")?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt(),
        readNumber("$BATTERY/charge_full")?.takeIf { it > 0 }?.div(1000.0),
        readNumber("$BATTERY/charge_full_design")?.takeIf { it > 0 }?.div(1000.0),
        battery.nonNegative(BatteryManager.EXTRA_VOLTAGE)?.takeIf { it > 0 }?.div(1000.0),
        runCatching { bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }
            .getOrNull()?.takeUnless { it == Long.MIN_VALUE }?.div(1_000_000.0),
        battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeUnless { it == Int.MIN_VALUE }?.div(10.0),
    )
}

class HubBatteryHealthActivity : HubToolActivity() {
    override val titleRes = R.string.f7x_battery_title
    override val summaryRes = R.string.f7x_battery_summary
    override val iconRes = R.drawable.ic_settings_device

    @Composable
    override fun Content() {
        val context = LocalContext.current
        var sample by remember { mutableStateOf<BatteryMetrics?>(null) }
        LaunchedEffect(hubScreenStarted) {
            if (!hubScreenStarted) return@LaunchedEffect
            while (true) {
                sample = withContext(Dispatchers.IO) { batteryMetrics(context) }
                delay(2500)
            }
        }
        val unknown = stringResource(R.string.f7_unavailable)
        val value = sample
        val percentage = value?.let {
            val full = it.fullMah
            val design = it.designMah
            if (full != null && design != null) full * 100.0 / design else null
        }
        val watts = value?.let { (it.volts ?: return@let null) * (it.amps ?: return@let null) }
        HubMetricRows(
            listOf(
                stringResource(R.string.f7x_health) to
                    (percentage?.let { stringResource(R.string.f7x_pct, it) } ?: unknown),
                stringResource(R.string.f7x_cycles) to (value?.cycles?.toString() ?: unknown),
                stringResource(R.string.f7x_full) to
                    (value?.fullMah?.let { stringResource(R.string.f7x_mah, it) } ?: unknown),
                stringResource(R.string.f7x_design) to
                    (value?.designMah?.let { stringResource(R.string.f7x_mah, it) } ?: unknown),
                stringResource(R.string.f7x_voltage) to
                    (value?.volts?.let { stringResource(R.string.f7x_volts, it) } ?: unknown),
                stringResource(R.string.f7x_power) to
                    (watts?.let { stringResource(R.string.f7x_watts, it) } ?: unknown),
            )
        )
        HubNote(stringResource(R.string.f7x_health_note))
    }
}

private data class ClockMetrics(val cpu: List<Pair<Int, Long?>>, val gpu: Long?, val temp: Double?)

private fun clockMetrics(context: Context): ClockMetrics {
    val cpu = runCatching { File("/sys/devices/system/cpu/cpufreq").listFiles() }.getOrNull()
        .orEmpty().mapNotNull { policy ->
            val n = policy.name.takeIf { it.startsWith("policy") }
                ?.removePrefix("policy")?.toIntOrNull() ?: return@mapNotNull null
            n to readNumber("${policy.path}/scaling_cur_freq")?.takeIf { it > 0 }?.div(1000)
        }.sortedBy { it.first }
    val gpu = readNumber("/sys/class/kgsl/kgsl-3d0/gpuclk")?.takeIf { it > 0 }?.div(1_000_000)
    val temp = batteryIntent(context)?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        ?.takeUnless { it == Int.MIN_VALUE }?.div(10.0)
    return ClockMetrics(cpu, gpu, temp)
}

class HubLiveMonitorActivity : HubToolActivity() {
    override val titleRes = R.string.f7x_monitor_title
    override val summaryRes = R.string.f7x_monitor_summary
    override val iconRes = R.drawable.ic_cpu

    @Composable
    override fun Content() {
        val context = LocalContext.current
        var sample by remember { mutableStateOf<ClockMetrics?>(null) }
        LaunchedEffect(hubScreenStarted) {
            if (!hubScreenStarted) return@LaunchedEffect
            while (true) {
                sample = withContext(Dispatchers.IO) { clockMetrics(context) }
                delay(1500)
            }
        }
        val unknown = stringResource(R.string.f7_unavailable)
        val cpu = sample?.cpu.orEmpty()
        val cpuRows = if (cpu.isEmpty()) listOf("CPU" to unknown) else cpu.map { (policy, mhz) ->
            "CPU policy$policy" to (mhz?.let { stringResource(R.string.f7x_mhz, it) } ?: unknown)
        }
        val gpuValue = sample?.gpu?.let { stringResource(R.string.f7x_mhz, it) } ?: unknown
        HubMetricRows(cpuRows + ("GPU" to gpuValue))
        HubNote(stringResource(R.string.f7_temperature,
            sample?.temp?.let { stringResource(R.string.f7_deg_c, it) } ?: unknown))
    }
}
