package com.vicanton.assistant.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReadNotificationItem(
    val id: String,
    val appName: String,
    val packageName: String,
    val text: String,
    val timeLabel: String
)

data class ChatTurn(
    val role: String,
    val content: String
)

class AppPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("vicanton_prefs", Context.MODE_PRIVATE)

    private val _readerEnabled = MutableStateFlow(prefs.getBoolean("reader_enabled", true))
    val readerEnabled: StateFlow<Boolean> = _readerEnabled.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(prefs.getBoolean("wake_word_enabled", false))
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _wakeWord = MutableStateFlow(prefs.getString("wake_word", "trợ lý ơi") ?: "trợ lý ơi")
    val wakeWord: StateFlow<String> = _wakeWord.asStateFlow()

    private val _readerVolume = MutableStateFlow(prefs.getFloat("reader_volume", 0.8f))
    val readerVolume: StateFlow<Float> = _readerVolume.asStateFlow()

    private val _speechRate = MutableStateFlow(prefs.getFloat("speech_rate", 1.0f))
    val speechRate: StateFlow<Float> = _speechRate.asStateFlow()

    private val _selectedPackages = MutableStateFlow(
        prefs.getStringSet("selected_packages", emptySet())?.toSet() ?: emptySet()
    )
    val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

    private val _replacementDict = MutableStateFlow(loadDict())
    val replacementDict: StateFlow> = _replacementDict.asStateFlow()

    private val _recentNotifications = MutableStateFlow(loadRecentNotifications())
    val recentNotifications: StateFlow<List<ReadNotificationItem>> = _recentNotifications.asStateFlow()

    private val _apiKey = MutableStateFlow(prefs.getString("ai_api_key", "") ?: "")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _aiProvider = MutableStateFlow(prefs.getString("ai_provider", "gemini") ?: "gemini")
    val aiProvider: StateFlow<String> = _aiProvider.asStateFlow()

    private val _aiModel = MutableStateFlow(
        prefs.getString("ai_model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
    )
    val aiModel: StateFlow<String> = _aiModel.asStateFlow()

    private val _autoSpeakAi = MutableStateFlow(prefs.getBoolean("auto_speak_ai", true))
    val autoSpeakAi: StateFlow<Boolean> = _autoSpeakAi.asStateFlow()

    private val _autoSpeakerOnCall = MutableStateFlow(prefs.getBoolean("auto_speaker_call", false))
    val autoSpeakerOnCall: StateFlow<Boolean> = _autoSpeakerOnCall.asStateFlow()

    private val _chatHistory = MutableStateFlow(loadChatHistory())
    val chatHistory: StateFlow<List<ChatTurn>> = _chatHistory.asStateFlow()

    fun setReaderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("reader_enabled", enabled).apply()
        _readerEnabled.value = enabled
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("wake_word_enabled", enabled).apply()
        _wakeWordEnabled.value = enabled
    }

    fun setWakeWord(word: String) {
        val clean = word.trim().lowercase(Locale("vi", "VN")).ifEmpty { "trợ lý ơi" }
        prefs.edit().putString("wake_word", clean).apply()
        _wakeWord.value = clean
    }

    fun setReaderVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        prefs.edit().putFloat("reader_volume", clamped).apply()
        _readerVolume.value = clamped
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        prefs.edit().putFloat("speech_rate", clamped).apply()
        _speechRate.value = clamped
    }

    fun togglePackage(pkg: String, checked: Boolean) {
        val next = _selectedPackages.value.toMutableSet()
        if (checked) next.add(pkg) else next.remove(pkg)
        prefs.edit().putStringSet("selected_packages", next).apply()
        _selectedPackages.value = next
    }

    fun upsertReplacement(key: String, value: String) {
        val k = key.trim()
        val v = value.trim()
        if (k.isEmpty() || v.isEmpty()) return
        val next = _replacementDict.value.toMutableMap().apply { put(k, v) }
        saveDict(next)
        _replacementDict.value = next
    }

    fun removeReplacement(key: String) {
        val next = _replacementDict.value.toMutableMap().apply { remove(key) }
        saveDict(next)
        _replacementDict.value = next
    }

    
