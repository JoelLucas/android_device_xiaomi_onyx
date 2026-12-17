/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.view.Display
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.ModernSettingActionRow
import org.lineageos.settings.ui.components.connectedItemShape

private const val PEAK = "peak_refresh_rate"
private const val MIN = "min_refresh_rate"
private const val BASELINE = "saved_peak"
private const val APPLIED = "applied_peak"

internal class HubRefreshCap(private val context: Context) {
    private val rules = context.getSharedPreferences("f7_refresh_rules", Context.MODE_PRIVATE)
    private val restore = context.getSharedPreferences("f7_refresh_restore", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    fun readRule(pkg: String): Int = rules.getInt(pkg, 0)

    fun saveRule(pkg: String, hz: Int) {
        rules.edit().apply { if (hz == 0) remove(pkg) else putInt(pkg, hz) }.apply()
    }

    fun rates(): List<Int> {
        val display = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()
        val active = display.mode
        return display.supportedModes.asSequence()
            .filter { it.physicalWidth == active.physicalWidth && it.physicalHeight == active.physicalHeight }
            .map { it.refreshRate.roundToInt() }
            .filter { it in 24..300 }.distinct().sorted().toList()
    }

    // Called only from ThermalService with its state lock held.
    fun sync(foreground: String?) {
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) return
        runCatching {
            val owner = ActivityManager.getCurrentUser() == UserHandle.USER_SYSTEM
            val requested = if (owner && !foreground.isNullOrEmpty()) readRule(foreground) else 0
            val target = requested.takeIf { it > 0 && it in rates() }
            val current = Settings.System.getString(resolver, PEAK)
            val previous = restore.getString(APPLIED, null)
            if (previous != null && !sameRate(current, previous)) {
                // Settings (or another component) changed the peak. Don't clobber that change.
                restore.edit().clear().commit()
                return
            }
            val baseline = if (previous == null) current else restore.getString(BASELINE, null)
            val existingCeiling = baseline?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            val desired = target?.toFloat()?.let { cap ->
                if (existingCeiling == null) cap else minOf(cap, existingCeiling)
            }
            val minimum = Settings.System.getFloat(resolver, MIN, 0f)
            val next = desired?.takeUnless { it + 0.01f < minimum }?.toString()
                ?.takeUnless { sameRate(baseline, it) }
            if (next != null && sameRate(current, next)) return
            // Restore first when changing between two caps. A restart between writes then
            // sees either the prior cap and its journal, or the original user setting.
            if (previous != null) {
                if (!Settings.System.putString(resolver, PEAK, baseline)) return
                if (!restore.edit().clear().commit()) return
            }
            if (next == null) return
            if (!restore.edit().putString(BASELINE, baseline).putString(APPLIED, next).commit()) return
            val written = runCatching { Settings.System.putString(resolver, PEAK, next) }.getOrDefault(false)
            if (!written) restore.edit().clear().commit()
        }.onFailure { Log.w("F7RefreshCap", "Unable to apply or restore refresh cap", it) }
    }

    private fun sameRate(a: String?, b: String?): Boolean {
        if (a == b) return true
        val x = a?.toFloatOrNull() ?: return false
        val y = b?.toFloatOrNull() ?: return false
        return abs(x - y) < 0.01f
    }
}

private data class HubApp(val pkg: String, val label: String)

class HubRefreshActivity : HubToolActivity() {
    override val titleRes = R.string.f7x_refresh_title
    override val summaryRes = R.string.f7x_refresh_summary
    override val iconRes = R.drawable.ic_saturation_tile

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val cap = remember(context) { HubRefreshCap(context) }
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) {
            Text(stringResource(R.string.f7x_refresh_owner))
            return
        }
        val rates = remember(cap) { cap.rates() }
        if (rates.size < 2) {
            Text(stringResource(R.string.f7x_refresh_unavailable))
            return
        }
        var apps by remember { mutableStateOf<List<HubApp>?>(null) }
        var filter by remember { mutableStateOf("") }
        var chosen by remember { mutableStateOf<HubApp?>(null) }
        var selections by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
        LaunchedEffect(context) {
            val result = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                runCatching {
                    pm.queryIntentActivities(launcher, 0)
                        .filter { it.activityInfo.packageName != context.packageName }
                        .distinctBy { it.activityInfo.packageName }
                        .map { HubApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                        .sortedBy { it.label.lowercase() }
                }.getOrDefault(emptyList())
            }
            selections = result.associate { it.pkg to cap.readRule(it.pkg) }
            apps = result
        }
        HubNote(stringResource(R.string.f7x_refresh_note))
        OutlinedTextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            label = { Text(stringResource(R.string.f7x_search)) }, modifier = Modifier.fillMaxWidth(),
        )
        val list = apps
        if (list == null) Text(stringResource(R.string.f7_loading))
        val filtered = list.orEmpty().filter {
            it.label.contains(filter, ignoreCase = true) || it.pkg.contains(filter, ignoreCase = true)
        }
        if (list != null && filtered.isEmpty()) Text(stringResource(R.string.f7x_no_apps))
        // Limit composition cost in the shared scrolling shell; search can reach all apps.
        val visibleApps = filtered.take(40)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            visibleApps.forEachIndexed { index, app ->
                val hz = selections[app.pkg] ?: 0
                val mode = if (hz > 0) stringResource(R.string.f7x_hz, hz)
                    else stringResource(R.string.f7x_system)
                ModernSettingActionRow(
                    title = app.label,
                    summary = mode,
                    shape = connectedItemShape(index, visibleApps.size),
                    onClick = { chosen = app },
                )
            }
        }
        if (filtered.size > 40) Text(stringResource(R.string.f7x_more_apps))
        chosen?.let { app ->
            AlertDialog(
                onDismissRequest = { chosen = null },
                title = { Text(app.label) },
                text = {
                    Column {
                        (listOf(0) + rates).forEach { hz ->
                            TextButton(onClick = {
                                cap.saveRule(app.pkg, hz)
                                selections = selections + (app.pkg to hz)
                                chosen = null
                            }) {
                                Text(if (hz == 0) stringResource(R.string.f7x_system)
                                    else stringResource(R.string.f7x_hz, hz))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton({ chosen = null }) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}
