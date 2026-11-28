package com.vicanton.assistant.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.service.AssistantForegroundService
import kotlinx.coroutines.launch

class AssistantLockActivity : ComponentActivity() {

    private var speechRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        turnOnLockScreenFlags()

        val initialCommand = intent?.getStringExtra(EXTRA_INITIAL_COMMAND)?.trim().orEmpty()
        val autoListen = intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) ?: false

        AssistantForegroundService.startService(
            this,
            AssistantForegroundService.ACTION_PAUSE_FOR_INTERACTION
        )

        setContent {
            MaterialTheme {
                AssistantSheetScreen(
                    initialCommand = initialCommand,
                    autoListen = autoListen,
                    onStartVoiceInput = { onResult, onError ->
                        startSingleCommandRecognition(onResult, onError)
                    },
                    onDismiss = { finish() }
                )
            }
        }

        if (initialCommand.isNotEmpty()) {
            lifecycleScope.launch {
                processCommand(initialCommand) {}
            }
        }
    }

    override fun onDestroy() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        AssistantForegroundService.startService(
            this,
            AssistantForegroundService.ACTION_RESUME_AFTER_INTERACTION
        )
        super.onDestroy()
    }

    private fun turnOnLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }

    private fun startSingleCommandRecognition(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                onError("Không nghe rõ lệnh (mã lỗi: $error)")
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    onResult(text)
                } else {
                    onError("Không nhận diện được giọng nói.")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
        }
        recognizer.startListening(recIntent)
    }

    private suspend fun processCommand(
        command: String,
        onReplyReady: (String) -> Unit
    ) {
        val app = ViCantonApp.instance
        when (val routed = app.commandRouter.route(command)) {
            is CommandResult.Executed -> {
                onReplyReady(routed.spokenFeedback)
                app.ttsEngine.speakAssistantReply(routed.spokenFeedback)
            }
            is CommandResult.NeedsAi -> {
                app.prefs.appendChatTurn("user", routed.query)
                val res = app.aiClient.ask(
                    provider = app.prefs.aiProvider.value,
                    apiKey = app.prefs.apiKey.value,
                    model = app.prefs.aiModel.value,
                    history = app.prefs.chatHistory.value,
                    prompt = routed.query
                )
                val reply = res.getOrElse { "Lỗi AI: ${it.message ?: "không xác định"}" }
                app.prefs.appendChatTurn("assistant", reply)
                onReplyReady(reply)
                if (app.prefs.autoSpeakAi.value) {
                    app.ttsEngine.speakAssistantReply(reply)
                }
            }
        }
    }

    companion object {
        const val EXTRA_INITIAL_COMMAND = "extra_initial_command"
        const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
    }
}

@Composable
private fun AssistantSheetScreen(
    initialCommand: String,
    autoListen: Boolean,
    onStartVoiceInput: ((String) -> Unit, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val app = ViCantonApp.instance
    val scope = rememberCoroutineScope()
    val history by app.prefs.chatHistory.collectAsState()

    var inputText by remember { mutableStateOf(initialCommand) }
    var statusText by remember {
        mutableStateOf(
            if (initialCommand.isNotEmpty()) "Đang xử lý lệnh..."
            else if (autoListen) "Đang nghe lệnh..."
            else "Sẵn sàng nhận lệnh"
        )
    }
    var lastReply by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(initialCommand.isNotEmpty()) }

    fun triggerVoice() {
        isBusy = true
        statusText = "Đang nghe bạn nói..."
        onStartVoiceInput(
            { heard ->
                inputText = heard
                statusText = "Đang xử lý: $heard"
                scope.launch {
                    val routed = app.commandRouter.route(heard)
                    when (routed) {
                        is CommandResult.Executed -> {
                            lastReply = routed.spokenFeedback
                            statusText = "Đã thực thi"
                            isBusy = false
                            app.ttsEngine.speakAssistantReply(routed.spokenFeedback)
                        }
                        is CommandResult.NeedsAi -> {
                            app.prefs.appendChatTurn("user", routed.query)
                            val res = app.aiClient.ask(
                                provider = app.prefs.aiProvider.value,
                                apiKey = app.prefs.apiKey.value,
                                model = app.prefs.aiModel.value,
                                history = app.prefs.chatHistory.value,
                                prompt = routed.query
                            )
                            val reply = res.getOrElse { "Lỗi AI: ${it.message ?: "không xác định"}" }
                            app.prefs.appendChatTurn("assistant", reply)
                            lastReply = reply
                            statusText = "Hoàn tất"
                            isBusy = false
                            if (app.prefs.autoSpeakAi.value) {
                                app.ttsEngine.speakAssistantReply(reply)
                            }
                        }
                    }
                }
            },
            { err ->
                statusText = err
                isBusy = false
            }
        )
    }

    LaunchedEffect(autoListen) {
        if (autoListen && initialCommand.isEmpty()) {
            triggerVoice()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            app.ttsEngine.stopSpeaking()
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ViCanton Assistant", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Đóng")
                    }
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                if (lastReply.isNotEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = lastReply,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                } else if (history.isNotEmpty()) {
                    val lastTurn = history.last()
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = lastTurn.content,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nhập hoặc nói lệnh") },
                    singleLine = true
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { triggerVoice() },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null)
                        Spacer(modifier = Modifier.height(0.dp))
                        Text(" Nói lệnh")
                    }
                    Button(
                        onClick = {
                            val cmd = inputText.trim()
                            if (cmd.isEmpty()) return@Button
                            isBusy = true
                            statusText = "Đang xử lý..."
                            scope.launch {
                                when (val routed = app.commandRouter.route(cmd)) {
                                    is CommandResult.Executed -> {
                                        lastReply = routed.spokenFeedback
                                        statusText = "Đã thực thi"
                                        isBusy = false
                                        app.ttsEngine.speakAssistantReply(routed.spokenFeedback)
                                    }
                                    is CommandResult.NeedsAi -> {
                                        app.prefs.appendChatTurn("user", routed.query)
                                        val res = app.aiClient.ask(
                                            provider = app.prefs.aiProvider.value,
                                            apiKey = app.prefs.apiKey.value,
                                            model = app.prefs.aiModel.value,
                                            history = app.prefs.chatHistory.value,
                                            prompt = routed.query
                                        )
                                        val reply = res.getOrElse { "Lỗi AI: ${it.message ?: "không xác định"}" }
                                        app.prefs.appendChatTurn("assistant", reply)
                                        lastReply = reply
                                        statusText = "Hoàn tất"
                                        isBusy = false
                                        if (app.prefs.autoSpeakAi.value) {
                                            app.ttsEngine.speakAssistantReply(reply)
                                        }
                                    }
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Gửi")
                    }
                }
            }
        }
    }
}
