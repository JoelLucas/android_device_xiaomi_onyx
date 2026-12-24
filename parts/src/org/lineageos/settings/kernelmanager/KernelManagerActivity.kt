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

import android.os.Bundle
import android.widget.Toast
import org.lineageos.settings.PartsComposeActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.ExpressivePageHeading
import org.lineageos.settings.ui.components.ExpressivePolygonShapes
import org.lineageos.settings.ui.components.ExpressiveTopAppBar
import org.lineageos.settings.ui.components.ModernSettingSwitch
import org.lineageos.settings.ui.components.rememberPolygonBadgeShape
import org.lineageos.settings.ui.components.squishable
import org.lineageos.settings.ui.theme.ExpressiveMotion
import org.lineageos.settings.ui.theme.ExpressiveShapes
import org.lineageos.settings.ui.theme.ExpressiveTheme
import org.lineageos.settings.ui.theme.ExpressiveTypography
import org.lineageos.settings.utils.formatFrequencyFromKHz
import org.lineageos.settings.utils.rememberHapticFeedback

class KernelManagerActivity : PartsComposeActivity() {
    private val viewModel: KernelManagerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ExpressiveTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    KernelManagerScreen(
                        viewModel = viewModel,
                        onBackPressed = { finish() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KernelManagerScreen(
    viewModel: KernelManagerViewModel,
    onBackPressed: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val listState = rememberLazyListState()
    val showTitle by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 80
        }
    }
    val context = LocalContext.current
    val haptic = rememberHapticFeedback()
    val scope = rememberCoroutineScope()

    var visible by remember { mutableStateOf(false) }
    var entranceDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(50)
        visible = true
        delay(500)
        entranceDone = true
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setTelemetryActive(true)
                Lifecycle.Event.ON_STOP -> viewModel.setTelemetryActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setTelemetryActive(false)
        }
    }

    Scaffold(
        topBar = {
            ExpressiveTopAppBar(
                title = stringResource(R.string.kernel_manager_title),
                showTitle = showTitle,
                onBack = onBackPressed
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(ExpressiveMotion.FastSpatial) + fadeIn(ExpressiveMotion.effectsFast()),
                exit = scaleOut(ExpressiveMotion.FastSpatial) + fadeOut(ExpressiveMotion.effectsFast())
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        scope.launch { haptic.click() }
                        viewModel.applySettings()
                        Toast.makeText(context, R.string.settings_applied, Toast.LENGTH_SHORT).show()
                    },
                    icon = { Icon(Icons.Default.Check, contentDescription = "Apply") },
                    text = {
                        Text(
                            "Apply Settings",
                            style = ExpressiveTypography.LabelLargeEmphasized
                        )
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = ExpressiveShapes.ShapeLarge,
                    modifier = Modifier.squishable(enabled = true, scaleDown = 0.95f),
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 6.dp,
                        pressedElevation = 6.dp
                    )
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp)
        ) {
            item {
                ExpressivePageHeading(
                    title = stringResource(R.string.kernel_manager_title),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            item(key = "cpu_info") {
                AnimatedEntrance(visible = visible, index = 0, skipAnimation = entranceDone) {
                    CpuInfoCard(
                        usagePercent = state.cpuUsagePercent,
                        tempCelsius = state.cpuTempCelsius,
                        peakFreqKhz = state.peakFreqKhz,
                    )
                }
            }

            item(key = "governor") {
                AnimatedEntrance(visible = visible, index = 1, skipAnimation = entranceDone) {
                    GovernorSelectionCard(
                        governors = state.availableGovernors,
                        currentGovernor = state.currentGovernor,
                        onGovernorSelected = viewModel::updateGovernor
                    )
                }
            }

            itemsIndexed(state.clusters, key = { _, cluster -> cluster.policy }) { index, cluster ->
                AnimatedEntrance(visible = visible, index = index + 2, skipAnimation = entranceDone) {
                    FrequencyClusterCard(
                        title = cluster.label,
                        availableFreqs = cluster.availableFreqs,
                        maxFreq = cluster.maxFreq,
                        currentFreqKhz = cluster.currentFreqKhz,
                        tempCelsius = cluster.tempCelsius,
                        iconContainerColor = if (index == 0) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        iconContentColor = if (index == 0) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        onMaxFreqSelected = { viewModel.updateClusterMaxFreq(cluster.policy, it) }
                    )
                }
            }

            item(key = "reset_defaults") {
                AnimatedEntrance(visible = visible, index = state.clusters.size + 2, skipAnimation = entranceDone) {
                    ActionCard(
                        title = "Reset to Defaults",
                        subtitle = "Restore original kernel configurations",
                        icon = Icons.Default.Refresh,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        onClick = {
                            viewModel.resetSettings()
                            Toast.makeText(context, R.string.settings_reset, Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            item(key = "apply_on_boot") {
                AnimatedEntrance(visible = visible, index = state.clusters.size + 3, skipAnimation = entranceDone) {
                    ModernSettingSwitch(
                        title = stringResource(R.string.apply_on_boot_title),
                        subtitle = stringResource(R.string.apply_on_boot_summary),
                        checked = state.applyOnBoot,
                        onCheckedChange = viewModel::setApplyOnBoot,
                        modifier = Modifier.squishable(enabled = true, scaleDown = 0.985f)
                    )
                }
            }
        }
    }
}

@Composable
fun CpuInfoCard(
    usagePercent: Int?,
    tempCelsius: Double?,
    peakFreqKhz: Long?,
) {
    val usageText = usagePercent?.let { "$it%" } ?: "--"
    val tempText = KernelManagerUtils.formatTempCelsius(tempCelsius) ?: "--"
    val freqText = peakFreqKhz?.let { formatFrequencyFromKHz(it.toString()) } ?: "--"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .squishable(enabled = true, scaleDown = 0.985f),
        shape = ExpressiveShapes.ShapeExtraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(rememberPolygonBadgeShape(ExpressivePolygonShapes.KernelPolygon))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = stringResource(R.string.kernel_manager_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.cpu_status_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = 1.dp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CpuMetricColumn(stringResource(R.string.cpu_usage_title), usageText)
                CpuMetricColumn(stringResource(R.string.cpu_temp_title), tempText)
                CpuMetricColumn(stringResource(R.string.cpu_peak_freq_title), freqText)
            }
        }
    }
}

@Composable
private fun CpuMetricColumn(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(ExpressiveMotion.spatialFast(), initialScale = 0.94f))
                    .togetherWith(fadeOut(ExpressiveMotion.effectsFast()))
            },
            label = "cpu_metric_anim"
        ) { targetValue ->
            Text(
                text = targetValue,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun AnimatedEntrance(
    visible: Boolean,
    index: Int,
    skipAnimation: Boolean = false,
    content: @Composable () -> Unit
) {
    if (skipAnimation) {
        content()
        return
    }
    var itemVisible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            delay(index * 50L)
            itemVisible = true
        } else {
            itemVisible = false
        }
    }

    AnimatedVisibility(
        visible = itemVisible,
        enter = slideInVertically(
            initialOffsetY = { 32 },
            animationSpec = ExpressiveMotion.spatialFast()
        ) + fadeIn(animationSpec = ExpressiveMotion.effectsFast())
    ) {
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GovernorSelectionCard(
    governors: List<String>,
    currentGovernor: String,
    onGovernorSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = rememberHapticFeedback()
    val scope = rememberCoroutineScope()

    val containerColor by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceBright,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "govColor"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(ExpressiveMotion.spatialDefault()),
        shape = ExpressiveShapes.ShapeExtraLarge,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(rememberPolygonBadgeShape(ExpressivePolygonShapes.ThermalPolygon))
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = "CPU Governor",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AnimatedContent(targetState = currentGovernor, label = "govAnim") { gov ->
                        Text(
                            text = "Active: $gov",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it }
            ) {
                OutlinedTextField(
                    value = currentGovernor,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Select Governor") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    shape = ExpressiveShapes.ShapeLarge
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    governors.forEach { gov ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = gov,
                                    style = if (gov == currentGovernor) ExpressiveTypography.LabelLargeEmphasized else MaterialTheme.typography.bodyMedium,
                                    color = if (gov == currentGovernor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = {
                                scope.launch { haptic.click() }
                                onGovernorSelected(gov)
                                expanded = false
                            },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrequencyClusterCard(
    title: String,
    availableFreqs: List<String>,
    maxFreq: String,
    currentFreqKhz: Long? = null,
    tempCelsius: Double? = null,
    iconContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    iconContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    onMaxFreqSelected: (String) -> Unit
) {
    val liveSummary = listOfNotNull(
        currentFreqKhz?.let { formatFrequencyFromKHz(it.toString()) },
        KernelManagerUtils.formatTempCelsius(tempCelsius),
    ).joinToString(" · ")

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(ExpressiveMotion.spatialDefault()),
        shape = ExpressiveShapes.ShapeExtraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(rememberPolygonBadgeShape(ExpressivePolygonShapes.CoreControlPolygon))
                        .background(iconContainerColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        tint = iconContentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (liveSummary.isNotEmpty()) {
                        Text(
                            text = liveSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            FrequencySelector(
                modifier = Modifier.fillMaxWidth(),
                label = "Max",
                currentFreq = maxFreq,
                availableFreqs = availableFreqs,
                onFreqSelected = onMaxFreqSelected
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrequencySelector(
    modifier: Modifier = Modifier,
    label: String,
    currentFreq: String,
    availableFreqs: List<String>,
    onFreqSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = rememberHapticFeedback()
    val scope = rememberCoroutineScope()

    val displayFreq = formatFrequencyFromKHz(currentFreq, emptyFallback = "Unknown")

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = {
            if (!expanded) scope.launch { haptic.tick() }
            expanded = it
        },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = displayFreq,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, maxLines = 1) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            singleLine = true,
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(
                focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
            ),
            shape = ExpressiveShapes.ShapeLarge
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            availableFreqs.forEach { freq ->
                val freqDisplay = formatFrequencyFromKHz(freq)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = freqDisplay,
                            style = if (freq == currentFreq) ExpressiveTypography.LabelLargeEmphasized else MaterialTheme.typography.bodyMedium,
                            color = if (freq == currentFreq) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        scope.launch { haptic.click() }
                        onFreqSelected(freq)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

@Composable
fun ActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    val haptic = rememberHapticFeedback()
    val scope = rememberCoroutineScope()

    Surface(
        onClick = {
            scope.launch { haptic.click() }
            onClick()
        },
        shape = ExpressiveShapes.ShapeExtraLarge,
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .squishable(enabled = true, scaleDown = 0.985f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.8f)
                )
            }
        }
    }
}