/*
 * SPDX-FileCopyrightText: 2020 The LineageOS Project
 * SPDX-FileCopyrightText: 2025 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.thermal

import android.app.ActivityTaskManager
import android.app.KeyguardManager
import android.app.Service
import android.app.TaskStackListener
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import org.lineageos.settings.f7hub.HubRefreshCap
import org.lineageos.settings.utils.Logging

/** Service to monitor current top (foreground) app and set thermal profile accordingly. */
class ThermalService : Service() {

    private lateinit var thermalUtils: ThermalUtils
    private lateinit var refreshCap: HubRefreshCap
    private var powerManager: PowerManager? = null
    private var keyguardManager: KeyguardManager? = null
    private var displayManager: DisplayManager? = null

    private val stateLock = Any()
    private var registered = false
    private var powerRegistered = false
    private var currentApp = ""
    private var screenOn = true
    private var keyguardLocked = false
    private var defaultDisplayOn = true

    private val mainHandler = Handler(Looper.getMainLooper())

    private val taskListener =
        object : TaskStackListener() {
            override fun onTaskFocusChanged(taskId: Int, focused: Boolean) {
                if (focused) onTaskStackChanged()
            }

            override fun onTaskStackChanged() {
                updateTopApp()
            }
        }

    private val intentReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> updateInteractiveState(interactive = false)
                    Intent.ACTION_SCREEN_ON -> updateInteractiveState(interactive = true)
                    Intent.ACTION_USER_PRESENT -> onUserUnlocked()
                }
            }
        }

    private val powerReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                synchronized(stateLock) { applyThermalProfileLocked() }
            }
        }

    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val displayOn = isDefaultDisplayOn()
                val locked = isDeviceLocked()
                synchronized(stateLock) {
                    val effectiveDisplayOn = if (screenOn) displayOn else false
                    val effectiveLocked = if (screenOn) locked else true
                    if (defaultDisplayOn == effectiveDisplayOn && keyguardLocked == effectiveLocked) {
                        return
                    }
                    defaultDisplayOn = effectiveDisplayOn
                    keyguardLocked = effectiveLocked
                    Logging.d(
                        TAG,
                        "Default display changed: displayOn=$effectiveDisplayOn, locked=$effectiveLocked",
                    )
                    applyThermalProfileLocked()
                }
            }
        }

    override fun onCreate() {
        Logging.d(TAG, "Creating service")
        super.onCreate()
        thermalUtils = ThermalUtils.getInstance(this)
        refreshCap = HubRefreshCap(this)
        powerManager = getSystemService(PowerManager::class.java)
        keyguardManager = getSystemService(KeyguardManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        registerReceiver(
            powerReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
        )
        powerRegistered = true
    }

    override fun onDestroy() {
        Logging.d(TAG, "Destroying service")
        unregisterListeners()
        if (powerRegistered) {
            runCatching { unregisterReceiver(powerReceiver) }
            powerRegistered = false
        }
        synchronized(stateLock) {
            refreshCap.sync(null)
            thermalUtils.setDefaultThermalProfile()
        }
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Logging.d(TAG, "Starting service")
        if (thermalUtils.enabled) registerListeners() else unregisterListeners()
        syncAllStatesAndApply()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerListeners() {
        if (registered) return
        registered = true
        runCatching { ActivityTaskManager.getService().registerTaskStackListener(taskListener) }
        registerReceiver(
            intentReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
        )
        displayManager?.registerDisplayListener(displayListener, mainHandler)
    }

    private fun unregisterListeners() {
        if (!registered) return
        registered = false
        runCatching { unregisterReceiver(intentReceiver) }
        runCatching { ActivityTaskManager.getService().unregisterTaskStackListener(taskListener) }
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
    }

    private fun updateTopApp() {
        val pkg = queryTopAppPackage() ?: return
        val locked = isDeviceLocked()
        synchronized(stateLock) {
            val effectiveLocked = if (screenOn) locked else true
            if (currentApp == pkg && keyguardLocked == effectiveLocked) return
            currentApp = pkg
            keyguardLocked = effectiveLocked
            Logging.d(TAG, "Top app changed: $pkg (locked=$effectiveLocked)")
            applyThermalProfileLocked()
        }
    }

    private fun updateInteractiveState(interactive: Boolean) {
        val displayOn = if (interactive) isDefaultDisplayOn() else false
        val locked = if (interactive) isDeviceLocked() else true
        synchronized(stateLock) {
            val changed =
                screenOn != interactive ||
                    defaultDisplayOn != displayOn ||
                    keyguardLocked != locked
            screenOn = interactive
            defaultDisplayOn = displayOn
            keyguardLocked = locked
            if (changed) {
                Logging.d(
                    TAG,
                    "Screen state changed: interactive=$interactive, displayOn=$displayOn, locked=$locked",
                )
            }
            applyThermalProfileLocked()
        }
    }

    private fun onUserUnlocked() {
        syncAllStatesAndApply(logReason = "User unlocked")
    }

    private fun syncAllStatesAndApply(logReason: String? = null) {
        val interactive = powerManager?.isInteractive ?: true
        val displayOn = if (interactive) isDefaultDisplayOn() else false
        val locked = if (interactive) isDeviceLocked() else true
        val topPkg = queryTopAppPackage()
        synchronized(stateLock) {
            screenOn = interactive
            defaultDisplayOn = displayOn
            keyguardLocked = locked
            if (!topPkg.isNullOrEmpty()) {
                currentApp = topPkg
            }
            if (logReason != null) {
                Logging.d(
                    TAG,
                    "$logReason: interactive=$interactive, displayOn=$displayOn, locked=$locked",
                )
            }
            applyThermalProfileLocked()
        }
    }

    private fun queryTopAppPackage(): String? =
        runCatching { ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName }
            .getOrNull()

    private fun isDefaultDisplayOn(): Boolean =
        displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON

    private fun isDeviceLocked(): Boolean = keyguardManager?.isKeyguardLocked ?: false

    private fun applyThermalProfileLocked() {
        val active = thermalUtils.enabled && screenOn && defaultDisplayOn && !keyguardLocked
        refreshCap.sync(currentApp.takeIf { active })
        if (active) {
            thermalUtils.setThermalProfile(currentApp)
        } else {
            thermalUtils.setDefaultThermalProfile()
        }
    }

    companion object {
        private const val TAG = "ThermalService"
    }
}
