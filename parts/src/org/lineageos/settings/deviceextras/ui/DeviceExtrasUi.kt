@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.lineageos.settings.deviceextras.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.lineageos.settings.R
import org.lineageos.settings.ui.theme.ExpressiveMotion
import org.lineageos.settings.ui.theme.ExpressiveTheme

fun attachDeviceExtrasUi(activity: ComponentActivity, appsOnly: Boolean) {
    activity.enableEdgeToEdge()
    activity.window.isNavigationBarContrastEnforced = false
    val factory = object : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(DeviceExtrasViewModel::class.java))
            @Suppress("UNCHECKED_CAST")
            return DeviceExtrasViewModel(activity.application) as T
        }
    }
    val model = ViewModelProvider(activity, factory)[DeviceExtrasViewModel::class.java]
    activity.lifecycleScope.launch {
        activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                model.refresh()
                delay(2000)
            }
        }
    }
    activity.setContent {
        ExpressiveTheme {
            DeviceExtrasRoot(model, appsOnly, activity::finish)
        }
    }
}

@Composable
private fun DeviceExtrasRoot(model: DeviceExtrasViewModel, appsOnly: Boolean, finish: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (appsOnly) "apps" else "home") }
    val savedPages = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val back: () -> Unit = { if (appsOnly || page == "home") finish() else page = "home" }
    LaunchedEffect(model) {
        model.messages.collect { snackbar.showSnackbar(context.getString(it)) }
    }
    LaunchedEffect(page) { if (page == "apps") model.loadApps() }
    Box(Modifier.fillMaxSize()) {
        ExtrasPageTransition(page, canGoBack = !appsOnly && page != "home", onBack = { page = "home" }) { destination ->
            savedPages.SaveableStateProvider(destination) {
                val pageBack: () -> Unit = { if (page == destination) back() }
                when (destination) {
                    "apps" -> ThermalAppsPage(state, model, pageBack)
                    "thresholds" -> ThermalThresholdsPage(state, model, pageBack)
                    else -> DeviceExtrasHome(state, model, pageBack) { next ->
                        if (page == destination) page = next
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding().imePadding().widthIn(max = 720.dp).padding(12.dp))
    }
}

@Composable
private fun DeviceExtrasHome(
    state: DeviceExtrasState,
    model: DeviceExtrasViewModel,
    back: () -> Unit,
    navigate: (String) -> Unit,
) {
    val scroll = rememberLazyListState()
    ExtrasScaffold(stringResource(R.string.device_title), back, large = true) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter) {
            AnimatedContent(
                targetState = state.loading,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                label = "homeContent",
                transitionSpec = {
                    (fadeIn(ExpressiveMotion.effectsDefault()) +
                        scaleIn(initialScale = 0.96f, animationSpec = ExpressiveMotion.spatialDefault()))
                        .togetherWith(fadeOut(ExpressiveMotion.effectsFast()))
                },
            ) { loading ->
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                } else {
                    LazyColumn(
                        state = scroll,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                    ) {
                        if (state.loadFailed) {
                            item {
                                StatusCard(stringResource(R.string.device_settings_load_error), isError = true) {
                                    FilledTonalButton(
                                        onClick = touchAction(model::retryRefresh), shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Text(stringResource(R.string.device_retry),
                                            style = MaterialTheme.typography.labelLargeEmphasized)
                                    }
                                }
                            }
                        }
                        if (state.thermalSupported) {
                            item {
                                SectionHeading(stringResource(R.string.thermal_limiter_title), state.temperature)
                                SwitchCard(
                                    R.drawable.ic_thermal, stringResource(R.string.thermal_control_title),
                                    if (!state.thermalEnabled) stringResource(R.string.thermal_switch_detail)
                                        else if (state.selectedApps.isEmpty()) state.thermalStatus
                                        else stringResource(R.string.thermal_switch_active_detail, state.thermalStatus),
                                    state.thermalEnabled, !state.saving && !state.loadFailed, last = false,
                                    onChange = model::setThermalEnabled,
                                )
                                Spacer(Modifier.height(ExtrasSegmentedGap))
                                NavigationCard(
                                    R.drawable.ic_thermal_apps, stringResource(R.string.thermal_apps_short_title),
                                    pluralStringResource(R.plurals.thermal_apps_count,
                                        state.selectedApps.size, state.selectedApps.size),
                                    summary = stringResource(R.string.thermal_limiter_apps_summary),
                                    enabled = state.thermalEnabled && !state.saving && !state.loadFailed,
                                ) { navigate("apps") }
                                Spacer(Modifier.height(ExtrasSegmentedGap))
                                NavigationCard(
                                    R.drawable.ic_thermal_temp, stringResource(R.string.thermal_thresholds_short_title),
                                    stringResource(R.string.thermal_thresholds_values, state.warm, state.high, state.critical),
                                    summary = stringResource(R.string.thermal_thresholds_summary),
                                    enabled = state.thermalEnabled && !state.saving && !state.loadFailed, last = true,
                                ) { navigate("thresholds") }
                            }
                        }
                        if (!state.loadFailed && !state.thermalSupported) {
                            item { StatusCard(stringResource(R.string.device_controls_unavailable)) }
                        }
                    }
                }
            }
        }
    }
}
