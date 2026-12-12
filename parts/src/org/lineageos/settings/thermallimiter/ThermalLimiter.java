/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *           (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.thermallimiter;

import android.app.ActivityTaskManager;
import android.app.TaskStackListener;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import androidx.preference.PreferenceManager;

import org.lineageos.settings.Constants;
import org.lineageos.settings.utils.FileUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class ThermalLimiter {
    private static final String TAG = "ThermalLimiter";
    private static final String KEY_THERMAL_STATE = "thermal_limiter_state";

    public static final String KEY_TEMP_WARM = Constants.KEY_TEMP_WARM;
    public static final String KEY_TEMP_HIGH = Constants.KEY_TEMP_HIGH;
    public static final String KEY_TEMP_CRITICAL = Constants.KEY_TEMP_CRITICAL;

    public static final int TEMP_DEFAULT_WARM = 40;
    public static final int TEMP_DEFAULT_HIGH = 43;
    public static final int TEMP_DEFAULT_CRITICAL = 45;
    public static final int TEMP_MIN = 35;
    public static final int TEMP_MAX = 60;

    private static final int INTERVAL_IDLE = 4000;
    private static final int INTERVAL_SCREEN_OFF = 30000;
    private static final int INTERVAL_RETRY = 1000;

    // Onyx SM8735 (2+3+2+1) CPU clusters (policy0, policy2, policy5, policy7)
    private static final String CPU_LITTLE_MAX_FREQ = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq";
    private static final String CPU_MID_MAX_FREQ = "/sys/devices/system/cpu/cpufreq/policy2/scaling_max_freq";
    private static final String CPU_BIG_MAX_FREQ = "/sys/devices/system/cpu/cpufreq/policy5/scaling_max_freq";
    private static final String CPU_PRIME_MAX_FREQ = "/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq";
    private static final String[] CPU_MAX_FREQ_PATHS = {
        CPU_LITTLE_MAX_FREQ,
        CPU_MID_MAX_FREQ,
        CPU_BIG_MAX_FREQ,
        CPU_PRIME_MAX_FREQ
    };

    // Onyx Adreno 825 GPU
    private static final String GPU_MAX_FREQ = "/sys/class/kgsl/kgsl-3d0/max_gpuclk";

    // Calibrated frequencies for Onyx SM8735
    private static final String CPU_LITTLE_FREQ_NORMAL = "2016000";
    private static final String CPU_LITTLE_FREQ_WARM = "1785600";
    private static final String CPU_LITTLE_FREQ_HIGH = "1516800";
    private static final String CPU_LITTLE_FREQ_CRITICAL = "1190400";

    private static final String CPU_MID_FREQ_NORMAL = "3014400";
    private static final String CPU_MID_FREQ_WARM = "2438400";
    private static final String CPU_MID_FREQ_HIGH = "1920000";
    private static final String CPU_MID_FREQ_CRITICAL = "1516800";

    private static final String CPU_BIG_FREQ_NORMAL = "2803200";
    private static final String CPU_BIG_FREQ_WARM = "2438400";
    private static final String CPU_BIG_FREQ_HIGH = "1920000";
    private static final String CPU_BIG_FREQ_CRITICAL = "1516800";

    private static final String CPU_PRIME_FREQ_NORMAL = "2956800";
    private static final String CPU_PRIME_FREQ_WARM = "2284800";
    private static final String CPU_PRIME_FREQ_HIGH = "1920000";
    private static final String CPU_PRIME_FREQ_CRITICAL = "1478400";

    private static final String GPU_FREQ_NORMAL = "1150000000";
    private static final String GPU_FREQ_WARM = "873000000";
    private static final String GPU_FREQ_HIGH = "763000000";
    private static final String GPU_FREQ_CRITICAL = "510000000";

    public static final int STATE_NORMAL = 0;
    public static final int STATE_WARM = 1;
    public static final int STATE_HIGH = 2;
    public static final int STATE_CRITICAL = 3;

    private static Handler mHandler;
    private static Runnable mThermalMonitor;
    private static boolean mIsMonitoring = false;
    private static int mCurrentThermalState = STATE_NORMAL;
    private static Context mContext;
    private static SharedPreferences mPrefs;
    private static BroadcastReceiver mScreenReceiver;
    private static TaskStackListener mTaskStackListener;
    private static boolean mInteractive = true;

    private static String mLittleCeiling;
    private static String mMidCeiling;
    private static String mBigCeiling;
    private static String mPrimeCeiling;
    private static String mGpuCeiling;

    public static boolean isSupported() {
        for (String path : CPU_MAX_FREQ_PATHS) {
            if (!FileUtils.isFileWritable(path)) {
                Log.w(TAG, "CPU frequency control not available: " + path);
                return false;
            }
        }
        return true;
    }

    public static void startMonitoring(Context context) {
        if (mIsMonitoring || !isSupported()) {
            return;
        }

        mContext = context.getApplicationContext();
        mPrefs = PreferenceManager.getDefaultSharedPreferences(mContext);
        mCurrentThermalState = Math.max(STATE_NORMAL, Math.min(STATE_CRITICAL,
                mPrefs.getInt(KEY_THERMAL_STATE, STATE_NORMAL)));
        mIsMonitoring = true;
        mHandler = new Handler(Looper.getMainLooper());
        cacheClusterCeilings();
        seedInteractiveState();

        mThermalMonitor = new Runnable() {
            @Override
            public void run() {
                if (!mIsMonitoring) return;
                int nextInterval = checkThermals();
                mHandler.postDelayed(this, nextInterval);
            }
        };

        registerScreenReceiver();
        registerTaskStackListener();
        mHandler.post(mThermalMonitor);
        Log.i(TAG, "ThermalLimiter monitoring started");
    }

    public static void stopMonitoring() {
        if (!mIsMonitoring) return;

        mIsMonitoring = false;
        if (mHandler != null && mThermalMonitor != null) {
            mHandler.removeCallbacks(mThermalMonitor);
        }

        unregisterScreenReceiver();
        unregisterTaskStackListener();
        resetFrequencies();
        Log.i(TAG, "ThermalLimiter monitoring stopped");
    }

    public static boolean isMonitoring() {
        return mIsMonitoring;
    }

    public static int getCurrentThermalState() {
        return mCurrentThermalState;
    }

    private static void cacheClusterCeilings() {
        mLittleCeiling = readNode(CPU_LITTLE_MAX_FREQ, CPU_LITTLE_FREQ_NORMAL);
        mMidCeiling = readNode(CPU_MID_MAX_FREQ, CPU_MID_FREQ_NORMAL);
        mBigCeiling = readNode(CPU_BIG_MAX_FREQ, CPU_BIG_FREQ_NORMAL);
        mPrimeCeiling = readNode(CPU_PRIME_MAX_FREQ, CPU_PRIME_FREQ_NORMAL);
        mGpuCeiling = readNode(GPU_MAX_FREQ, GPU_FREQ_NORMAL);
    }

    private static String readNode(String path, String fallback) {
        String val = FileUtils.readOneLine(path);
        return (val != null && !val.trim().isEmpty()) ? val.trim() : fallback;
    }

    private static int checkThermals() {
        if (!isInteractive()) {
            return INTERVAL_SCREEN_OFF;
        }

        final String foreground = getForegroundPackage();
        if (foreground == null || !isPackageThrottled(foreground)) {
            releaseThrottle();
            return INTERVAL_IDLE;
        }

        final Integer temperature = getBatteryTemperature();
        if (temperature == null) {
            return INTERVAL_RETRY;
        }
        adjustFrequencies(temperature);
        return getPollingInterval(temperature);
    }

    private static void releaseThrottle() {
        if (mCurrentThermalState == STATE_NORMAL) {
            return;
        }
        resetFrequencies();
        final Integer temp = getBatteryTemperature();
        ThermalLimiterTileService.updateTileState("NORMAL", temp != null ? temp / 10.0f : 0.0f);
    }

    public static Integer getBatteryTemperature() {
        return getBatteryTemperature(mContext);
    }

    public static Integer getBatteryTemperature(Context context) {
        if (context == null) {
            Log.e(TAG, "Failed to read battery temperature: context is null");
            return null;
        }
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent batteryStatus = context.registerReceiver(null, filter);

            if (batteryStatus == null || !batteryStatus.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
                Log.e(TAG, "Failed to get battery temperature from battery status");
                return null;
            }

            int temp = batteryStatus.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);

            if (temp < -400 || temp > 800) {
                Log.w(TAG, "Ignored suspicious temperature reading: " + temp);
                return null;
            }

            return temp;
        } catch (Exception e) {
            Log.e(TAG, "Failed to read battery temperature", e);
            return null;
        }
    }

    private static int getPollingInterval(int temperature) {
        final int[] thresholds = getThresholds();
        if (temperature >= thresholds[2]) return 1000;
        if (temperature >= thresholds[1]) return 1500;
        if (temperature >= thresholds[0]) return 2000;
        return 3000;
    }

    private static void writeIfChanged(String path, String target) {
        if (!FileUtils.isFileWritable(path)) {
            return;
        }
        String current = FileUtils.readOneLine(path);
        if (current != null && target.equals(current.trim())) {
            return;
        }
        FileUtils.writeLine(path, target);
    }

    private static void applyFrequencies(
            String littleFreq, String midFreq, String bigFreq, String primeFreq, String gpuFreq) {
        writeIfChanged(CPU_LITTLE_MAX_FREQ, littleFreq);
        writeIfChanged(CPU_MID_MAX_FREQ, midFreq);
        writeIfChanged(CPU_BIG_MAX_FREQ, bigFreq);
        writeIfChanged(CPU_PRIME_MAX_FREQ, primeFreq);
        writeIfChanged(GPU_MAX_FREQ, gpuFreq);
    }

    private static void adjustFrequencies(int temperature) {
        final int[] thresholds = getThresholds();

        int newState = STATE_NORMAL;
        String littleFreq = mLittleCeiling != null ? mLittleCeiling : CPU_LITTLE_FREQ_NORMAL;
        String midFreq = mMidCeiling != null ? mMidCeiling : CPU_MID_FREQ_NORMAL;
        String bigFreq = mBigCeiling != null ? mBigCeiling : CPU_BIG_FREQ_NORMAL;
        String primeFreq = mPrimeCeiling != null ? mPrimeCeiling : CPU_PRIME_FREQ_NORMAL;
        String gpuFreq = mGpuCeiling != null ? mGpuCeiling : GPU_FREQ_NORMAL;
        String stateName = "NORMAL";

        if (temperature >= thresholds[2]) {
            newState = STATE_CRITICAL;
            littleFreq = CPU_LITTLE_FREQ_CRITICAL;
            midFreq = CPU_MID_FREQ_CRITICAL;
            bigFreq = CPU_BIG_FREQ_CRITICAL;
            primeFreq = CPU_PRIME_FREQ_CRITICAL;
            gpuFreq = GPU_FREQ_CRITICAL;
            stateName = "CRITICAL";
        } else if (temperature >= thresholds[1]) {
            newState = STATE_HIGH;
            littleFreq = CPU_LITTLE_FREQ_HIGH;
            midFreq = CPU_MID_FREQ_HIGH;
            bigFreq = CPU_BIG_FREQ_HIGH;
            primeFreq = CPU_PRIME_FREQ_HIGH;
            gpuFreq = GPU_FREQ_HIGH;
            stateName = "HIGH";
        } else if (temperature >= thresholds[0]) {
            newState = STATE_WARM;
            littleFreq = CPU_LITTLE_FREQ_WARM;
            midFreq = CPU_MID_FREQ_WARM;
            bigFreq = CPU_BIG_FREQ_WARM;
            primeFreq = CPU_PRIME_FREQ_WARM;
            gpuFreq = GPU_FREQ_WARM;
            stateName = "WARM";
        }

        boolean stateChanged = newState != mCurrentThermalState;
        if (stateChanged || newState != STATE_NORMAL) {
            applyFrequencies(littleFreq, midFreq, bigFreq, primeFreq, gpuFreq);
        }

        if (stateChanged) {
            mCurrentThermalState = newState;
            if (mPrefs != null) {
                mPrefs.edit().putInt(KEY_THERMAL_STATE, newState).apply();
            }

            float tempCelsius = temperature / 10.0f;
            ThermalLimiterTileService.updateTileState(stateName, tempCelsius);
        }
    }

    private static void resetFrequencies() {
        applyFrequencies(
                mLittleCeiling != null ? mLittleCeiling : CPU_LITTLE_FREQ_NORMAL,
                mMidCeiling != null ? mMidCeiling : CPU_MID_FREQ_NORMAL,
                mBigCeiling != null ? mBigCeiling : CPU_BIG_FREQ_NORMAL,
                mPrimeCeiling != null ? mPrimeCeiling : CPU_PRIME_FREQ_NORMAL,
                mGpuCeiling != null ? mGpuCeiling : GPU_FREQ_NORMAL);

        mCurrentThermalState = STATE_NORMAL;
        if (mPrefs != null) {
            mPrefs.edit().putInt(KEY_THERMAL_STATE, STATE_NORMAL).apply();
        }
    }

    private static int[] getThresholds() {
        if (mPrefs == null) {
            return new int[]{TEMP_DEFAULT_WARM * 10, TEMP_DEFAULT_HIGH * 10, TEMP_DEFAULT_CRITICAL * 10};
        }
        int warm = mPrefs.getInt(Constants.KEY_TEMP_WARM, TEMP_DEFAULT_WARM) * 10;
        int high = mPrefs.getInt(Constants.KEY_TEMP_HIGH, TEMP_DEFAULT_HIGH) * 10;
        int critical = mPrefs.getInt(Constants.KEY_TEMP_CRITICAL, TEMP_DEFAULT_CRITICAL) * 10;
        return new int[]{warm, high, critical};
    }

    public static Set<String> getSelectedApps(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        Set<String> raw = prefs.getStringSet(Constants.KEY_THERMAL_LIMITER_APPS, Collections.emptySet());
        if (raw == null || raw.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> clean = new HashSet<>();
        for (String pkg : raw) {
            if (pkg != null) {
                String trimmed = pkg.trim();
                if (!trimmed.isEmpty()) {
                    clean.add(trimmed);
                }
            }
        }
        return clean;
    }

    public static void setSelectedApps(Context context, Set<String> apps) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putStringSet(Constants.KEY_THERMAL_LIMITER_APPS, new HashSet<>(apps)).apply();
    }

    private static boolean isPackageThrottled(String pkg) {
        if (mContext == null) return false;
        return getSelectedApps(mContext).contains(pkg)
                && org.lineageos.settings.PerAppProfiles.trusted(mContext, pkg);
    }

    private static String getForegroundPackage() {
        try {
            var focusedTask = ActivityTaskManager.getService().getFocusedRootTaskInfo();
            if (focusedTask != null && focusedTask.topActivity != null) {
                return focusedTask.topActivity.getPackageName();
            }
            var tasks = ActivityTaskManager.getService().getTasks(1, false, false, Display.DEFAULT_DISPLAY);
            if (tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null) {
                return tasks.get(0).topActivity.getPackageName();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean isInteractive() {
        return mContext != null && mInteractive;
    }

    private static void seedInteractiveState() {
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        final Display display = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
        mInteractive = display == null || display.getState() == Display.STATE_ON;
    }

    private static void registerScreenReceiver() {
        mScreenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!mIsMonitoring) return;
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    mInteractive = false;
                    mHandler.removeCallbacks(mThermalMonitor);
                    releaseThrottle();
                } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                    mInteractive = true;
                    mHandler.removeCallbacks(mThermalMonitor);
                    mHandler.post(mThermalMonitor);
                }
            }
        };

        final IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        mContext.registerReceiver(mScreenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
    }

    private static void unregisterScreenReceiver() {
        if (mContext != null && mScreenReceiver != null) {
            try {
                mContext.unregisterReceiver(mScreenReceiver);
            } catch (Exception ignored) {}
        }
        mScreenReceiver = null;
    }

    private static void registerTaskStackListener() {
        mTaskStackListener = new TaskStackListener() {
            @Override
            public void onTaskStackChanged() {
                if (mIsMonitoring && mHandler != null && mThermalMonitor != null) {
                    mHandler.removeCallbacks(mThermalMonitor);
                    mHandler.post(mThermalMonitor);
                }
            }
        };
        try {
            ActivityTaskManager.getService().registerTaskStackListener(mTaskStackListener);
        } catch (Exception e) {
            Log.w(TAG, "Failed to register TaskStackListener", e);
        }
    }

    private static void unregisterTaskStackListener() {
        if (mTaskStackListener != null) {
            try {
                ActivityTaskManager.getService().unregisterTaskStackListener(mTaskStackListener);
            } catch (Exception ignored) {}
            mTaskStackListener = null;
        }
    }

    public static void requestImmediateCheck() {
        final Handler handler = mHandler;
        if (handler == null) {
            return;
        }
        handler.post(() -> {
            if (mIsMonitoring && mInteractive) {
                mHandler.removeCallbacks(mThermalMonitor);
                mHandler.post(mThermalMonitor);
            }
        });
    }

    public static String getStatusSummary(Context context) {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean(Constants.KEY_THERMAL_LIMITER, false)) {
            return context.getString(org.lineageos.settings.R.string.accessibility_quick_settings_off);
        }
        if (getSelectedApps(context).isEmpty()) {
            return context.getString(org.lineageos.settings.R.string.thermal_limiter_status_no_apps);
        }
        if (mCurrentThermalState == STATE_NORMAL) {
            return context.getString(org.lineageos.settings.R.string.thermal_limiter_status_idle);
        }
        return context.getString(org.lineageos.settings.R.string.thermal_limiter_status_throttling);
    }
}
