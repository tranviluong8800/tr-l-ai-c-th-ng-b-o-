package com.vicanton.assistant.assistant

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

class AudioPlaybackGuard(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun isExternalMusicPlaying(): Boolean {
        val musicActive = audioManager.isMusicActive
        if (!musicActive) return false

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { dev ->
                dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG
            }
        } else {
            @Suppress("DEPRECATION")
            musicActive && !audioManager.isWiredHeadsetOn
        }
    }
}
