/*
 * SPDX-FileCopyrightText: 2025 Paranoid Android
 *                         2026 zylhdrXP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.speaker

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRouting
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.lineageos.settings.R

class ClearSpeakerViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var mediaPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { runnable -> handler.post(runnable) }
    private var audioFocusRequest: AudioFocusRequest? = null
    private var modeListener: AudioManager.OnModeChangedListener? = null
    private var routingListener: AudioRouting.OnRoutingChangedListener? = null

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (focusChange != AudioManager.AUDIOFOCUS_GAIN) {
            stopPlaying()
        }
    }

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private val stopRunnable = Runnable {
        stopPlaying()
    }

    fun toggleClearSpeaker(enabled: Boolean) {
        if (enabled) {
            if (startPlaying()) {
                handler.postDelayed(stopRunnable, 30000)
            }
        } else {
            stopPlaying()
        }
    }

    private fun startPlaying(): Boolean {
        if (audioManager.mode != AudioManager.MODE_NORMAL) {
            return false
        }
        val speaker =
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } ?: run {
                Log.w(TAG, "No built-in speaker output device available")
                return false
            }

        try {
            val attributes =
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

            val request =
                AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener, handler)
                    .build()

            if (audioManager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                return false
            }
            audioFocusRequest = request

            val player = MediaPlayer()
            mediaPlayer = player

            val activeModeListener = AudioManager.OnModeChangedListener { mode ->
                if (mediaPlayer === player && mode != AudioManager.MODE_NORMAL) {
                    stopPlaying()
                }
            }
            audioManager.addOnModeChangedListener(mainExecutor, activeModeListener)
            modeListener = activeModeListener

            audioManager.setParameters("status_earpiece_clean=on")
            player.setAudioAttributes(attributes)
            player.setOnErrorListener { failedPlayer, _, _ ->
                if (mediaPlayer === failedPlayer) {
                    stopPlaying()
                }
                true
            }
            player.isLooping = true
            context.resources.openRawResourceFd(R.raw.clear_speaker_sound).use { file ->
                player.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            }
            if (!player.setPreferredDevice(speaker)) {
                Log.w(TAG, "Failed to route clear speaker playback to built-in speaker")
                stopPlaying()
                return false
            }
            val activeRoutingListener = AudioRouting.OnRoutingChangedListener { router ->
                if (mediaPlayer === router) {
                    val routed = router.routedDevice
                    if (routed != null && routed.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        stopPlaying()
                    }
                }
            }
            player.addOnRoutingChangedListener(activeRoutingListener, handler)
            routingListener = activeRoutingListener
            player.setVolume(1.0f, 1.0f)
            player.prepare()
            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                stopPlaying()
                return false
            }
            player.start()
            _isPlaying.value = true
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play speaker clean sound!", e)
            stopPlaying()
            return false
        }
    }

    fun stopPlaying() {
        handler.removeCallbacks(stopRunnable)
        modeListener?.let { listener ->
            runCatching { audioManager.removeOnModeChangedListener(listener) }
            modeListener = null
        }
        audioFocusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
            audioFocusRequest = null
        }
        val activePlayer = mediaPlayer
        mediaPlayer = null
        val activeRoutingListener = routingListener
        routingListener = null
        activePlayer?.let { player ->
            activeRoutingListener?.let { runCatching { player.removeOnRoutingChangedListener(it) } }
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.reset() }
            player.release()
        }
        audioManager.setParameters("status_earpiece_clean=off")
        _isPlaying.value = false
    }

    override fun onCleared() {
        super.onCleared()
        stopPlaying()
    }

    companion object {
        private const val TAG = "ClearSpeakerViewModel"
    }
}
