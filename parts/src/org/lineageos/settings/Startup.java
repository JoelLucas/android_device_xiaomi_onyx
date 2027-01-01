/*
 * Copyright (C) 2024 The LineageOS Project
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
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;
import androidx.preference.PreferenceManager;

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.lineageos.settings.Constants;

public class Startup extends BroadcastReceiver {

    private static final String TAG = "Startup";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final ScheduledThreadPoolExecutor RESTORE_EXECUTOR =
            new ScheduledThreadPoolExecutor(1, runnable -> new Thread(runnable, "XingToolsColor"));
    static {
        RESTORE_EXECUTOR.setKeepAliveTime(10, TimeUnit.SECONDS);
        RESTORE_EXECUTOR.allowCoreThreadTimeOut(true);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent == null ? null : intent.getAction();
        if (DEBUG) Log.d(TAG, "onReceive called with action: " + action);

        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            final Context appContext = context.getApplicationContext();
            final PendingResult result = goAsync();
            RESTORE_EXECUTOR.schedule(() -> {
                try {
                    applySavedSaturation(appContext);
                } catch (RuntimeException e) {
                    Log.e(TAG, "Failed to restore saved saturation", e);
                } finally {
                    result.finish();
                }
            }, 5, TimeUnit.SECONDS);
        }
    }

    private void applySavedSaturation(Context context) {
        SharedPreferences sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        int seekBarValue = sharedPrefs.getInt(Constants.KEY_SATURATION, 100);
        if (DEBUG) Log.d(TAG, "Retrieved seekBarValue: " + seekBarValue);

        // Apply the saved saturation value
        applySaturation(seekBarValue);
    }

    private void applySaturation(int seekBarValue) {
        if (DEBUG) Log.d(TAG, "Applying saturation: " + seekBarValue);

        float saturation;
        if (seekBarValue == 100) {
            saturation = 1.001f;
        } else {
            saturation = seekBarValue / 100.0f;
        }

        IBinder surfaceFlinger = ServiceManager.getService("SurfaceFlinger");
        if (surfaceFlinger != null) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken("android.ui.ISurfaceComposer");
                data.writeFloat(saturation);
                surfaceFlinger.transact(1022, data, null, 0);
                if (DEBUG) Log.d(TAG, "Saturation applied successfully");
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to apply saturation", e);
            } finally {
                data.recycle();
            }
        } else {
            Log.e(TAG, "SurfaceFlinger service not found");
        }
    }
}
