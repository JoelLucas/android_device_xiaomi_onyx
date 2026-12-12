/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.util.Log
import androidx.preference.PreferenceManager
import java.security.MessageDigest
import org.lineageos.settings.thermal.ThermalUtils
import org.lineageos.settings.thermallimiter.ThermalLimiter

/**
 * Per-app thermal profiles and thermal limiter selections are keyed by package
 * name. Each saved entry is bound to the app's signer and applied only while
 * the installed package still carries that signer identity.
 *
 * One signer record covers both ThermalUtils and ThermalLimiter: before a
 * save, entries saved for a different signer are dropped so a new save never
 * adopts stale permissions. Pre-existing records without a signer are bound to
 * the currently installed signer on first use or edit.
 */
object PerAppProfiles {
    private const val TAG = "PerAppProfiles"
    private const val SIGNER_PREFIX = "profile_signer:"

    private class Signers(
        val current: String,
        val history: Set<String>,
    )

    private fun digest(cert: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString("") {
            "%02x".format(it)
        }

    /** Current signing state of [pkg], or null if not installed / unreadable. */
    private fun installedSigners(context: Context, pkg: String): Signers? {
        val info =
            try {
                context.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                    ),
                )
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            }
        val signing = info.signingInfo ?: return null
        if (signing.hasMultipleSigners()) {
            val certs =
                signing.apkContentsSigners?.map(::digest)?.distinct()?.sorted().orEmpty()
            if (certs.isEmpty()) return null
            val combined = certs.joinToString(",")
            return Signers(current = combined, history = setOf(combined))
        }
        val history = signing.signingCertificateHistory?.map(::digest).orEmpty()
        val current = history.lastOrNull() ?: return null
        return Signers(current = current, history = history.toSet())
    }

    private fun hasSavedEntries(app: Context, pkg: String): Boolean {
        if (ThermalUtils.getInstance(app).hasExplicitPackage(pkg)) return true
        return ThermalLimiter.getSelectedApps(app).contains(pkg)
    }

    private fun dropSavedEntries(app: Context, pkg: String) {
        ThermalUtils.getInstance(app).clearPackage(pkg)
        val selected = ThermalLimiter.getSelectedApps(app)
        if (selected.contains(pkg)) {
            val updated = selected.toMutableSet().apply { remove(pkg) }
            ThermalLimiter.setSelectedApps(app, updated)
            ThermalLimiter.requestImmediateCheck()
        }
    }

    /** Record or check the signer identity before saving a per-app entry. */
    @JvmStatic
    @Synchronized
    fun bind(context: Context, pkg: String) {
        if (pkg.isEmpty()) return
        val app = context.applicationContext
        val signers = installedSigners(app, pkg)
        if (signers == null) {
            forget(app, pkg)
            return
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val key = SIGNER_PREFIX + pkg
        val saved = prefs.getString(key, null)
        when {
            saved == signers.current -> Unit
            saved != null && saved in signers.history ->
                prefs.edit().putString(key, signers.current).apply()
            saved != null -> {
                Log.w(TAG, "Signer changed for $pkg; dropping previous profiles before save")
                dropSavedEntries(app, pkg)
                prefs.edit().putString(key, signers.current).apply()
            }
            else -> prefs.edit().putString(key, signers.current).apply()
        }
    }

    /** Whether [pkg] may use its saved profiles (binding legacy records on first use). */
    @JvmStatic
    @Synchronized
    fun trusted(context: Context, pkg: String): Boolean {
        if (pkg.isEmpty()) return false
        val app = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val key = SIGNER_PREFIX + pkg
        val saved = prefs.getString(key, null)
        val hasSaved = hasSavedEntries(app, pkg)
        if (saved == null && !hasSaved) return true

        val signers =
            installedSigners(app, pkg)
                ?: run {
                    forget(app, pkg)
                    return false
                }
        if (saved == null) {
            // Trust on first use for pre-existing entries saved before signer binding.
            prefs.edit().putString(key, signers.current).apply()
            return true
        }
        if (saved == signers.current) return true
        if (saved in signers.history) {
            prefs.edit().putString(key, signers.current).apply()
            return true
        }
        Log.w(TAG, "Signer mismatch for $pkg; forgetting saved profiles")
        forget(app, pkg)
        return false
    }

    /** Drop the signer record if neither ThermalUtils nor ThermalLimiter retains [pkg]. */
    @JvmStatic
    @Synchronized
    fun forgetIfUnused(context: Context, pkg: String) {
        if (pkg.isEmpty()) return
        val app = context.applicationContext
        if (hasSavedEntries(app, pkg)) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val key = SIGNER_PREFIX + pkg
        if (prefs.contains(key)) {
            prefs.edit().remove(key).apply()
        }
    }

    /** Remove all saved profiles, limiter selections, and signer record for [pkg]. */
    @JvmStatic
    @Synchronized
    fun forget(context: Context, pkg: String) {
        if (pkg.isEmpty()) return
        val app = context.applicationContext
        dropSavedEntries(app, pkg)
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val key = SIGNER_PREFIX + pkg
        if (prefs.contains(key)) {
            prefs.edit().remove(key).apply()
        }
    }
}
