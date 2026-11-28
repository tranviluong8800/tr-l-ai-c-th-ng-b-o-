package com.vicanton.assistant.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.vicanton.assistant.ViCantonApp

class BootAndCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        val act = intent?.action ?: return
        val app = ctx.applicationContext as? ViCantonApp ?: return

        when (act) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                if (app.prefs.wakeWordEnabled.value) {
                    val wakeIntent = Intent(ctx, com.vicanton.assistant.service.AssistantForegroundService::class.java).apply {
                        action = com.vicanton.assistant.service.AssistantForegroundService.ACTION_START_WAKE
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        ctx.startForegroundService(wakeIntent)
                    } else {
                        ctx.startService(wakeIntent)
                    }
                }
            }

            TelephonyManager.ACTION_PHONE_STATE_CHANGED -> {
                val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                if (state == TelephonyManager.EXTRA_STATE_OFFHOOK || state == TelephonyManager.EXTRA_STATE_RINGING) {
                    app.ttsEngine.stop()
                }
            }
        }
    }
}
