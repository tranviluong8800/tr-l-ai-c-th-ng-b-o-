package com.vicanton.assistant.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.data.AppPrefs
import com.vicanton.assistant.data.ChatTurn
import com.vicanton.assistant.data.ReadNotificationItem
import com.vicanton.assistant.service.NotificationReaderService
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

private data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

class MainActivity : ComponentActivity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechRecognizer: SpeechRecognizer? = null

    private var isListeningState by mutableStateOf(false)
    private var voiceStatusState by mutableStateOf("Nhấn mic để nói tiếng Việt, Quảng Đông hoặc tiếng Anh")
    private var partialSpokenState by mutableStateOf("")

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            startVoiceInput()
        } else {
            voiceStatusState = "Cần cấp quyền Micro để nhận diện giọng nói"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestInitialRuntimePermissionsIfNeeded()

        val app = applicationContext as ViCantonApp
        val prefs = app.prefs

        setContent {
            val readerEnabled by prefs.readerEnabled.collectAsState()
            val wakeWordEnabled by prefs.wakeWordEnabled.collectAsState()
            val wakeWord by prefs.wakeWord.collectAsState()
            val readerVolume by prefs.readerVolume.collectAsState()
            val speechRate by prefs.speechRate.collectAsState()
            val autoSpeakerOnCall by prefs.autoSpeakerOnCall.collectAsState()
            val selectedPackages by prefs.selectedPackages.collectAsState()
            val replacementDict by prefs.replacementDict.collectAsState()
            val recentNotifications by prefs.recentNotifications.collectAsState()
            val aiProvider by prefs.aiProvider.collectAsState()
            val apiKey by prefs.apiKey.collectAsState()
            val aiModel by prefs.aiModel.collectAsState()
            val autoSpeakAi by prefs.autoSpeakAi.collectAsState()
            val chatHistory by prefs.chatHistory.collectAsState()
            val isSpeaking by app.ttsEngine.isSpeaking.collectAsState()

            var selectedTab by remember { mutableIntStateOf(0) }
            var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(this)) }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        listenerEnabled = isNotificationListenerEnabled(this@MainActivity)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            MainAssistantScreen(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                listenerEnabled = listenerEnabled,
                onOpenNotificationAccess = {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onOpenAppSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                    startActivity(intent)
                },
                onOpenLockAssistant = {
                    val intent = Intent(this, AssistantLockActivity::class.java).apply {
                        putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
                    }
                    startActivity(intent)
                },
                prefs = prefs,
                readerEnabled = readerEnabled,
                wakeWordEnabled = wakeWordEnabled,
                wakeWord = wakeWord,
                readerVolume = readerVolume,
                speechRate = speechRate,
                autoSpeakerOnCall = autoSpeakerOnCall,
                selectedPackages = selectedPackages,
                replacementDict = replacementDict,
                recentNotifications = recentNotifications,
                aiProvider = aiProvider,
                apiKey = apiKey,
                aiModel = aiModel,
                autoSpeakAi = autoSpeakAi,
                chatHistory = chatHistory,
                isSpeaking = isSpeaking,
                isListening = isListeningState,
                voiceStatus = voiceStatusState,
                partialSpoken = partialSpokenState,
                onMicClick = {
                    if (isListeningState) {
                        stopVoiceInput()
                    } else {
                        ensureMicAndStartVoice()
                    }
                },
                onStopSpeech = {
                    app.ttsEngine.stop()
                },
                onSendTextPrompt = { promptText ->
                    handleUserMessage(promptText, prefs, app)
                }
            )
        }
    }

    private fun requestInitialRuntimePermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (needed.isNotEmpty()) {
            runtimePermissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun ensureMicAndStartVoice() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startVoiceInput()
        } else {
            runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
    }

    private fun startVoiceInput() {
        val app = applicationContext as ViCantonApp
        app.ttsEngine.stop()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatusState = "Thiết bị không hỗ trợ SpeechRecognizer"
            return
        }

        stopVoiceInput()
        partialSpokenState = ""

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListeningState = true
                voiceStatusState = "Đang nghe..."
            }

            override fun onBeginningOfSpeech() {
                voiceStatusState = "Đang nhận giọng nói..."
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListeningState = false
                voiceStatusState = "Đang xử lý..."
            }

            override fun onError(error: Int) {
                isListeningState = false
                voiceStatusState = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe rõ, thử lại nhé"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Hết thời gian nghe"
                    else -> "Lỗi nhận giọng nói ($error)"
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningState = false
                partialSpokenState = ""
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    handleUserMessage(text, app.prefs, app)
                } else {
                    voiceStatusState = "Không nhận diện được câu nói"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    partialSpokenState = text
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

    private fun stopVoiceInput() {
        isListeningState = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun handleUserMessage(rawInput: String, prefs: AppPrefs, app: ViCantonApp) {
        val clean = rawInput.trim()
        if (clean.isEmpty()) return

        prefs.appendChatTurn("user", clean)
        voiceStatusState = "Đang xử lý: $clean"

        when (val cmd = app.commandRouter.route(clean)) {
            is CommandResult.Executed -> {
                voiceStatusState = cmd.spokenFeedback
                prefs.appendChatTurn("assistant", cmd.spokenFeedback)
                if (prefs.autoSpeakAi.value) {
                    app.ttsEngine.speakAssistant(cmd.spokenFeedback)
                }
            }

            is CommandResult.NeedsAi -> {
                val apiKey = prefs.apiKey.value.trim()
                val provider = prefs.aiProvider.value.trim().lowercase(Locale.ROOT)
                val model = prefs.aiModel.value.trim().ifEmpty { "gemini-2.5-flash" }

                if (apiKey.isEmpty()) {
                    val msg = "Bạn chưa nhập API Key ở tab Cài đặt."
                    voiceStatusState = msg
                    prefs.appendChatTurn("assistant", msg)
                    if (prefs.autoSpeakAi.value) {
                        app.ttsEngine.speakAssistant(msg)
                    }
                    return
                }

                activityScope.launch {
                    voiceStatusState = "Đang gọi AI..."
                    val reply = withContext(Dispatchers.IO) {
                        askAi(provider, apiKey, model, cmd.query, prefs.chatHistory.value)
                    }
                    voiceStatusState = "Sẵn sàng"
                    prefs.appendChatTurn("assistant", reply)
                    if (prefs.autoSpeakAi.value) {
                        app.ttsEngine.speakAssistant(reply)
                    }
                }
            }
        }
    }

    private fun askAi(
        provider: String,
        apiKey: String,
        model: String,
        prompt: String,
        history: List<ChatTurn>
    ): String {
        return try {
            if (provider == "openai") {
                val url = URL("https://api.openai.com/v1/chat/completions")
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
                        .put("content", "Bạn là trợ lý ViCanton. Trả lời ngắn gọn, rõ ràng, tự nhiên.")
                )
                history.takeLast(8).forEach { turn ->
                    messages.put(
                        JSONObject()
                            .put("role", if (turn.role == "assistant") "assistant" else "user")
                            .put("content", turn.content)
                    )
                }
                messages.put(JSONObject().put("role", "user").put("content", prompt))

                val body = JSONObject()
                    .put("model", model.ifEmpty { "gpt-4o-mini" })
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
                    return "Lỗi OpenAI: ${json.optJSONObject("error")?.optString("message") ?: "HTTP ${conn.responseCode}"}"
                }
                json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { "Không có nội dung phản hồi." }
            } else {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    doOutput = true
                }

                val contents = JSONArray()
                history.takeLast(8).forEach { turn ->
                    contents.put(
                        JSONObject()
                            .put("role", if (turn.role == "assistant") "model" else "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", turn.content)))
                    )
                }
                contents.put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )

                val body = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put("text", "Bạn là trợ lý ViCanton. Trả lời ngắn gọn, rõ ràng, tự nhiên.")
                            )
                        )
                    )
                    .put("contents", contents)

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                    writer.flush()
                }

                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val raw = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                conn.disconnect()

                val json = JSONObject(raw)
                if (conn.responseCode !in 200..299) {
                    return "Lỗi Gemini: ${json.optJSONObject("error")?.optString("message") ?: "HTTP ${conn.responseCode}"}"
                }
                val parts = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?: return "Không có phản hồi từ Gemini."

                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                    if (t.isNotEmpty()) sb.append(t)
                }
                sb.toString().trim().ifEmpty { "Không có nội dung phản hồi." }
            }
        } catch (e: Exception) {
            "Lỗi kết nối AI: ${e.message ?: "không xác định"}"
        }
    }

    private fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val targetComponent = ComponentName(context, NotificationReaderService::class.java).flattenToString()
        val flatComponent = ComponentName(context, NotificationReaderService::class.java).flattenToShortString()
        return enabledListeners.split(":").any {
            it.equals(targetComponent, ignoreCase = true) || it.equals(flatComponent, ignoreCase = true)
        }
    }

    override fun onDestroy() {
        stopVoiceInput()
        activityScope.cancel()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainAssistantScreen(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    listenerEnabled: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLockAssistant: () -> Unit,
    prefs: AppPrefs,
    readerEnabled: Boolean,
    wakeWordEnabled: Boolean,
    wakeWord: String,
    readerVolume: Float,
    speechRate: Float,
    autoSpeakerOnCall: Boolean,
    selectedPackages: Set<String>,
    replacementDict: Map<String, String>,
    recentNotifications: List<ReadNotificationItem>,
    aiProvider: String,
    apiKey: String,
    aiModel: String,
    autoSpeakAi: Boolean,
    chatHistory: List<ChatTurn>,
    isSpeaking: Boolean,
    isListening: Boolean,
    voiceStatus: String,
    partialSpoken: String,
    onMicClick: () -> Unit,
    onStopSpeech: () -> Unit,
    onSendTextPrompt: (String) -> Unit
) {
    val headerBrush = Brush.horizontalGradient(
        colors = listOf(Color(0xFF1565C0), Color(0xFF00838F))
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ViCanton Assistant",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (listenerEnabled) "Thông báo: Đã cấp quyền" else "Thông báo: Chưa cấp quyền",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (listenerEnabled) Color(0xFF2E7D32) else Color(0xFFC62828)
                        )
                    }
                },
                actions = {
                    if (isSpeaking) {
                        IconButton(onClick = onStopSpeech) {
                            Icon(Icons.Default.Stop, contentDescription = "Dừng đọc")
                        }
                    }
                    IconButton(onClick = onOpenLockAssistant) {
                        Icon(Icons.Default.Lock, contentDescription = "Màn hình khóa")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { onSelectTab(0) },
                    icon = { Icon(Icons.Default.Chat, contentDescription = "Trợ lý") },
                    label = { Text("Trợ lý") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { onSelectTab(1) },
                    icon = { Icon(Icons.Default.NotificationsActive, contentDescription = "Đọc thông báo") },
                    label = { Text("Thông báo") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { onSelectTab(2) },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Cài đặt") },
                    label = { Text("Cài đặt") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> AssistantChatTab(
                    headerBrush = headerBrush,
                    chatHistory = chatHistory,
                    voiceStatus = voiceStatus,
                    partialSpoken = partialSpoken,
                    isListening = isListening,
                    onMicClick = onMicClick,
                    onSendTextPrompt = onSendTextPrompt,
                    onClearHistory = { prefs.clearChatHistory() }
                )

                1 -> ReaderConfigTab(
                    prefs = prefs,
                    listenerEnabled = listenerEnabled,
                    readerEnabled = readerEnabled,
                    readerVolume = readerVolume,
                    speechRate = speechRate,
                    selectedPackages = selectedPackages,
                    replacementDict = replacementDict,
                    recentNotifications = recentNotifications,
                    onOpenNotificationAccess = onOpenNotificationAccess
                )

                else -> SettingsTab(
                    prefs = prefs,
                    wakeWordEnabled = wakeWordEnabled,
                    wakeWord = wakeWord,
                    autoSpeakerOnCall = autoSpeakerOnCall,
                    aiProvider = aiProvider,
                    apiKey = apiKey,
                    aiModel = aiModel,
                    autoSpeakAi = autoSpeakAi,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenLockAssistant = onOpenLockAssistant
                )
            }
        }
    }
}

@Composable
private fun AssistantChatTab(
    headerBrush: Brush,
    chatHistory: List<ChatTurn>,
    voiceStatus: String,
    partialSpoken: String,
    isListening: Boolean,
    onMicClick: () -> Unit,
    onSendTextPrompt: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBrush)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = voiceStatus,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (partialSpoken.isNotBlank()) {
                        Text(
                            text = "Đang nghe: $partialSpoken",
                            color = Color(0xFFE0F7FA),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (chatHistory.isNotEmpty()) {
                    IconButton(onClick = onClearHistory) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Xóa hội thoại",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatHistory) { turn ->
                val isUser = turn.role == "user"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (isUser) Color(0xFF1565C0) else Color(0xFFECEFF1),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(0.85f)
                    ) {
                        Text(
                            text = turn.content,
                            color = if (isUser) Color.White else Color(0xFF1A1C1E),
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Nhập câu hỏi hoặc lệnh...") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val q = inputText.trim()
                    if (q.isNotEmpty()) {
                        inputText = ""
                        onSendTextPrompt(q)
                    }
                }
            ) {
                Icon(Icons.Default.Send, contentDescription = "Gửi")
            }
            Spacer(modifier = Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isListening) Color(0xFFD32F2F) else Color(0xFF1565C0))
                    .clickable { onMicClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = "Mic",
                    tint = Color.White
                )
            }
        }
    }
}

@SuppressLint("QueryPermissionsNeeded")
@Composable
private fun ReaderConfigTab(
    prefs: AppPrefs,
    listenerEnabled: Boolean,
    readerEnabled: Boolean,
    readerVolume: Float,
    speechRate: Float,
    selectedPackages: Set<String>,
    replacementDict: Map<String, String>,
    recentNotifications: List<ReadNotificationItem>,
    onOpenNotificationAccess: () -> Unit
) {
    val context = LocalContext.current
    var dictKey by remember { mutableStateOf("") }
    var dictValue by remember { mutableStateOf("") }

    val installedApps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName.orEmpty()
                val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (pkg.isNotEmpty() && pkg != context.packageName) {
                    InstalledAppInfo(pkg, label.ifEmpty { pkg })
                } else {
                    null
                }
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!listenerEnabled) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Chưa bật quyền đọc thông báo",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB71C1C)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(onClick = onOpenNotificationAccess) {
                        Text("Mở Cài đặt Truy cập thông báo")
                    }
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bật đọc thông báo", fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = readerEnabled,
                        onCheckedChange = { prefs.setReaderEnabled(it) }
                    )
                }

                Text("Âm lượng đọc: ${(readerVolume * 100).toInt()}%")
                Slider(
                    value = readerVolume,
                    onValueChange = { prefs.setReaderVolume(it) }
                )

                Text("Tốc độ đọc: ${String.format(Locale.US, "%.2fx", speechRate)}")
                Slider(
                    value = speechRate,
                    onValueChange = { prefs.setSpeechRate(it) },
                    valueRange = 0.5f..2.0f
                )
            }
        }

        Card {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Từ điển thay thế phát âm", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dictKey,
                        onValueChange = { dictKey = it },
                        label = { Text("Từ gốc") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = dictValue,
                        onValueChange = { dictValue = it },
                        label = { Text("Đọc thành") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    IconButton(
                        onClick = {
                            if (dictKey.isNotBlank() && dictValue.isNotBlank()) {
                                prefs.upsertReplacement(dictKey, dictValue)
                                dictKey = ""
                                dictValue = ""
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Thêm từ")
                    }
                }

                replacementDict.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("$k  →  $v", modifier = Modifier.weight(1f))
                        IconButton(onClick = { prefs.removeReplacement(k) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Xóa")
                        }
                    }
                }
            }
        }

        Card {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Ứng dụng được đọc (để trống = đọc tất cả)",
                    fontWeight = FontWeight.SemiBold
                )
                installedApps.take(30).forEach { appInfo ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val nextChecked = appInfo.packageName !in selectedPackages
                                prefs.togglePackage(appInfo.packageName, nextChecked)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = appInfo.packageName in selectedPackages,
                            onCheckedChange = { checked ->
                                prefs.togglePackage(appInfo.packageName, checked)
                            }
                        )
                        Column {
                            Text(appInfo.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                appInfo.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.Gray
                            )
                        }
                    }
                }
            }
        }

        Card {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Thông báo đã đọc gần đây", fontWeight = FontWeight.SemiBold)
                if (recentNotifications.isEmpty()) {
                    Text("Chưa có thông báo nào được đọc.", color = Color.Gray)
                } else {
                    recentNotifications.take(15).forEach { item ->
                        Text(
                            text = "[${item.timeLabel}] ${item.appName}: ${item.text}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    prefs: AppPrefs,
    wakeWordEnabled: Boolean,
    wakeWord: String,
    autoSpeakerOnCall: Boolean,
    aiProvider: String,
    apiKey: String,
    aiModel: String,
    autoSpeakAi: Boolean,
    onOpenAppSettings: () -> Unit,
    onOpenLockAssistant: () -> Unit
) {
    var providerDraft by remember(aiProvider) { mutableStateOf(aiProvider) }
    var apiKeyDraft by remember(apiKey) { mutableStateOf(apiKey) }
    var modelDraft by remember(aiModel) { mutableStateOf(aiModel) }
    var autoSpeakDraft by remember(autoSpeakAi) { mutableStateOf(autoSpeakAi) }
    var wakeWordDraft by remember(wakeWord) { mutableStateOf(wakeWord) }
    var savedNotice by remember { mutableStateOf("") }

    LaunchedEffect(aiProvider, apiKey, aiModel, autoSpeakAi) {
        providerDraft = aiProvider
        apiKeyDraft = apiKey
        modelDraft = aiModel
        autoSpeakDraft = autoSpeakAi
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Cấu hình AI", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = providerDraft == "gemini",
                        onClick = {
                            providerDraft = "gemini"
                            if (modelDraft.startsWith("gpt-")) modelDraft = "gemini-2.5-flash"
                        },
                        label = { Text("Gemini") }
                    )
                    FilterChip(
                        selected = providerDraft == "openai",
                        onClick = {
                            providerDraft = "openai"
                            if (modelDraft.startsWith("gemini-")) modelDraft = "gpt-4o-mini"
                        },
                        label = { Text("OpenAI") }
                    )
                }

                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    label = { Text("Model") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = { Text("API Key") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tự động đọc câu trả lời AI")
                    Switch(
                        checked = autoSpeakDraft,
                        onCheckedChange = { autoSpeakDraft = it }
                    )
                }

                Button(
                    onClick = {
                        prefs.updateAiSettings(providerDraft, apiKeyDraft, modelDraft, autoSpeakDraft)
                        savedNotice = "Đã lưu cấu hình AI"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                ) {
                    Text("Lưu cấu hình AI")
                }

                if (savedNotice.isNotEmpty()) {
                    Text(savedNotice, color = Color(0xFF2E7D32), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Từ khóa đánh thức & Cuộc gọi", fontWeight = FontWeight.SemiBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bật từ khóa đánh thức")
                    Switch(
                        checked = wakeWordEnabled,
                        onCheckedChange = { prefs.setWakeWordEnabled(it) }
                    )
                }

                OutlinedTextField(
                    value = wakeWordDraft,
                    onValueChange = {
                        wakeWordDraft = it
                        prefs.setWakeWord(it)
                    },
                    label = { Text("Từ khóa đánh thức") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tự bật loa ngoài khi bắt máy")
                    Switch(
                        checked = autoSpeakerOnCall,
                        onCheckedChange = { prefs.setAutoSpeakerOnCall(it) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenLockAssistant,
                modifier = Modifier.weight(1f)
            ) {
                Text("Mở màn hình khóa")
            }
            OutlinedButton(
                onClick = onOpenAppSettings,
                modifier = Modifier.weight(1f)
            ) {
                Text("Quyền ứng dụng")
            }
        }
    }
}
