/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.utils

import java.util.Locale

private const val HZ_PER_MHZ = 1_000_000L
private const val HZ_PER_GHZ = 1_000_000_000L

/** Format a raw frequency string in Hz into GHz (at 1000 MHz+) or MHz for display. */
fun formatFrequencyFromHz(rawHz: String, emptyFallback: String = rawHz): String {
    val trimmed = rawHz.trim()
    if (trimmed.isEmpty()) return emptyFallback
    val hz = trimmed.toLongOrNull() ?: return trimmed
    return formatHz(hz)
}

/** Format a raw frequency string in kHz into GHz (at 1000 MHz+) or MHz for display. */
fun formatFrequencyFromKHz(rawKHz: String, emptyFallback: String = rawKHz): String {
    val trimmed = rawKHz.trim()
    if (trimmed.isEmpty()) return emptyFallback
    val kHz = trimmed.toLongOrNull() ?: return trimmed
    return formatHz(kHz * 1_000L)
}

private fun formatHz(hz: Long): String =
    if (hz >= HZ_PER_GHZ) {
        String.format(Locale.US, "%.2f GHz", hz.toDouble() / HZ_PER_GHZ)
    } else {
        "${hz / HZ_PER_MHZ} MHz"
    }
