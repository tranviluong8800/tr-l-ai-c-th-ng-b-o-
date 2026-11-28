package com.vicanton.assistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.vicanton.assistant.ai.AiAssistantClient
import com.vicanton.assistant.assistant.VoiceCommandRouter
import com.vicanton.assistant.data.AppPrefs
import com.vicanton.assistant.tts.BilingualTtsEngine

class ViCantonApp : Application() {
    lateinit var prefs: AppPrefs
        private set
    lateinit var ttsEngine: BilingualTtsEngine
        private set
    lateinit var commandRouter: VoiceCommandRouter
        private set
    lateinit var aiClient: AiAssistantClient
        private set

    var onTtsSpeakingChanged: ((Boolean) -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = AppPrefs(this)
        commandRouter = VoiceCommandRouter(this, prefs)
        aiClient = AiAssistantClient()
        ttsEngine = BilingualTtsEngine(this, prefs) { speaking ->
            onTtsSpeakingChanged?.invoke(speaking)
        }
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val fgChannel = NotificationChannel(
                CHANNEL_FG_ID,
                "Trợ lý chạy nền",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Duy trì lắng nghe từ khóa và chống ngủ đông"
            }
            nm.createNotificationChannel(fgChannel)
        }
    }

    companion object {
        const val CHANNEL_FG_ID = "vicanton_fg_channel"
        lateinit var instance: ViCantonApp
            private set
    }
}
