/* SPDX-License-Identifier: Apache-2.0 */
package org.lineageos.settings.f7hub

import java.io.File

/** The Onyx kernel accepts only profile numbers 0 through 5. */
internal class KProfilesDevice(private val modeFile: File) {
    fun readMode(): Int? = runCatching {
        modeFile.readText().trim().toIntOrNull()?.takeIf { it in MODES }
    }.getOrNull()

    fun applyMode(mode: Int): Boolean {
        if (mode !in MODES) return false
        val current = readMode() ?: return false
        if (current == mode) return true
        return runCatching {
            modeFile.writeText(mode.toString())
            readMode() == mode
        }.getOrDefault(false)
    }

    companion object {
        val MODES = 0..5
    }
}
