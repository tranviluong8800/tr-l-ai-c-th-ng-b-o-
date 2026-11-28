package com.vicanton.assistant.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.vicanton.assistant.data.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class BilingualTtsEngine(
    private val context: Context,
    private val prefs: AppPrefs
) {

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var tts: TextToSpeech? = null
    private var viAvailable = false
    private var yueAvailable = false
    private var enAvailable = false

    private val pendingQueue = ArrayDeque<QueuedSpeech>()

    private data class QueuedSpeech(
        val text: String,
        val locale: Locale,
        val useNotificationVolume: Boolean
    )

    init {
        initEngine()
    }

    private fun initEngine() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                _isReady.value = false
                return@TextToSpeech
            }

            val engine = tts ?: return@TextToSpeech
            val viLocale = Locale("vi", "VN")
            val yueLocale = Locale("yue", "HK")
            val enLocale = Locale.US

            viAvailable = isLocaleSupported(engine, viLocale)
            yueAvailable = isLocaleSupported(engine, yueLocale) ||
                isLocaleSupported(engine, Locale("zh", "HK"))
            enAvailable = isLocaleSupported(engine, enLocale)

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    flushNext()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    flushNext()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    flushNext()
                }
            })

            _isReady.value = true
            flushNext()
        }
    }

    private fun isLocaleSupported(engine: TextToSpeech, locale: Locale): Boolean {
        return try {
            val res = engine.isLanguageAvailable(locale)
            res == TextToSpeech.LANG_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
        } catch (_: Exception) {
            false
        }
    }

    fun speakNotification(appLabel: String, content: String) {
        val clean = content.trim()
        if (clean.isEmpty()) return
        speakText("$appLabel: $clean", useNotificationVolume = true)
    }

    fun speakAssistant(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        speakText(clean, useNotificationVolume = false)
    }

    fun speakText(text: String, useNotificationVolume: Boolean = false) {
        val segments = splitMixedSegments(text)
        if (segments.isEmpty()) return

        for (seg in segments) {
            if (seg.text.isBlank()) continue
            val chosenLocale = pickLocale(seg.kind)
            pendingQueue.addLast(QueuedSpeech(seg.text, chosenLocale, useNotificationVolume))
        }

        if (_isReady.value && !_isSpeaking.value) {
            flushNext()
        }
    }

    fun stop() {
        pendingQueue.clear()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        _isReady.value = false
    }

    private fun flushNext() {
        val engine = tts ?: return
        if (!_isReady.value) return
        if (pendingQueue.isEmpty()) {
            _isSpeaking.value = false
            return
        }

        val next = pendingQueue.removeFirst()
        val rate = prefs.speechRate.value.coerceIn(0.5f, 2.0f)
        val volume = if (next.useNotificationVolume) {
            prefs.readerVolume.value.coerceIn(0f, 1f)
        } else {
            1.0f
        }

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(
                if (next.useNotificationVolume) {
                    AudioAttributes.USAGE_NOTIFICATION
                } else {
                    AudioAttributes.USAGE_MEDIA
                }
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        engine.setAudioAttributes(audioAttrs)
        engine.language = next.locale
        engine.setSpeechRate(rate)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }

        val utteranceId = UUID.randomUUID().toString()
        val result = engine.speak(next.text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            flushNext()
        }
    }

    private fun pickLocale(kind: SegmentKind): Locale {
        return when (kind) {
            SegmentKind.CANTONESE -> {
                if (yueAvailable) Locale("yue", "HK")
                else if (viAvailable) Locale("vi", "VN")
                else Locale.getDefault()
            }
            SegmentKind.ENGLISH -> {
                if (enAvailable) Locale.US
                else if (viAvailable) Locale("vi", "VN")
                else Locale.getDefault()
            }
            SegmentKind.VIETNAMESE -> {
                if (viAvailable) Locale("vi", "VN")
                else Locale.getDefault()
            }
        }
    }

    private enum class SegmentKind {
        VIETNAMESE,
        CANTONESE,
        ENGLISH
    }

    private data class TextSegment(
        val text: String,
        val kind: SegmentKind
    )

    private fun splitMixedSegments(input: String): List<TextSegment> {
        val result = mutableListOf<TextSegment>()
        val buf = StringBuilder()
        var currentKind: SegmentKind? = null

        fun flushBuf() {
            val s = buf.toString().trim()
            val k = currentKind
            if (s.isNotEmpty() && k != null) {
                result.add(TextSegment(s, k))
            }
            buf.setLength(0)
        }

        for (ch in input) {
            val kind = classifyChar(ch)
            if (kind == null) {
                if (buf.isNotEmpty()) {
                    buf.append(ch)
                }
                continue
            }
            if (currentKind != null && kind != currentKind && buf.isNotEmpty()) {
                flushBuf()
            }
            currentKind = kind
            buf.append(ch)
        }
        flushBuf()
        return result
    }

    private fun classifyChar(ch: Char): SegmentKind? {
        val code = ch.code
        if (code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF) {
            return SegmentKind.CANTONESE
        }
        if (ch.isLetter()) {
            val viSpecial = "ăâđêôơưĂÂĐÊÔƠƯáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵÁÀẢÃẠẮẰẲẴẶẤẦẨẪẬÉÈẺẼẸẾỀỂỄỆÍÌỈĨỊÓÒỎÕỌỐỒỔỖỘỚỜỞỠỢÚÙỦŨỤỨỪỬỮỰÝỲỶỸỴ"
            if (ch in viSpecial) {
                return SegmentKind.VIETNAMESE
            }
            return if (code in 0x0041..0x005A || code in 0x0061..0x007A) {
                SegmentKind.ENGLISH
            } else {
                SegmentKind.VIETNAMESE
            }
        }
        return null
    }
}
