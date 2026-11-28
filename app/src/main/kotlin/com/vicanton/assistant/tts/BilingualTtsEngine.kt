package com.vicanton.assistant.tts

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.vicanton.assistant.data.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

data class TtsVoiceStatus(
    val viAvailable: Boolean = false,
    val yueAvailable: Boolean = false,
    val yueFallbackZhHk: Boolean = false,
    val statusText: String = "Đang kiểm tra giọng nói..."
)

private data class SpeechSegment(
    val text: String,
    val isCantonese: Boolean
)

class BilingualTtsEngine(
    private val context: Context,
    private val prefs: AppPrefs,
    private val onSpeakingStateChanged: (Boolean) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val _voiceStatus = MutableStateFlow(TtsVoiceStatus())
    val voiceStatus: StateFlow<TtsVoiceStatus> = _voiceStatus.asStateFlow()

    private val queue = ConcurrentLinkedQueue<SpeechSegment>()
    private var isReady = false
    private var isSpeakingNow = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val viLocale = Locale("vi", "VN")
    private val yueLocale = Locale.Builder().setLanguage("yue").setRegion("HK").build()
    private val zhHkLocale = Locale("zh", "HK")
    private var activeCantoneseLocale: Locale = yueLocale

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                checkVoices()
                setupListener()
                flushQueue()
            } else {
                _voiceStatus.value = TtsVoiceStatus(
                    viAvailable = false,
                    yueAvailable = false,
                    statusText = "Không khởi tạo được TTS"
                )
            }
        }
    }

    fun checkVoices() {
        val engine = tts ?: return
        val viRes = engine.isLanguageAvailable(viLocale)
        val viOk = viRes >= TextToSpeech.LANG_AVAILABLE

        val yueRes = engine.isLanguageAvailable(yueLocale)
        val zhHkRes = engine.isLanguageAvailable(zhHkLocale)

        val (yueOk, fallbackZh, chosenHk) = when {
            yueRes >= TextToSpeech.LANG_AVAILABLE -> Triple(true, false, yueLocale)
            zhHkRes >= TextToSpeech.LANG_AVAILABLE -> Triple(true, true, zhHkLocale)
            else -> Triple(false, false, yueLocale)
        }
        activeCantoneseLocale = chosenHk

        val hkLabel = when {
            yueRes >= TextToSpeech.LANG_AVAILABLE -> "yue-HK (Sẵn sàng)"
            zhHkRes >= TextToSpeech.LANG_AVAILABLE -> "zh-HK fallback (Sẵn sàng)"
            else -> "yue-HK / zh-HK (Thiếu gói giọng)"
        }
        val viLabel = if (viOk) "vi-VN (Sẵn sàng)" else "vi-VN (Thiếu gói giọng)"

        _voiceStatus.value = TtsVoiceStatus(
            viAvailable = viOk,
            yueAvailable = yueOk,
            yueFallbackZhHk = fallbackZh,
            statusText = "$viLabel • $hkLabel"
        )
    }

    fun isDoNotDisturbActive(): Boolean {
        return notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun speakNotification(rawText: String) {
        if (isDoNotDisturbActive()) return
        val normalized = normalizeText(rawText, prefs.replacementDict.value)
        if (normalized.isBlank()) return
        enqueueSegments(splitByLanguage(normalized))
    }

    fun speakAssistantReply(rawText: String) {
        val cleaned = rawText.replace("*", "").replace("#", "").trim()
        if (cleaned.isBlank()) return
        val normalized = normalizeText(cleaned, prefs.replacementDict.value)
        enqueueSegments(splitByLanguage(normalized))
    }

    fun stopSpeaking() {
        queue.clear()
        tts?.stop()
        releaseWakeLockAndNotify(false)
    }

    fun shutdown() {
        stopSpeaking()
        tts?.shutdown()
        tts = null
    }

    private fun enqueueSegments(segments: List<SpeechSegment>) {
        if (segments.isEmpty()) return
        queue.addAll(segments)
        if (isReady && !isSpeakingNow) {
            flushQueue()
        }
    }

    private fun setupListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                acquireShortWakeLock()
                isSpeakingNow = true
                onSpeakingStateChanged(true)
            }

            override fun onDone(utteranceId: String?) {
                if (queue.isNotEmpty()) {
                    flushQueue()
                } else {
                    releaseWakeLockAndNotify(false)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (queue.isNotEmpty()) {
                    flushQueue()
                } else {
                    releaseWakeLockAndNotify(false)
                }
            }
        })
    }

    private fun flushQueue() {
        val engine = tts ?: return
        val next = queue.poll() ?: run {
            releaseWakeLockAndNotify(false)
            return
        }

        val maxAlarmVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val targetAlarmVol = (maxAlarmVol * prefs.readerVolume.value).toInt().coerceIn(0, maxAlarmVol)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetAlarmVol, 0)

        engine.language = if (next.isCantonese) activeCantoneseLocale else viLocale
        engine.setSpeechRate(prefs.speechRate.value)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val params = Bundle().apply {
            putParcelable(TextToSpeech.Engine.KEY_PARAM_AUDIO_ATTRIBUTES, audioAttrs)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        acquireShortWakeLock()
        isSpeakingNow = true
        onSpeakingStateChanged(true)
        engine.speak(next.text, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
    }

    private fun acquireShortWakeLock() {
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ViCanton:TtsWakeLock"
            ).apply { setReferenceCounted(false) }
        }
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(15_000L)
        }
    }

    private fun releaseWakeLockAndNotify(speaking: Boolean) {
        isSpeakingNow = speaking
        if (!speaking && wakeLock?.isHeld == true) {
            try {
                wakeLock?.release()
            } catch (_: Exception) {
            }
        }
        onSpeakingStateChanged(speaking)
    }

    companion object {
        private val cjkRegex = Regex("[\\u4E00-\\u9FFF\\u3400-\\u4DBF]+")

        fun normalizeText(input: String, dict: Map<String, String>): String {
            var out = input.trim()
            dict.entries
                .sortedByDescending { it.key.length }
                .forEach { (k, v) ->
                    val pattern = Regex("\\b${Regex.escape(k)}\\b", RegexOption.IGNORE_CASE)
                    out = out.replace(pattern, v)
                }

            val wordRegex = Regex("\\p{L}{2,}")
            out = wordRegex.replace(out) { match ->
                val token = match.value
                if (!cjkRegex.containsMatchIn(token) && token == token.uppercase(Locale("vi", "VN"))) {
                    token.lowercase(Locale("vi", "VN"))
                } else {
                    token
                }
            }
            return out
        }

        private fun splitByLanguage(text: String): List<SpeechSegment> {
            val segments = mutableListOf<SpeechSegment>()
            val currentBuf = StringBuilder()
            var currentIsHk: Boolean? = null

            for (ch in text) {
                val isHkChar = isCjkCharacter(ch)
                val isNeutral = ch.isWhitespace() || (!ch.isLetter() && !isHkChar)

                if (isNeutral) {
                    currentBuf.append(ch)
                } else {
                    if (currentIsHk != null && currentIsHk != isHkChar) {
                        val flushStr = currentBuf.toString().trim()
                        if (flushStr.isNotEmpty()) {
                            segments.add(SpeechSegment(flushStr, currentIsHk))
                        }
                        currentBuf.clear()
                    }
                    currentIsHk = isHkChar
                    currentBuf.append(ch)
                }
            }

            val tail = currentBuf.toString().trim()
            if (tail.isNotEmpty()) {
                segments.add(SpeechSegment(tail, currentIsHk ?: false))
            }
            return segments
        }

        private fun isCjkCharacter(ch: Char): Boolean {
            val code = ch.code
            return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
        }
    }
}
