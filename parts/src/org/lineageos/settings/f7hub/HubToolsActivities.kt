/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SELinux
import android.os.SystemProperties
import android.provider.Settings
import android.system.Os
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import com.xiaomi.settings.touch.TouchSamplingRateController
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.settings.PartsComposeActivity
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.ExpressivePageHeading
import org.lineageos.settings.ui.components.ExpressiveTopAppBar
import org.lineageos.settings.ui.components.ModernSettingSwitch
import org.lineageos.settings.ui.components.connectedItemShape
import org.lineageos.settings.ui.theme.ExpressiveTheme

private val chargeUri = Uri.parse("content://dev.fakhrads.bypasscharging.control")

abstract class HubToolActivity : PartsComposeActivity() {
    protected var hubScreenStarted by mutableStateOf(false)
        private set
    protected abstract val titleRes: Int
    protected abstract val summaryRes: Int
    protected abstract val iconRes: Int

    @Composable
    protected abstract fun Content()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ExpressiveTheme {
                val scrollState = rememberScrollState()
                val title = stringResource(titleRes)
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    topBar = {
                        ExpressiveTopAppBar(
                            title = title, showTitle = scrollState.value > 120, onBack = ::finish
                        )
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(padding)
                            .verticalScroll(scrollState)
                            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ExpressivePageHeading(
                            title = title,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                        HubToolBanner(
                            brand = stringResource(R.string.onyx_parts_title),
                            description = stringResource(summaryRes),
                            iconRes = iconRes,
                        )
                        Content()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        hubScreenStarted = true
    }

    override fun onStop() {
        hubScreenStarted = false
        super.onStop()
    }
}

class HubChargeActivity : HubToolActivity() {
    override val titleRes = R.string.f7_charge_title
    override val summaryRes = R.string.f7_charge_summary
    override val iconRes = R.drawable.ic_settings_device

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var data by remember { mutableStateOf<ChargeSnapshot?>(null) }
        var pending by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }

        LaunchedEffect(hubScreenStarted, pending) {
            if (!hubScreenStarted || pending) return@LaunchedEffect
            while (true) {
                data = withContext(Dispatchers.IO) { chargeSnapshot(context) }
                delay(2500)
            }
        }

        val state = data?.state
        val active = state?.getBoolean("active") == true
        val status = when {
            data == null -> R.string.f7_loading
            state == null -> R.string.f7_unavailable
            !state.getBoolean("supported") -> R.string.f7_unsupported
            state.getBoolean("holding") -> R.string.f7_bypass_holding
            active -> R.string.f7_bypass_enabled
            else -> R.string.f7_bypass_disabled
        }
        ModernSettingSwitch(
            title = stringResource(R.string.f7_bypass_title),
            subtitle = stringResource(status),
            checked = active,
            enabled = hubScreenStarted && !pending && state?.getBoolean("supported") == true,
            onCheckedChange = { checked ->
                pending = true
                error = false
                scope.launch {
                    try {
                        error = !withContext(Dispatchers.IO) {
                            runCatching {
                                val args = Bundle().apply { putBoolean("enabled", checked) }
                                context.contentResolver.call(chargeUri, "set_bypass", null, args)
                                    ?.getBoolean("ok") == true
                            }.getOrDefault(false)
                        }
                    } finally {
                        pending = false
                    }
                }
            }
        )
        if (state?.getBoolean("limit_supported") == true) {
            val limit = state.getBoolean("limit_enabled")
            val watts = state.getInt("watts")
            ModernSettingSwitch(
                title = stringResource(R.string.f7x_charge_speed),
                subtitle = if (limit) stringResource(R.string.f7x_charge_limited, watts)
                    else stringResource(R.string.f7x_charge_stock),
                checked = !limit,
                enabled = hubScreenStarted && !pending && watts > 0,
                onCheckedChange = { stock ->
                    pending = true
                    error = false
                    scope.launch {
                        try {
                            error = !withContext(Dispatchers.IO) {
                                runCatching {
                                    val args = Bundle().apply {
                                        putBoolean("enabled", !stock)
                                        putInt("watts", watts)
                                    }
                                    context.contentResolver.call(chargeUri, "set_limit", null, args)
                                        ?.getBoolean("ok") == true
                                }.getOrDefault(false)
                            }
                        } finally {
                            pending = false
                        }
                    }
                },
            )
            HubNote(stringResource(R.string.f7x_charge_note))
        } else if (state != null) {
            HubNote(stringResource(R.string.f7x_charge_speed_unavailable))
        }
        if (error) Text(stringResource(R.string.f7_charge_error), color = MaterialTheme.colorScheme.error)
        val unknown = stringResource(R.string.f7_unavailable)
        HubSurface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.f7_temperature,
                    data?.temperature?.let { stringResource(R.string.f7_deg_c, it) } ?: unknown))
                Text(stringResource(R.string.f7_current,
                    data?.current?.let { stringResource(R.string.f7_milliamps, it) } ?: unknown))
            }
        }
        HubNote(stringResource(R.string.f7_current_note))
        Button({
            val intent = Intent().setComponent(ComponentName(
                "dev.fakhrads.bypasscharging", "dev.fakhrads.bypasscharging.MainActivity"
            ))
            runCatching { startActivity(intent) }.onFailure {
                Toast.makeText(context, R.string.f7_charge_app_unavailable, Toast.LENGTH_SHORT).show()
            }
        }) { Text(stringResource(R.string.f7_charge_open)) }
    }
}

private data class ChargeSnapshot(val state: Bundle?, val temperature: Double?, val current: Double?)

private fun chargeSnapshot(context: Context): ChargeSnapshot {
    val state = runCatching { context.contentResolver.call(chargeUri, "state", null, null) }
        .getOrNull()?.takeIf { it.containsKey("supported") && it.containsKey("active") }
    val temperature = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeUnless { it == Int.MIN_VALUE }?.div(10.0)
    }.getOrNull()
    val current = runCatching {
        context.getSystemService(BatteryManager::class.java)
            ?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.takeUnless { it == Long.MIN_VALUE }?.div(1000.0)
    }.getOrNull()
    return ChargeSnapshot(state, temperature, current)
}

class HubTouchActivity : HubToolActivity() {
    override val titleRes = R.string.f7_touch_title
    override val summaryRes = R.string.f7_touch_summary
    override val iconRes = R.drawable.ic_touch_sampling

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val resolver = context.contentResolver
        val key = TouchSamplingRateController.SETTING_KEY
        val normal = TouchSamplingRateController.RATE_NORMAL
        var rate by remember { mutableStateOf(normal) }
        var error by remember { mutableStateOf(false) }

        fun read() = runCatching { Settings.System.getInt(resolver, key, normal) }.getOrNull()
        DisposableEffect(resolver, hubScreenStarted) {
            if (!hubScreenStarted) return@DisposableEffect onDispose { }
            TouchSamplingRateController.init(context.applicationContext)
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    read()?.let { rate = it }
                }
            }
            val observed = runCatching {
                resolver.registerContentObserver(Settings.System.getUriFor(key), false, observer)
            }.isSuccess
            val value = read()
            error = value == null
            if (value != null) rate = value
            onDispose { if (observed) resolver.unregisterContentObserver(observer) }
        }

        HubNote(stringResource(R.string.f7_touch_note))
        val choices = listOf(
            normal to R.string.touch_sampling_rate_normal,
            TouchSamplingRateController.RATE_240 to R.string.touch_sampling_rate_240,
            TouchSamplingRateController.RATE_480 to R.string.touch_sampling_rate_480,
        )
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            choices.forEachIndexed { index, (value, label) ->
                HubChoiceRow(
                    label = stringResource(label),
                    selected = rate == value,
                    shape = connectedItemShape(index, choices.size),
                ) {
                    val ok = runCatching { Settings.System.putInt(resolver, key, value) }
                        .getOrDefault(false)
                    error = !ok
                    if (ok) read()?.let { rate = it }
                }
            }
        }
        if (error) Text(stringResource(R.string.f7_touch_error), color = MaterialTheme.colorScheme.error)
    }
}

class HubDiagnosticsActivity : HubToolActivity() {
    override val titleRes = R.string.f7_diag_title
    override val summaryRes = R.string.f7_diag_summary
    override val iconRes = R.drawable.ic_scenes

    @Composable
    override fun Content() {
        val context = LocalContext.current
        var report by remember { mutableStateOf("") }
        LaunchedEffect(hubScreenStarted) {
            if (hubScreenStarted) report = withContext(Dispatchers.IO) { diagnostics(context) }
        }
        HubSurface {
            SelectionContainer {
                Text(
                    report.ifBlank { stringResource(R.string.f7_loading) },
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
        Button(
            enabled = report.isNotBlank(),
            onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.onyx_parts_title), report))
            }
        ) { Text(stringResource(R.string.f7_copy_diag)) }
        HubNote(stringResource(R.string.f7_diag_note))
    }
}

private fun diagnostics(context: Context): String = with(context) {
    val unavailable = getString(R.string.f7_unavailable)
    val rom = SystemProperties.get("ro.evolution.version").ifBlank { Build.DISPLAY }
    val kernel = runCatching { Os.uname().release }.getOrDefault(unavailable)
    val selinux = when {
        !SELinux.isSELinuxEnabled() -> "Disabled"
        SELinux.isSELinuxEnforced() -> "Enforcing"
        else -> "Permissive"
    }
    val nodes = listOf(
        "CPU policy0" to "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq",
        "CPU policy2" to "/sys/devices/system/cpu/cpufreq/policy2/scaling_max_freq",
        "CPU policy5" to "/sys/devices/system/cpu/cpufreq/policy5/scaling_max_freq",
        "CPU policy7" to "/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq",
        "GPU (devfreq)" to "/sys/class/kgsl/kgsl-3d0/devfreq/max_freq",
        "GPU (max_gpuclk)" to "/sys/class/kgsl/kgsl-3d0/max_gpuclk",
    )
    buildString {
        appendLine(getString(R.string.onyx_parts_title))
        appendLine("ROM: $rom")
        appendLine("Android: ${Build.VERSION.RELEASE}")
        appendLine("Kernel: $kernel")
        appendLine("SELinux: $selinux")
        appendLine()
        nodes.forEach { (label, path) ->
            val value = runCatching { File(path).readText().trim() }.getOrNull()
                ?.takeIf { it.matches(Regex("[0-9]{1,15}")) } ?: unavailable
            appendLine(String.format(Locale.ROOT, "%s: %s", label, value))
        }
    }.trimEnd()
}
