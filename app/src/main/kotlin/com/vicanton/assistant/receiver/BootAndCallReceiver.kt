package com.vicanton.assistant.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.service.AssistantForegroundService

class BootAndCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? ViCantonApp ?: return

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (app.prefs.wakeWordEnabled.value) {
                    AssistantForegroundService.startService(context)
                }
            }
            TelephonyManager.ACTION_PHONE_STATE_CHANGED -> {
                @Suppress("DEPRECATION")
                val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                if (state == TelephonyManager.EXTRA_STATE_RINGING) {
                    app.ttsEngine.stopSpeaking()
                    AssistantForegroundService.startService(
                        context,
                        AssistantForegroundService.ACTION_LISTEN_FOR_CALL
                    )
                }
            }
        }
    }
}
