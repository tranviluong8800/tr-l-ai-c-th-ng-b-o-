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
    val appName: String,
    val text: String,
    val timeLabel: String
)

data class ChatTurn(
    val role: String,
    val content: String
)

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("vicanton_assistant_prefs", Context.MODE_PRIVATE)

    private val _readerEnabled = MutableStateFlow(prefs.getBoolean(KEY_READER_ENABLED, true))
    val readerEnabled: StateFlow<Boolean> = _readerEnabled.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false))
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _wakeWord = MutableStateFlow(prefs.getString(KEY_WAKE_WORD, "trợ lý") ?: "trợ lý")
    val wakeWord: StateFlow<String> = _wakeWord.asStateFlow()

    private val _readerVolume = MutableStateFlow(prefs.getFloat(KEY_READER_VOLUME, 0.85f))
    val readerVolume: StateFlow<Float> = _readerVolume.asStateFlow()

    private val _speechRate = MutableStateFlow(prefs.getFloat(KEY_SPEECH_RATE, 1.0f))
    val speechRate: StateFlow<Float> = _speechRate.asStateFlow()

    private val _autoSpeakerOnCall = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SPEAKER_ON_CALL, true))
    val autoSpeakerOnCall: StateFlow<Boolean> = _autoSpeakerOnCall.asStateFlow()

    private val _selectedPackages = MutableStateFlow(loadSelectedPackages())
    val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

    private val _replacementDict = MutableStateFlow(loadDict())
    val replacementDict: StateFlow<Map<String, String>> = _replacementDict.asStateFlow()

    private val _recentNotifications = MutableStateFlow(loadRecentNotifications())
    val recentNotifications: StateFlow<List<ReadNotificationItem>> = _recentNotifications.asStateFlow()

    private val _aiProvider = MutableStateFlow(prefs.getString(KEY_AI_PROVIDER, "gemini") ?: "gemini")
    val aiProvider: StateFlow<String> = _aiProvider.asStateFlow()

    private val _apiKey = MutableStateFlow(prefs.getString(KEY_API_KEY, "") ?: "")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _aiModel = MutableStateFlow(prefs.getString(KEY_AI_MODEL, "gemini-2.5-flash") ?: "gemini-2.5-flash")
    val aiModel: StateFlow<String> = _aiModel.asStateFlow()

    private val _autoSpeakAi = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SPEAK_AI, true))
    val autoSpeakAi: StateFlow<Boolean> = _autoSpeakAi.asStateFlow()

    private val _chatHistory = MutableStateFlow(loadChatHistory())
    val chatHistory: StateFlow<List<ChatTurn>> = _chatHistory.asStateFlow()

    fun setReaderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READER_ENABLED, enabled).apply()
        _readerEnabled.value = enabled
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, enabled).apply()
        _wakeWordEnabled.value = enabled
    }

    fun setWakeWord(word: String) {
        val clean = word.trim().ifEmpty { "trợ lý" }
        prefs.edit().putString(KEY_WAKE_WORD, clean).apply()
        _wakeWord.value = clean
    }

    fun setReaderVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        prefs.edit().putFloat(KEY_READER_VOLUME, clamped).apply()
        _readerVolume.value = clamped
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        prefs.edit().putFloat(KEY_SPEECH_RATE, clamped).apply()
        _speechRate.value = clamped
    }

    fun setAutoSpeakerOnCall(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SPEAKER_ON_CALL, enabled).apply()
        _autoSpeakerOnCall.value = enabled
    }

    fun togglePackage(packageName: String, checked: Boolean) {
        val next = _selectedPackages.value.toMutableSet()
        if (checked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet(KEY_SELECTED_PACKAGES, next).apply()
        _selectedPackages.value = next
    }

    fun upsertReplacement(key: String, value: String) {
        val k = key.trim()
        val v = value.trim()
        if (k.isEmpty() || v.isEmpty()) return
        val next = _replacementDict.value.toMutableMap()
        next[k] = v
        saveDict(next)
        _replacementDict.value = next
    }

    fun removeReplacement(key: String) {
        val next = _replacementDict.value.toMutableMap()
        next.remove(key)
        saveDict(next)
        _replacementDict.value = next
    }

    fun addReadNotification(appName: String, text: String) {
        val timeLabel = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val next = (listOf(ReadNotificationItem(appName, text, timeLabel)) + _recentNotifications.value).take(50)
        saveRecentNotifications(next)
        _recentNotifications.value = next
    }

    fun updateAiSettings(provider: String, apiKey: String, model: String, autoSpeak: Boolean) {
        prefs.edit()
            .putString(KEY_AI_PROVIDER, provider)
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_AI_MODEL, model.trim())
            .putBoolean(KEY_AUTO_SPEAK_AI, autoSpeak)
            .apply()
        _aiProvider.value = provider
        _apiKey.value = apiKey.trim()
        _aiModel.value = model.trim()
        _autoSpeakAi.value = autoSpeak
    }

    fun appendChatTurn(role: String, content: String) {
        val next = (_chatHistory.value + ChatTurn(role, content)).takeLast(30)
        saveChatHistory(next)
        _chatHistory.value = next
    }

    fun clearChatHistory() {
        prefs.edit().remove(KEY_CHAT_HISTORY).apply()
        _chatHistory.value = emptyList()
    }

    private fun loadSelectedPackages(): Set<String> {
        return prefs.getStringSet(KEY_SELECTED_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    private fun loadDict(): Map<String, String> {
        val raw = prefs.getString(KEY_DICT, "{}") ?: "{}"
        return try {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, obj.optString(k, ""))
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun saveDict(dict: Map<String, String>) {
        val obj = JSONObject()
        dict.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_DICT, obj.toString()).apply()
    }

    private fun loadRecentNotifications(): List<ReadNotificationItem> {
        val raw = prefs.getString(KEY_RECENT_NOTIFS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    add(
                        ReadNotificationItem(
                            appName = item.optString("appName", ""),
                            text = item.optString("text", ""),
                            timeLabel = item.optString("timeLabel", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRecentNotifications(items: List<ReadNotificationItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("appName", item.appName)
                    .put("text", item.text)
                    .put("timeLabel", item.timeLabel)
            )
        }
        prefs.edit().putString(KEY_RECENT_NOTIFS, arr.toString()).apply()
    }

    private fun loadChatHistory(): List<ChatTurn> {
        val raw = prefs.getString(KEY_CHAT_HISTORY, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    add(
                        ChatTurn(
                            role = item.optString("role", "user"),
                            content = item.optString("content", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveChatHistory(turns: List<ChatTurn>) {
        val arr = JSONArray()
        turns.forEach { turn ->
            arr.put(
                JSONObject()
                    .put("role", turn.role)
                    .put("content", turn.content)
            )
        }
        prefs.edit().putString(KEY_CHAT_HISTORY, arr.toString()).apply()
    }

    companion object {
        private const val KEY_READER_ENABLED = "reader_enabled"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_WORD = "wake_word"
        private const val KEY_READER_VOLUME = "reader_volume"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_AUTO_SPEAKER_ON_CALL = "auto_speaker_on_call"
        private const val KEY_SELECTED_PACKAGES = "selected_packages"
        private const val KEY_DICT = "replacement_dict"
        private const val KEY_RECENT_NOTIFS = "recent_notifications"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_AI_MODEL = "ai_model"
        private const val KEY_AUTO_SPEAK_AI = "auto_speak_ai"
        private const val KEY_CHAT_HISTORY = "chat_history"
    }
}
