/*
 * Copyright (C) 2026 The LineageOS Project
 *           (C) 2026 zylhdrXP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package org.lineageos.settings.onyxparts

import android.content.Intent
import android.os.SystemProperties
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.launch
import org.lineageos.settings.R
import org.lineageos.settings.corecontrol.CoreControlActivity
import org.lineageos.settings.deviceextras.DeviceExtrasActivity
import org.lineageos.settings.f7hub.HubBatteryHealthActivity
import org.lineageos.settings.f7hub.HubChargeActivity
import org.lineageos.settings.f7hub.HubLiveMonitorActivity
import org.lineageos.settings.f7hub.HubRefreshActivity
import org.lineageos.settings.f7hub.HubZramActivity
import org.lineageos.settings.f7hub.HubTouchActivity
import org.lineageos.settings.f7hub.HubDiagnosticsActivity
import org.lineageos.settings.gpumanager.GpuManagerActivity
import org.lineageos.settings.kernelmanager.KernelManagerActivity
import org.lineageos.settings.saturation.SaturationActivity
import org.lineageos.settings.speaker.ClearSpeakerActivity
import org.lineageos.settings.thermal.ThermalComposeActivity
import org.lineageos.settings.ui.components.ExpressivePageHeading
import org.lineageos.settings.ui.components.ExpressivePolygonShapes
import org.lineageos.settings.ui.components.ExpressiveTopAppBar
import org.lineageos.settings.ui.components.ModernSettingActionRow
import org.lineageos.settings.ui.components.MorphShape
import org.lineageos.settings.ui.components.connectedGridShape
import org.lineageos.settings.ui.components.connectedItemShape
import org.lineageos.settings.ui.components.rememberPolygonBadgeShape
import org.lineageos.settings.ui.components.squishable
import org.lineageos.settings.ui.theme.ExpressiveShapes
import org.lineageos.settings.ui.theme.ExpressiveTheme
import org.lineageos.settings.utils.rememberHapticFeedback

data class OnyxFeature(
    val title: String,
    val summary: String,
    val iconRes: Int,
    val activityClass: Class<*>
)

private fun getSupportedDeviceName(): String? =
    SystemProperties.get("bluetooth.device.default_name").takeIf { it.isNotBlank() }

@Composable
fun OnyxDashboard(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val gpuManager = OnyxFeature(
        stringResource(R.string.gpu_manager_title),
        stringResource(R.string.onyx_gpu_manager_summary),
        R.drawable.ic_gpu_manager,
        GpuManagerActivity::class.java
    )
    val thermalEngine = OnyxFeature(
        stringResource(R.string.thermal_title),
        stringResource(R.string.onyx_thermal_engine_summary),
        R.drawable.ic_thermal_settings,
        ThermalComposeActivity::class.java
    )
    val coreControl = OnyxFeature(
        stringResource(R.string.core_control_title),
        stringResource(R.string.onyx_core_control_summary),
        R.drawable.ic_cpu,
        CoreControlActivity::class.java
    )
    val kernelManager = OnyxFeature(
        stringResource(R.string.kernel_manager_title),
        stringResource(R.string.onyx_kernel_manager_summary),
        R.drawable.ic_kernel_manager,
        KernelManagerActivity::class.java
    )

    val utilities = remember(context) {
        listOf(
            OnyxFeature(
                context.getString(R.string.f7_charge_title),
                context.getString(R.string.f7_charge_summary),
                R.drawable.ic_settings_device,
                HubChargeActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7_touch_title),
                context.getString(R.string.f7_touch_summary),
                R.drawable.ic_touch_sampling,
                HubTouchActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7x_battery_title),
                context.getString(R.string.f7x_battery_summary),
                R.drawable.ic_settings_device,
                HubBatteryHealthActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7x_monitor_title),
                context.getString(R.string.f7x_monitor_summary),
                R.drawable.ic_cpu,
                HubLiveMonitorActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7x_refresh_title),
                context.getString(R.string.f7x_refresh_summary),
                R.drawable.ic_saturation_tile,
                HubRefreshActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7x_zram_title),
                context.getString(R.string.f7x_zram_summary),
                R.drawable.ic_kernel_manager,
                HubZramActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.f7_diag_title),
                context.getString(R.string.f7_diag_summary),
                R.drawable.ic_scenes,
                HubDiagnosticsActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.onyx_display_labs_title),
                context.getString(R.string.onyx_display_labs_summary),
                R.drawable.ic_saturation_tile,
                SaturationActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.clear_speaker_title),
                context.getString(R.string.onyx_clear_speaker_summary),
                R.drawable.ic_clear_speaker,
                ClearSpeakerActivity::class.java
            ),
            OnyxFeature(
                context.getString(R.string.device_extras_title),
                context.getString(R.string.device_extras_summary),
                R.drawable.ic_settings_device,
                DeviceExtrasActivity::class.java
            )
        )
    }

    ExpressiveTheme {
        Scaffold(
            topBar = {
                ExpressiveTopAppBar(
                    title = stringResource(R.string.onyx_parts_title),
                    showTitle = scrollState.value > 120,
                    onBack = onBackPressed
                )
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ExpressivePageHeading(
                    title = stringResource(R.string.onyx_parts_title),
                    subtitle = stringResource(R.string.onyx_parts_summary),
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                HeroBanner(scrollValue = scrollState.value)

                Text(
                    text = stringResource(R.string.onyx_hardware_engines),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        HardwareEngineGridCard(
                            feature = gpuManager,
                            polygon = ExpressivePolygonShapes.GpuPolygon,
                            shape = connectedGridShape(0),
                            modifier = Modifier.weight(1f)
                        )
                        HardwareEngineGridCard(
                            feature = coreControl,
                            polygon = ExpressivePolygonShapes.CoreControlPolygon,
                            shape = connectedGridShape(1),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        HardwareEngineGridCard(
                            feature = kernelManager,
                            polygon = ExpressivePolygonShapes.KernelPolygon,
                            shape = connectedGridShape(2),
                            modifier = Modifier.weight(1f)
                        )
                        HardwareEngineGridCard(
                            feature = thermalEngine,
                            polygon = ExpressivePolygonShapes.ThermalPolygon,
                            shape = connectedGridShape(3),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.onyx_system_utilities),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    utilities.forEachIndexed { index, util ->
                        ModernSettingActionRow(
                            title = util.title,
                            summary = util.summary,
                            iconPainter = painterResource(id = util.iconRes),
                            shape = connectedItemShape(index, utilities.size),
                            modifier = Modifier.squishable(enabled = true, scaleDown = 0.985f),
                            onClick = {
                                context.startActivity(Intent(context, util.activityClass))
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun HeroBanner(scrollValue: Int = 0) {
    val supportedDeviceName = remember { getSupportedDeviceName() }
    val infiniteTransition = rememberInfiniteTransition(label = "hero_banner")

    val morphProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_morph_progress"
    )
    val emblemRotation by infiniteTransition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_emblem_rotation"
    )
    val heroMorph = remember {
        Morph(MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst)
    }
    val parallaxOffset = scrollValue * 0.15f

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .squishable(enabled = true, scaleDown = 0.985f),
        shape = ExpressiveShapes.ShapeExtraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp)
                    .graphicsLayer {
                        translationY = parallaxOffset * 0.25f
                    }
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f),
                    shape = ExpressiveShapes.ShapeSmall
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.onyx_hero_prompt),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.onyx_hero_terminal),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = supportedDeviceName ?: stringResource(R.string.onyx_supported_devices),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringResource(R.string.onyx_system_performance_optimized),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }

            Box(
                modifier = Modifier
                    .size(80.dp)
                    .graphicsLayer {
                        rotationZ = emblemRotation
                        translationY = parallaxOffset * 0.35f
                    }
                    .clip(MorphShape(heroMorph, morphProgress))
                    .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_onyx),
                    contentDescription = stringResource(R.string.onyx_engine_content_description),
                    modifier = Modifier.size(46.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun HardwareEngineGridCard(
    feature: OnyxFeature,
    polygon: RoundedPolygon,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = rememberHapticFeedback()
    val scope = rememberCoroutineScope()

    Card(
        modifier = modifier.squishable(enabled = true, scaleDown = 0.95f),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        onClick = {
            scope.launch { haptic.click() }
            context.startActivity(Intent(context, feature.activityClass))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(rememberPolygonBadgeShape(polygon))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = feature.iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = feature.title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
