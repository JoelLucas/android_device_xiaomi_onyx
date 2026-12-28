/*
 * SPDX-FileCopyrightText: 2020 The LineageOS Project
 * SPDX-FileCopyrightText: 2025 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.thermal

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.UserHandle
import android.provider.MediaStore
import android.telecom.TelecomManager
import androidx.annotation.StringRes
import androidx.preference.PreferenceManager
import org.lineageos.settings.PerAppProfiles
import org.lineageos.settings.R
import org.lineageos.settings.utils.Logging
import org.lineageos.settings.utils.FileUtils
import com.android.settingslib.applications.AppUtils.isBrowserApp

/** Helper utility class for thermal profiles. */
class ThermalUtils
private constructor(
    private val context: Context,
) {
    private val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val serviceIntent = Intent(context, ThermalService::class.java)

    var enabled: Boolean = sharedPrefs.getBoolean(THERMAL_ENABLED, false)
        set(value) {
            if (field == value) return
            field = value
            sharedPrefs.edit().putBoolean(THERMAL_ENABLED, value).apply()
            // Keep the power-state listener even with per-app profiles disabled.
            startService()
        }

    var value: String = readValue()
        set(value) {
            if (field == value) return
            field = value
            writeValue(value)
        }

    fun startService() {
        Logging.d(TAG, "startService")
        context.startServiceAsUser(serviceIntent, UserHandle.CURRENT)
    }

    private fun writeValue(value: String) {
        Logging.d(TAG, "writing pref value: $value")
        sharedPrefs.edit().putString(THERMAL_CONTROL, value).apply()
    }

    private fun readValue(): String = sharedPrefs.getString(THERMAL_CONTROL, null) ?: DEFAULT_VALUE

    private fun modeContainsPackage(modeEntry: String, packageName: String): Boolean {
        val eqIndex = modeEntry.indexOf('=')
        if (eqIndex < 0) return false
        return modeEntry
            .substring(eqIndex + 1)
            .split(',')
            .any { it == packageName }
    }

    private fun stripPackage(modes: MutableList<String>, packageName: String): Boolean {
        var changed = false
        for (i in modes.indices) {
            val eqIndex = modes[i].indexOf('=')
            if (eqIndex < 0) continue
            val prefix = modes[i].substring(0, eqIndex + 1)
            val packages =
                modes[i]
                    .substring(eqIndex + 1)
                    .split(',')
                    .filter { it.isNotEmpty() }
            val filtered = packages.filter { it != packageName }
            if (filtered.size != packages.size) {
                changed = true
                modes[i] =
                    if (filtered.isEmpty()) {
                        "$prefix,"
                    } else {
                        "$prefix,${filtered.joinToString(",")},"
                    }
            }
        }
        return changed
    }

    @Synchronized
    fun hasExplicitPackage(packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        return value.split(":").any { modeContainsPackage(it, packageName) }
    }

    @Synchronized
    fun clearPackage(packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        val modes = value.split(":").toMutableList()
        if (!stripPackage(modes, packageName)) return false
        value = modes.joinToString(":")
        return true
    }

    fun writePackage(packageName: String, mode: Int) {
        if (packageName.isEmpty()) return
        PerAppProfiles.bind(context, packageName)
        Logging.d(TAG, "writePackage: $packageName -> $mode")
        synchronized(this) {
            val modes = value.split(":").toMutableList()
            stripPackage(modes, packageName)
            if (mode in modes.indices) {
                modes[mode] += "$packageName,"
            }
            value = modes.joinToString(":")
        }
    }

    @Synchronized
    fun getStateForPackage(packageName: String): ThermalState {
        val modes = value.split(":")
        return ThermalState.values().find { state ->
            state.id < modes.size && modeContainsPackage(modes[state.id], packageName)
        } ?: getDefaultStateForPackage(packageName)
    }

    @Synchronized
    fun resetProfiles() {
        Logging.d(TAG, "resetProfiles")
        value = DEFAULT_VALUE
    }

    fun setDefaultThermalProfile() {
        Logging.d(TAG, "setDefaultThermalProfile")
        FileUtils.writeLine(THERMAL_SCONFIG, configForState(ThermalState.DEFAULT))
    }

    private fun configForState(state: ThermalState): String {
        // NORMAL is appropriate while discharging. Retain the existing
        // charge-safe profile for DEFAULT/BROWSER on external power, because
        // stock NORMAL has different screen-off charging limits.
        if (state != ThermalState.DEFAULT && state != ThermalState.BROWSER) return state.config
        val plugged = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        return if (plugged == 0) state.config else "19"
    }

    fun setThermalProfile(packageName: String) {
        if (packageName.isEmpty()) {
            setDefaultThermalProfile()
            return
        }
        if (!PerAppProfiles.trusted(context, packageName)) {
            setDefaultThermalProfile()
            return
        }
        val state = getStateForPackage(packageName)
        Logging.d(TAG, "setThermalProfile: $packageName -> $state")
        FileUtils.writeLine(THERMAL_SCONFIG, configForState(state))
    }

    private fun getDefaultStateForPackage(packageName: String): ThermalState {
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }
            .onSuccess {
                when (it.category) {
                    ApplicationInfo.CATEGORY_GAME -> return ThermalState.GAMING
                    ApplicationInfo.CATEGORY_VIDEO -> return ThermalState.VIDEO
                    ApplicationInfo.CATEGORY_MAPS -> return ThermalState.NAVIGATION
                }
            }
            .onFailure {
                return ThermalState.DEFAULT
            }

        return when {
            GAME_PACKAGES.contains(packageName) -> ThermalState.GAMING
            NAVIGATION_PACKAGES.contains(packageName) -> ThermalState.NAVIGATION
            VIDEO_CALL_PACKAGES.contains(packageName) -> ThermalState.VIDEOCALL
            BENCHMARKING_APPS.contains(packageName) -> ThermalState.BENCHMARK
            context.getSystemService(TelecomManager::class.java)
                ?.defaultDialerPackage == packageName -> ThermalState.DIALER
            isBrowserApp(context, packageName, UserHandle.myUserId()) -> ThermalState.BROWSER
            isCameraApp(packageName) -> ThermalState.CAMERA
            else -> ThermalState.DEFAULT
        }
    }

    private fun isCameraApp(packageName: String): Boolean {
        val cameraIntent =
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).setPackage(packageName)
        val activities =
            context.packageManager.queryIntentActivitiesAsUser(
                cameraIntent,
                PackageManager.MATCH_ALL,
                UserHandle.myUserId(),
            )
        return activities.any { it.activityInfo != null }
    }

    enum class ThermalState(
        val id: Int,
        val config: String,
        val prefix: String,
        @StringRes val label: Int,
    ) {
        // Scenario ids from onyx's own thermald map: 6 NOLIMITS, 5 PHONE,
        // 15 CAMERA, 18 TGAME, 19 MGAME, 10 NAVIGATION, 14 VIDEOCHAT, 11 VIDEO.
        // DEFAULT/BROWSER use NORMAL on battery, with the existing MGAME
        // charging workaround selected dynamically in configForState().
        BENCHMARK(0, "6", "thermal.benchmark=", R.string.thermal_benchmark),
        BROWSER(1, "0", "thermal.browser=", R.string.thermal_browser),
        CAMERA(2, "15", "thermal.camera=", R.string.thermal_camera),
        DIALER(3, "5", "thermal.dialer=", R.string.thermal_dialer),
        GAMING(4, "18", "thermal.gaming=", R.string.thermal_gaming),
        NAVIGATION(5, "10", "thermal.navigation=", R.string.thermal_navigation),
        VIDEOCALL(6, "14", "thermal.streaming=", R.string.thermal_streaming),
        VIDEO(7, "11", "thermal.video=", R.string.thermal_video),
        DEFAULT(8, "0", "thermal.default=", R.string.thermal_default),
    }

    companion object {
        private const val TAG = "ThermalUtils"
        private const val THERMAL_CONTROL = "thermal_control_v2"
        private const val THERMAL_ENABLED = "thermal_enabled"

        private const val THERMAL_SCONFIG = "/sys/class/thermal/thermal_message/sconfig"

        private val DEFAULT_VALUE = ThermalState.values().joinToString(":") { "${it.prefix}," }

        private val GAME_PACKAGES = arrayOf(
            "com.activision.callofduty.shooter",
            "com.activision.callofduty.warzone",
            "com.dts.freefiremax",
            "com.dts.freefireth",
            "com.epicgames.fortnite",
            "com.garena.game.codm",
            "com.pubg.imobile",
            "com.pubg.krmobile",
            "com.pubg.newstate",
            "com.rekoo.pubgm",
            "com.tencent.ig",
            "com.tencent.tmgp.cod",
            "com.tencent.tmgp.pubgmhd",
            "com.vng.pubgmobile",
            "com.garena.game.kgid",
            "com.garena.game.kgth",
            "com.garena.game.kgtw",
            "com.garena.game.kgvn",
            "com.levelinfinite.sgameGlobal",
            "com.mobile.legends",
            "com.ngame.allstar.eu",
            "com.riotgames.league.teamfighttactics",
            "com.riotgames.league.wildrift",
            "com.tencent.tmgp.sgame",
            "com.HoYoverse.Nap",
            "com.HoYoverse.hkrpgoversea",
            "com.carxtech.sr",
            "com.gameloft.android.ANMP.GloftA8HM",
            "com.gameloft.android.ANMP.GloftA9HM",
            "com.kurogame.gplay.punishing.grayraven.en",
            "com.kurogame.haru.hero",
            "com.kurogame.wutheringwaves.global",
            "com.miHoYo.GenshinImpact",
            "com.miHoYo.Nap",
            "com.miHoYo.Yuanshen",
            "com.miHoYo.bh3.mihoyo",
            "com.miHoYo.bh3global",
            "com.miHoYo.bh3oversea",
            "com.miHoYo.hkrpg",
            "com.mojang.minecraftpe",
            "com.roblox.client",
            "com.supercell.brawlstars",
            "com.supercell.clashofclans",
            "com.supercell.clashroyale",
            "com.explusalpha.Snes9xPlus",
            "com.fastemulator.gba",
            "com.retroarch",
            "com.retroarch.aarch64",
            "com.winlator",
            "com.winlator.mod",
            "com.winlator.vanilla",
            "org.citra.citra_emu",
            "org.dolphinemu.dolphinemu",
            "org.ppsspp.ppsspp",
            "org.ppsspp.ppssppgold",
            "org.yuzu.yuzu_emu",
            "org.yuzu.yuzu_emu.ea",
            "skyline.emu",
            "xyz.aethersx2.android",
        )

        private val NAVIGATION_PACKAGES = arrayOf(
            "com.google.android.apps.maps",
            "com.google.android.apps.mapslite",
            "com.waze",
        )
        private val VIDEO_CALL_PACKAGES = arrayOf(
            "com.google.android.apps.tachyon",
            "us.zoom.videomeetings",
            "com.microsoft.teams",
            "com.skype.raider",
        )
        private val BENCHMARKING_APPS = arrayOf(
            "com.primatelabs.geekbench5",
            "com.primatelabs.geekbench6",
            "com.antutu.ABenchMark",
            "com.futuremark.dmandroid.application",
            "com.futuremark.pcmark.android.benchmark",
            "com.glbenchmark.glbenchmark27",
            "com.texts.throttlebench",
            "skynet.cputhrottlingtest",
        )

        @Volatile private var instance: ThermalUtils? = null

        @JvmStatic
        fun getInstance(context: Context) =
            instance ?: synchronized(this) {
                instance ?: ThermalUtils(context.applicationContext).also { instance = it }
            }
    }
}
