package com.vicanton.assistant

import android.app.Application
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

    override fun onCreate() {
        super.onCreate()
        val appPrefs = AppPrefs(this)
        prefs = appPrefs
        ttsEngine = BilingualTtsEngine(this, appPrefs)
        commandRouter = VoiceCommandRouter(this, appPrefs)
    }

    override fun onTerminate() {
        ttsEngine.shutdown()
        super.onTerminate()
    }
}
