/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.os.PowerManager
import android.os.SystemProperties
import android.os.UserHandle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.connectedItemShape

private const val ZRAM_PROFILE = "persist.sys.f7hub.zram_profile"
private const val DEFAULT_ZRAM_PROFILE = "4g"

private fun selectedZramProfile(): String =
    SystemProperties.get(ZRAM_PROFILE, DEFAULT_ZRAM_PROFILE).let {
        // Preserve the old stock setting as an alias for the ROM default.
        if (it == "stock") DEFAULT_ZRAM_PROFILE else it
    }

class HubZramActivity : HubToolActivity() {
    override val titleRes = R.string.f7x_zram_title
    override val summaryRes = R.string.f7x_zram_summary
    override val iconRes = R.drawable.ic_kernel_manager

    @Composable
    override fun Content() {
        var selected by remember { mutableStateOf(selectedZramProfile()) }
        var configured by remember { mutableStateOf<Double?>(null) }
        var failed by remember { mutableStateOf(false) }
        var offerReboot by rememberSaveable { mutableStateOf(false) }
        var rebooting by remember { mutableStateOf(false) }
        var rebootFailed by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val ownerUser = UserHandle.myUserId() == UserHandle.USER_SYSTEM
        LaunchedEffect(hubScreenStarted) {
            if (hubScreenStarted) {
                selected = selectedZramProfile()
                configured = withContext(Dispatchers.IO) {
                    runCatching {
                        File("/sys/block/zram0/disksize").readText().trim().toLong() / 1073741824.0
                    }.getOrNull()
                }
            }
        }
        val profiles = listOf(
            "2g" to R.string.f7x_zram_2g,
            "4g" to R.string.f7x_zram_4g,
            "8g" to R.string.f7x_zram_8g,
            "12g" to R.string.f7x_zram_12g,
            "16g" to R.string.f7x_zram_16g,
            "32g" to R.string.f7x_zram_32g,
            "64g" to R.string.f7x_zram_64g,
            "off" to R.string.f7x_zram_off,
        )
        val title = profiles.firstOrNull { it.first == selected }?.second ?: R.string.f7x_zram_4g
        HubSurface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.f7x_zram_next, stringResource(title)))
                Text(stringResource(R.string.f7x_zram_current, configured?.let {
                    stringResource(R.string.f7x_gib, it)
                } ?: stringResource(R.string.f7_unavailable)))
            }
        }
        HubNote(stringResource(R.string.f7x_zram_note))
        if (selected == "16g" || selected == "32g" || selected == "64g") {
            HubNote(stringResource(R.string.f7x_zram_large_note))
        }
        if (!ownerUser) HubNote(stringResource(R.string.f7x_refresh_owner))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            profiles.forEachIndexed { index, (profile, label) ->
                HubChoiceRow(
                    label = stringResource(label),
                    selected = profile == selected,
                    enabled = ownerUser && profile != selected,
                    shape = connectedItemShape(index, profiles.size),
                ) {
                    failed = !runCatching {
                        SystemProperties.set(ZRAM_PROFILE, profile)
                        SystemProperties.get(ZRAM_PROFILE) == profile
                    }.getOrDefault(false)
                    if (!failed) {
                        selected = profile
                        rebootFailed = false
                        offerReboot = true
                    }
                }
            }
        }
        if (failed) Text(stringResource(R.string.f7x_zram_error))
        if (ownerUser && offerReboot) {
            AlertDialog(
                onDismissRequest = { if (!rebooting) offerReboot = false },
                title = { Text(stringResource(R.string.f7x_zram_reboot_title)) },
                text = {
                    val message = if (rebootFailed) R.string.f7x_zram_reboot_error
                        else R.string.f7x_zram_reboot_message
                    Text(stringResource(message))
                },
                confirmButton = {
                    TextButton(
                        enabled = !rebooting,
                        onClick = {
                            rebooting = true
                            rebootFailed = false
                            scope.launch {
                                rebootFailed = withContext(Dispatchers.IO) {
                                    runCatching {
                                        checkNotNull(getSystemService(PowerManager::class.java))
                                            .reboot(null)
                                    }.isFailure
                                }
                                if (!rebootFailed) offerReboot = false
                                rebooting = false
                            }
                        },
                    ) { Text(stringResource(R.string.f7x_zram_reboot_now)) }
                },
                dismissButton = {
                    TextButton(enabled = !rebooting, onClick = { offerReboot = false }) {
                        Text(stringResource(R.string.f7x_zram_reboot_later))
                    }
                },
            )
        }
    }
}
