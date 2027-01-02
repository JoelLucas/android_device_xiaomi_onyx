/*
 * Copyright (C) 2015 The CyanogenMod Project
 *               2017-2019 The LineageOS Project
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

package org.lineageos.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.media.MediaCodecList;
import android.media.MediaCodecInfo;
import android.os.SystemProperties;
import android.util.Log;
import android.view.Display;
import android.view.Display.HdrCapabilities;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.lineageos.settings.thermal.ThermalUtils;
import com.xiaomi.settings.display.ColorService;

public class BootCompletedReceiver extends BroadcastReceiver {
    private static final boolean DEBUG = false;
    private static final String TAG = "XiaomiParts";

    // Keep boot actions ordered without blocking the broadcast's main thread.
    private static final ThreadPoolExecutor BOOT_EXECUTOR = new ThreadPoolExecutor(
            0, 1, 10L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
            runnable -> new Thread(runnable, "XingToolsBoot"));

    @Override
    public void onReceive(final Context context, Intent intent) {
        final String action = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return;
        }

        final Context appContext = context.getApplicationContext();
        final PendingResult result = goAsync();
        BOOT_EXECUTOR.execute(() -> {
            try {
                if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
                    handleLockedBootCompleted(appContext);
                } else {
                    handleBootCompleted(appContext);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error handling boot broadcast", e);
            } finally {
                result.finish();
            }
        });
    }

    private void handleLockedBootCompleted(Context context) {
        if (DEBUG) Log.i(TAG, "Handling locked boot completed.");
        // Device-protected preferences are available before unlocking.
        org.lineageos.settings.f7hub.KProfilesController.restore(context);
        initTouchSampling(context);
        try {
            // Start necessary services
            startServices(context);

            // Override HDR types
            overrideHdrTypes(context);

        } catch (Exception e) {
            Log.e(TAG, "Error during locked boot completed processing", e);
        }
    }

    private void handleBootCompleted(Context context) {
        if (DEBUG) Log.i(TAG, "Handling boot completed.");
        // Restore only the owner's explicitly selected kernel profile.
        org.lineageos.settings.f7hub.KProfilesController.restore(context);
        // Reapply the battery-aware thermal default after the init boot trigger.
        try {
            ThermalUtils.getInstance(context).startService();
        } catch (Exception e) {
            Log.e(TAG, "Error applying thermal default after boot", e);
        }
        initTouchSampling(context);
        // Codec2 may not have finished publishing its capabilities at locked boot.
        overrideHdrTypes(context);
    }

    private void initTouchSampling(Context context) {
        try {
            com.xiaomi.settings.touch.TouchSamplingRateController.INSTANCE.init(
                    context.getApplicationContext());
        } catch (Exception e) {
            Log.e(TAG, "Error initializing touch sampling rate", e);
        }
    }

    private void startServices(Context context) {
        if (DEBUG) Log.i(TAG, "Starting services...");

        // Start Thermal Management Services
        ThermalUtils.getInstance(context).startService();

        // Restore the display color mode (onyx displayfeature HAL)
        ColorService.startService(context);

        // Start ThermalLimiter if enabled
        if (androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(Constants.KEY_THERMAL_LIMITER, false)) {
            org.lineageos.settings.thermallimiter.ThermalLimiter.startMonitoring(context);
        }
    }

    private boolean supportsDolbyVision() {
        if (!SystemProperties.getBoolean("ro.vendor.display.dolbyvision.support", false)) {
            return false;
        }
        try {
            for (MediaCodecInfo codec :
                    new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (codec.isEncoder() || !codec.isHardwareAccelerated()) continue;
                for (String type : codec.getSupportedTypes()) {
                    if ("video/dolby-vision".equalsIgnoreCase(type)) return true;
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Dolby Vision decoder unavailable", e);
        }
        return false;
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void overrideHdrTypes(Context context) {
        try {
            final DisplayManager dm = context.getSystemService(DisplayManager.class);
            if (dm != null) {
                final int[] types = supportsDolbyVision()
                        ? new int[]{HdrCapabilities.HDR_TYPE_DOLBY_VISION,
                                HdrCapabilities.HDR_TYPE_HDR10,
                                HdrCapabilities.HDR_TYPE_HLG,
                                HdrCapabilities.HDR_TYPE_HDR10_PLUS}
                        : new int[]{HdrCapabilities.HDR_TYPE_HDR10,
                                HdrCapabilities.HDR_TYPE_HLG,
                                HdrCapabilities.HDR_TYPE_HDR10_PLUS};
                dm.overrideHdrTypes(Display.DEFAULT_DISPLAY, types);
                if (DEBUG) Log.i(TAG, "HDR types overridden successfully.");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error overriding HDR types", e);
        }
    }
}
