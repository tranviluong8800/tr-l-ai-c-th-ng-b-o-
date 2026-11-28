package com.vicanton.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.data.ChatTurn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class AssistantLockActivity : ComponentActivity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechRecognizer: SpeechRecognizer? = null

    private var isListeningState by mutableStateOf(false)
    private var statusTextState by mutableStateOf("Sẵn sàng nghe trên màn hình khóa")
    private var partialTextState by mutableStateOf("")

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceCapture()
        } else {
            statusTextState = "Cần cấp quyền Micro để nhận giọng nói"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureLockScreenFlags()

        val app = applicationContext as ViCantonApp
        val prefs = app.prefs

        setContent {
            val chatHistory by prefs.chatHistory.collectAsState()
            val isSpeaking by app.ttsEngine.isSpeaking.collectAsState()

            LaunchedEffect(Unit) {
                val autoListen = intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true
                if (autoListen) {
                    ensureMicAndListen()
                }
            }

            LockScreenAssistantUi(
                statusText = statusTextState,
                partialText = partialTextState,
                isListening = isListeningState,
                isSpeaking = isSpeaking,
                chatHistory = chatHistory,
                onMicClick = {
                    if (isListeningState) {
                        stopVoiceCapture()
                    } else {
                        ensureMicAndListen()
                    }
                },
                onAnswerCallClick = {
                    val res = app.commandRouter.answerIncomingCall()
                    if (res is CommandResult.Executed) {
                        statusTextState = res.spokenFeedback
                        prefs.appendChatTurn("assistant", res.spokenFeedback)
                        if (prefs.autoSpeakAi.value) {
                            app.ttsEngine.speakAssistant(res.spokenFeedback)
                        }
                    }
                },
                onStopSpeechClick = {
                    app.ttsEngine.stop()
                },
                onCloseClick = {
                    finish()
                }
            )
        }
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
    }

    private fun ensureMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startVoiceCapture()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCapture() {
        val app = applicationContext as ViCantonApp
        app.ttsEngine.stop()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusTextState = "Thiết bị chưa hỗ trợ nhận diện giọng nói"
            return
        }

        stopVoiceCapture()
        partialTextState = ""

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListeningState = true
                statusTextState = "Đang nghe..."
            }

            override fun onBeginningOfSpeech() {
                statusTextState = "Đang nhận giọng nói..."
            }

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListeningState = false
                statusTextState = "Đang xử lý..."
            }

            override fun onError(error: Int) {
                isListeningState = false
                statusTextState = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe rõ, bấm mic để thử lại"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Hết thời gian nghe"
                    SpeechRecognizer.ERROR_AUDIO -> "Lỗi thu âm từ micro"
                    else -> "Lỗi nhận giọng nói ($error)"
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningState = false
                partialTextState = ""
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = matches?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotEmpty()) {
                    handleSpokenQuery(spoken)
                } else {
                    statusTextState = "Không nhận được nội dung nói"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION)
                val text = partials?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    partialTextState = text
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer = recognizer
        recognizer.startListening(intent)
    }

    private fun stopVoiceCapture() {
        isListeningState = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun handleSpokenQuery(spoken: String) {
        val app = applicationContext as ViCantonApp
        val prefs = app.prefs

        prefs.appendChatTurn("user", spoken)
        statusTextState = "Đang xử lý: $spoken"

        when (val cmd = app.commandRouter.route(spoken)) {
            is CommandResult.Executed -> {
                statusTextState = cmd.spokenFeedback
                prefs.appendChatTurn("assistant", cmd.spokenFeedback)
                if (prefs.autoSpeakAi.value) {
                    app.ttsEngine.speakAssistant(cmd.spokenFeedback)
                }
            }

            is CommandResult.NeedsAi -> {
                val prompt = cmd.query
                if (prompt.isBlank()) {
                    statusTextState = "Sẵn sàng nghe"
                    return
                }

                val apiKey = prefs.apiKey.value.trim()
                val provider = prefs.aiProvider.value.trim().lowercase(Locale.ROOT)
                val model = prefs.aiModel.value.trim().ifEmpty { "gemini-2.5-flash" }

                if (apiKey.isEmpty()) {
                    val fallback = "Chưa cấu hình API Key AI trong phần Cài đặt."
                    statusTextState = fallback
                    prefs.appendChatTurn("assistant", fallback)
                    if (prefs.autoSpeakAi.value) {
                        app.ttsEngine.speakAssistant(fallback)
                    }
                    return
                }

                activityScope.launch {
                    statusTextState = "Đang hỏi AI..."
                    val reply = withContext(Dispatchers.IO) {
                        requestAiReply(provider, apiKey, model, prompt, prefs.chatHistory.value)
                    }
                    statusTextState = "Hoàn tất"
                    prefs.appendChatTurn("assistant", reply)
                    if (prefs.autoSpeakAi.value) {
                        app.ttsEngine.speakAssistant(reply)
                    }
                }
            }
        }
    }

    private fun requestAiReply(
        provider: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        history: List<ChatTurn>
    ): String {
        return try {
            if (provider == "openai") {
                requestOpenAiCompat(
                    endpoint = "https://api.openai.com/v1/chat/completions",
                    apiKey = apiKey,
                    model = model.ifEmpty { "gpt-4o-mini" },
                    userPrompt = userPrompt,
                    history = history
                )
            } else {
                requestGemini(
                    apiKey = apiKey,
                    model = model.ifEmpty { "gemini-2.5-flash" },
                    userPrompt = userPrompt,
                    history = history
                )
            }
        } catch (e: Exception) {
            "Lỗi gọi AI: ${e.message ?: "không xác định"}"
        }
    }

    private fun requestGemini(
        apiKey: String,
        model: String,
        userPrompt: String,
        history: List<ChatTurn>
    ): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
        }

        val contentsArray = JSONArray()
        history.takeLast(8).forEach { turn ->
            val role = if (turn.role == "assistant") "model" else "user"
            contentsArray.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", turn.content)))
            )
        }
        contentsArray.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
        )

        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "Bạn là trợ lý giọng nói ViCanton. Trả lời ngắn gọn, rõ ràng, tự nhiên bằng tiếng Việt (hoặc tiếng Quảng/Anh nếu người dùng yêu cầu)."
                        )
                    )
                )
            )
            .put("contents", contentsArray)

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(body.toString())
            writer.flush()
        }

        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val raw = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()

        val json = JSONObject(raw)
        if (conn.responseCode !in 200..299) {
            val errMsg = json.optJSONObject("error")?.optString("message") ?: "HTTP ${conn.responseCode}"
            return "Lỗi Gemini: $errMsg"
        }

        val candidates = json.optJSONArray("candidates") ?: return "Không có phản hồi từ Gemini."
        val first = candidates.optJSONObject(0) ?: return "Không có phản hồi từ Gemini."
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return "Không có nội dung trả lời."
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().trim().ifEmpty { "Trợ lý chưa có câu trả lời." }
    }

    private fun requestOpenAiCompat(
        endpoint: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        history: List<ChatTurn>
    ): String {
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
        }

        val messages = JSONArray().put(
            JSONObject()
                .put("role", "system")
                .put("content", "Bạn là trợ lý giọng nói ViCanton. Trả lời ngắn gọn, rõ ràng bằng tiếng Việt.")
        )
        history.takeLast(8).forEach { turn ->
            messages.put(
                JSONObject()
                    .put("role", if (turn.role == "assistant") "assistant" else "user")
                    .put("content", turn.content)
            )
        }
        messages.put(
            JSONObject()
                .put("role", "user")
                .put("content", userPrompt)
        )

        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(body.toString())
            writer.flush()
        }

        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val raw = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()

        val json = JSONObject(raw)
        if (conn.responseCode !in 200..299) {
            val errMsg = json.optJSONObject("error")?.optString("message") ?: "HTTP ${conn.responseCode}"
            return "Lỗi API: $errMsg"
        }

        val choices = json.optJSONArray("choices") ?: return "Không có phản hồi."
        val msg = choices.optJSONObject(0)?.optJSONObject("message")
        return msg?.optString("content")?.trim().orEmpty().ifEmpty { "Không có nội dung trả lời." }
    }

    override fun onDestroy() {
        stopVoiceCapture()
        activityScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
    }
}

@Composable
private fun LockScreenAssistantUi(
    statusText: String,
    partialText: String,
    isListening: Boolean,
    isSpeaking: Boolean,
    chatHistory: List<ChatTurn>,
    onMicClick: () -> Unit,
    onAnswerCallClick: () -> Unit,
    onStopSpeechClick: () -> Unit,
    onCloseClick: () -> Unit
) {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF0E1621), Color(0xFF172436), Color(0xFF0B1018))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ViCanton Lock Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFAEC3DC)
                    )
                }
                IconButton(onClick = onCloseClick) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng",
                        tint = Color.White
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (partialText.isNotBlank()) {
                    item {
                        Surface(
                            color = Color(0xFF233752),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "Đang nghe: $partialText",
                                modifier = Modifier.padding(12.dp),
                                color = Color(0xFFD9EBFF),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                items(chatHistory.takeLast(12)) { turn ->
                    val isUser = turn.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (isUser) Color(0xFF1F5FA8) else Color(0xFF1D2B3E),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(0.86f)
                        ) {
                            Text(
                                text = turn.content,
                                modifier = Modifier.padding(12.dp),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onAnswerCallClick) {
                        Icon(
                            imageVector = Icons.Default.PhoneInTalk,
                            contentDescription = null,
                            tint = Color(0xFF8EC5FC),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Bắt máy", color = Color.White)
                    }

                    if (isSpeaking) {
                        OutlinedButton(onClick = onStopSpeechClick) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = null,
                                tint = Color(0xFFFF9E9E),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Tắt đọc", color = Color.White)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onMicClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isListening) Color(0xFFD93848) else Color(0xFF2575FC)
                    ),
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = "Micro",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}
