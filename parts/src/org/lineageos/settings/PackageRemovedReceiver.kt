/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.lineageos.settings.f7hub.HubRefreshCap

/**
 * Drop per-app thermal profiles, limiter selections, and signer bindings when
 * a package is completely removed so a later app reusing the same package name
 * cannot inherit them. Updates preserve saved settings.
 */
class PackageRemovedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_PACKAGE_FULLY_REMOVED) return
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isEmpty()) return
        PerAppProfiles.forget(context, pkg)
        HubRefreshCap(context).saveRule(pkg, 0)
    }
}
