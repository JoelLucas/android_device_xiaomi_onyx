/*
 * SPDX-FileCopyrightText: 2025 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.thermal.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.lineageos.settings.R
import org.lineageos.settings.ui.components.ModernConfirmDialog

// Confirmation dialog for resetting thermal profiles.
@Composable
fun ResetConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ModernConfirmDialog(
        title = stringResource(R.string.thermal_reset),
        message = stringResource(R.string.thermal_reset_message),
        icon = Icons.Rounded.Restore,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

/** Confirmation dialog naming the target app before enabling the unlimited Benchmark profile. */
@Composable
fun BenchmarkConfirmationDialog(
    appLabel: String,
    packageName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ModernConfirmDialog(
        title = stringResource(R.string.thermal_benchmark_confirm_title),
        message = stringResource(
            R.string.thermal_benchmark_confirm_summary,
            appLabel,
            packageName
        ),
        icon = Icons.Rounded.Speed,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}
