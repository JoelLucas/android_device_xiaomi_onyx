/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.os.UserHandle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.connectedItemShape

class HubKProfilesActivity : HubToolActivity() {
    override val titleRes = R.string.f7x_kprofiles_title
    override val summaryRes = R.string.f7x_kprofiles_summary
    override val iconRes = R.drawable.ic_cpu

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val ownerUser = UserHandle.myUserId() == UserHandle.USER_SYSTEM
        var current by remember { mutableStateOf<Int?>(null) }
        var loaded by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<KProfilesController.ApplyResult?>(null) }

        val profiles = listOf(
            R.string.f7x_kprofiles_off,
            R.string.f7x_kprofiles_cool,
            R.string.f7x_kprofiles_battery,
            R.string.f7x_kprofiles_balanced,
            R.string.f7x_kprofiles_performance,
            R.string.f7x_kprofiles_ultra,
        )

        LaunchedEffect(hubScreenStarted, pending) {
            if (!hubScreenStarted || pending) return@LaunchedEffect
            while (true) {
                current = withContext(Dispatchers.IO) { KProfilesController.readMode() }
                loaded = true
                delay(2000)
            }
        }

        val currentLabel = current?.let { stringResource(profiles[it]) }
            ?: stringResource(if (loaded) R.string.f7_unavailable else R.string.f7x_kprofiles_loading)
        HubSurface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.f7x_kprofiles_current, currentLabel))
            }
        }
        HubNote(stringResource(R.string.f7x_kprofiles_note))
        if (!ownerUser) HubNote(stringResource(R.string.f7x_refresh_owner))
        if (loaded && current == null) HubNote(stringResource(R.string.f7x_kprofiles_unavailable))
        if (current == 5) HubNote(stringResource(R.string.f7x_kprofiles_ultra_note))

        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            profiles.forEachIndexed { mode, label ->
                HubChoiceRow(
                    label = stringResource(label),
                    selected = current == mode,
                    enabled = ownerUser && loaded && current != null && !pending,
                    shape = connectedItemShape(mode, profiles.size),
                ) {
                    if (!pending) {
                        pending = true
                        result = null
                        scope.launch {
                            try {
                                val applied = withContext(Dispatchers.IO) {
                                    KProfilesController.setMode(context, mode)
                                }
                                current = withContext(Dispatchers.IO) {
                                    KProfilesController.readMode()
                                }
                                result = applied
                            } finally {
                                pending = false
                            }
                        }
                    }
                }
            }
        }
        when (result) {
            KProfilesController.ApplyResult.FAILED ->
                HubNote(stringResource(R.string.f7x_kprofiles_error))
            KProfilesController.ApplyResult.NOT_SAVED ->
                HubNote(stringResource(R.string.f7x_kprofiles_save_error))
            else -> Unit
        }
    }
}
