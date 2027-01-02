/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import android.content.Context
import android.os.UserHandle
import android.util.Log
import java.io.File

/** Read the actual kernel profile and restore only a previously verified selection. */
object KProfilesController {
    private val backend = KProfilesBackend(KProfilesDevice(File("/sys/kernel/kprofiles/kp_mode")))

    enum class ApplyResult { APPLIED, NOT_SAVED, FAILED }

    fun readMode(): Int? = backend.readMode()

    fun setMode(context: Context, mode: Int): ApplyResult = backend.setMode(context, mode)

    @JvmStatic
    fun restore(context: Context) = backend.restore(context)
}

internal class KProfilesBackend(private val device: KProfilesDevice) {
    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun readMode(): Int? = device.readMode()

    @Synchronized
    fun setMode(context: Context, mode: Int): KProfilesController.ApplyResult {
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM ||
            !device.applyMode(mode)) return KProfilesController.ApplyResult.FAILED

        return if (runCatching {
                prefs(context).edit().putInt(KEY_MODE, mode).commit()
            }.getOrDefault(false)) {
            KProfilesController.ApplyResult.APPLIED
        } else {
            KProfilesController.ApplyResult.NOT_SAVED
        }
    }

    @Synchronized
    fun restore(context: Context) {
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) return
        val savedMode = runCatching {
            prefs(context).getInt(KEY_MODE, -1)
        }.getOrDefault(-1)
        // Do not replace the kernel's default until the owner selects a mode.
        if (savedMode !in KProfilesDevice.MODES) return
        if (!device.applyMode(savedMode)) {
            Log.w(TAG, "Unable to restore KProfiles mode")
        }
    }

    companion object {
        private const val PREFS = "xing_kprofiles"
        private const val KEY_MODE = "mode"
        private const val TAG = "XingKProfiles"
    }
}
