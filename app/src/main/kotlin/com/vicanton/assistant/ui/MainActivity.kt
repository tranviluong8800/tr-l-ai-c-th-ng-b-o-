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
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.service.AssistantForegroundService
import com.vicanton.assistant.service.NotificationReaderService
import kotlinx.coroutines.launch
import java.util.Locale

private data class InstalledAppItem(
    val packageName: String,
    val label: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ViCantonMainScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViCantonMainScreen() {
    val context = LocalContext.current
    val app = ViCantonApp.instance
    val lifecycleOwner = LocalLifecycleOwner.current

    val readerEnabled by app.prefs.readerEnabled.collectAsState()
    val wakeWordEnabled by app.prefs.wakeWordEnabled.collectAsState()
    val wakeWord by app.prefs.wakeWord.collectAsState()
    val readerVolume by app.prefs.readerVolume.collectAsState()
    val speechRate by app.prefs.speechRate.collectAsState()
    val selectedPackages by app.prefs.selectedPackages.collectAsState()
    val replacementDict by app.prefs.replacementDict.collectAsState()
    val recentNotifications by app.prefs.recentNotifications.collectAsState()
    val voiceStatus by app.ttsEngine.voiceStatus.collectAsState()

    var selectedTab by remember { mutableStateOf(0) }
    var notifListenerGranted by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var batteryIgnored by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }

    val runtimePermissions = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (wakeWordEnabled) {
            AssistantForegroundService.startService(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifListenerGranted = isNotificationListenerEnabled(context)
                batteryIgnored = isBatteryOptimizationIgnored(context)
                app.ttsEngine.checkVoices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ViCanton Assistant", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { app.ttsEngine.stopSpeaking() }) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Dừng đọc")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
                    label = { Text("Đọc TB") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null) },
                    label = { Text("Đánh thức") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text("Trợ lý AI") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Quyền & Cài đặt") }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> ReaderTab(
                modifier = Modifier.padding(innerPadding),
                context = context,
                readerEnabled = readerEnabled,
                readerVolume = readerVolume,
                speechRate = speechRate,
                selectedPackages = selectedPackages,
                replacementDict = replacementDict,
                recentNotifications = recentNotifications,
                voiceStatusText = voiceStatus.statusText,
                dndActive = app.ttsEngine.isDoNotDisturbActive(),
                onToggleReader = { app.prefs.setReaderEnabled(it) },
                onChangeVolume = { app.prefs.setReaderVolume(it) },
                onChangeRate = { app.prefs.setSpeechRate(it) },
                onTogglePackage = { pkg, chk -> app.prefs.togglePackage(pkg, chk) },
                onUpsertDict = { k, v -> app.prefs.upsertReplacement(k, v) },
                onRemoveDict = { k -> app.prefs.removeReplacement(k) },
                onTestSpeak = { app.ttsEngine.speakNotification("Thông báo thử nghiệm: 你好，今天天气很好，xin chào bạn.") }
            )

            1 -> WakeWordTab(
                modifier = Modifier.padding(innerPadding),
                context = context,
                wakeWordEnabled = wakeWordEnabled,
                wakeWord = wakeWord,
                onToggleWakeWord = { enabled ->
                    if (enabled) {
                        val missing = runtimePermissions.filter {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (missing.isNotEmpty()) {
                            permissionLauncher.launch(missing.toTypedArray())
                        }
                        app.prefs.setWakeWordEnabled(true)
                        AssistantForegroundService.startService(context)
                    } else {
                        app.prefs.setWakeWordEnabled(false)
                    }
                },
                onSaveWakeWord = { app.prefs.setWakeWord(it) },
                onOpenAssistantNow = {
                    context.startActivity(
                        Intent(context, AssistantLockActivity::class.java).apply {
                            putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
                        }
                    )
                }
            )

            2 -> AiAssistantTab(modifier = Modifier.padding(innerPadding))

            else -> PermissionsAndSettingsTab(
                modifier = Modifier.padding(innerPadding),
                context = context,
                notifListenerGranted = notifListenerGranted,
                batteryIgnored = batteryIgnored,
                onRequestPermissions = { permissionLauncher.launch(runtimePermissions.toTypedArray()) }
            )
        }
    }
}

@Composable
private fun ReaderTab(
    modifier: Modifier,
    context: Context,
    readerEnabled: Boolean,
    readerVolume: Float,
    speechRate: Float,
    selectedPackages: Set<String>,
    replacementDict: Map<String, String>,
    recentNotifications: List<com.vicanton.assistant.data.ReadNotificationItem>,
    voiceStatusText: String,
    dndActive: Boolean,
    onToggleReader: (Boolean) -> Unit,
    onChangeVolume: (Float) -> Unit,
    onChangeRate: (Float) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onUpsertDict: (String, String) -> Unit,
    onRemoveDict: (String) -> Unit,
    onTestSpeak: () -> Unit
) {
    val installedApps = remember { loadInstalledLauncherApps(context) }
    var appFilter by remember { mutableStateOf("") }
    var dictKey by remember { mutableStateOf("") }
    var dictVal by remember { mutableStateOf("") }

    val filteredApps = remember(installedApps, appFilter) {
        if (appFilter.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(appFilter, ignoreCase = true) ||
                it.packageName.contains(appFilter, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Bật đọc thông báo (Việt + Quảng)", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = readerEnabled, onCheckedChange = onToggleReader)
                    }
                    Text("Trạng thái giọng TTS: $voiceStatusText", style = MaterialTheme.typography.bodySmall)
                    if (dndActive) {
                        Text(
                            "Đang bật Không làm phiền (DND) — tự động tạm im tiếng.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text("Âm lượng kênh báo thức (độc lập nhạc): ${(readerVolume * 100).toInt()}%")
                    Slider(value = readerVolume, onValueChange = onChangeVolume)
                    Text("Tốc độ đọc: ${String.format(Locale.US, "%.1f", speechRate)}x")
                    Slider(
                        value = speechRate,
                        onValueChange = onChangeRate,
                        valueRange = 0.5f..2.0f
                    )
                    Button(onClick = onTestSpeak) {
                        Text("Đọc thử song ngữ Việt / Quảng")
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Từ điển đọc thay thế (chống đánh vần / viết tắt)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dictKey,
                            onValueChange = { dictKey = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("Từ gốc (VD: VCB)") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = dictVal,
                            onValueChange = { dictVal = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("Đọc thành") },
                            singleLine = true
                        )
                    }
                    Button(
                        onClick = {
                            onUpsertDict(dictKey, dictVal)
                            dictKey = ""
                            dictVal = ""
                        }
                    ) {
                        Text("Lưu từ thay thế")
                    }
                    replacementDict.forEach { (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$k -> $v", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { onRemoveDict(k) }) {
                                Text("Xóa")
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (selectedPackages.isEmpty()) "Ứng dụng được đọc: Tất cả ứng dụng"
                        else "Ứng dụng được đọc: ${selectedPackages.size} ứng dụng đã chọn",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedTextField(
                        value = appFilter,
                        onValueChange = { appFilter = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Tìm ứng dụng...") },
                        singleLine = true
                    )
                    filteredApps.take(25).forEach { appInfo ->
                        val checked = selectedPackages.contains(appInfo.packageName)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onTogglePackage(appInfo.packageName, !checked) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onTogglePackage(appInfo.packageName, it) }
                            )
                            Column {
                                Text(appInfo.label, style = MaterialTheme.typography.bodyMedium)
                                Text(appInfo.packageName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Lịch sử thông báo gần đây", style = MaterialTheme.typography.titleMedium)
                    if (recentNotifications.isEmpty()) {
                        Text("Chưa có thông báo nào được đọc.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        recentNotifications.take(10).forEach { item ->
                            HorizontalDivider()
                            Text("[${item.timeLabel}] ${item.appName}", fontWeight = FontWeight.SemiBold)
                            Text(item.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WakeWordTab(
    modifier: Modifier,
    context: Context,
    wakeWordEnabled: Boolean,
    wakeWord: String,
    onToggleWakeWord: (Boolean) -> Unit,
    onSaveWakeWord: (String) -> Unit,
    onOpenAssistantNow: () -> Unit
) {
    var draftWord by remember(wakeWord) { mutableStateOf(wakeWord) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Nghe từ khóa đánh thức", style = MaterialTheme.typography.titleMedium)
                    Switch(checked = wakeWordEnabled, onCheckedChange = onToggleWakeWord)
                }
                Text(
                    "Tự tạm dừng mic khi đang phát nhạc qua loa/Bluetooth hoặc khi TTS đang đọc. Có thể ra lệnh liền sau từ khóa hoặc trả lời \"bắt máy / nghe máy\" khi có cuộc gọi đến.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = draftWord,
                    onValueChange = { draftWord = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Từ khóa đánh thức") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onSaveWakeWord(draftWord) }) {
                        Text("Lưu từ khóa")
                    }
                    OutlinedButton(onClick = onOpenAssistantNow) {
                        Icon(Icons.Rounded.Chat, contentDescription = null)
                        Text(" Mở khung lệnh")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Lệnh hệ thống hỗ trợ trực tiếp", style = MaterialTheme.typography.titleMedium)
                Text("• \"Mở bài hát <tên>\" / \"Mở YouTube <tên>\" -> Mở YouTube tìm kiếm")
                Text("• \"Mở <tên ứng dụng>\" -> Mở ứng dụng cài trên máy")
                Text("• \"Bắt máy\" / \"Nghe máy\" -> Nhận cuộc gọi đến (tự bật loa ngoài nếu bật cài đặt)")
                Text("• Câu hỏi khác -> Gửi tới trợ lý AI")
            }
        }
    }
}

@Composable
private fun AiAssistantTab(modifier: Modifier) {
    val app = ViCantonApp.instance
    val scope = rememberCoroutineScope()

    val provider by app.prefs.aiProvider.collectAsState()
    val apiKey by app.prefs.apiKey.collectAsState()
    val model by app.prefs.aiModel.collectAsState()
    val autoSpeak by app.prefs.autoSpeakAi.collectAsState()
    val history by app.prefs.chatHistory.collectAsState()

    var draftProvider by remember(provider) { mutableStateOf(provider) }
    var draftKey by remember(apiKey) { mutableStateOf(apiKey) }
    var draftModel by remember(model) { mutableStateOf(model) }
    var draftAutoSpeak by remember(autoSpeak) { mutableStateOf(autoSpeak) }
    var promptText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cấu hình AI (Gemini / OpenRouter)", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draftProvider == "gemini",
                        onClick = {
                            draftProvider = "gemini"
                            if (draftModel.startsWith("openai/") || draftModel.isBlank()) {
                                draftModel = "gemini-2.5-flash"
                            }
                        },
                        label = { Text("Gemini") }
                    )
                    FilterChip(
                        selected = draftProvider == "openrouter",
                        onClick = {
                            draftProvider = "openrouter"
                            if (draftModel.startsWith("gemini-") || draftModel.isBlank()) {
                                draftModel = "openai/gpt-4o-mini"
                            }
                        },
                        label = { Text("OpenRouter") }
                    )
                }
                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { draftKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Key") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = draftModel,
                    onValueChange = { draftModel = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model (VD: gemini-2.5-flash)") },
                    singleLine = true
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tự động đọc câu trả lời AI")
                    Switch(checked = draftAutoSpeak, onCheckedChange = { draftAutoSpeak = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            app.prefs.updateAiSettings(draftProvider, draftKey, draftModel, draftAutoSpeak)
                        }
                    ) {
                        Text("Lưu cấu hình AI")
                    }
                    OutlinedButton(onClick = { app.prefs.clearChatHistory() }) {
                        Text("Xóa lịch sử")
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(history) { turn ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = if (turn.role == "user") "Bạn" else "Trợ lý",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(turn.content, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                modifier = Modifier.weight(1f),
                label = { Text("Hỏi hoặc ra lệnh...") },
                singleLine = true
            )
            Button(
                enabled = !loading,
                onClick = {
                    val q = promptText.trim()
                    if (q.isEmpty()) return@Button
                    promptText = ""
                    loading = true
                    scope.launch {
                        when (val routed = app.commandRouter.route(q)) {
                            is CommandResult.Executed -> {
                                app.prefs.appendChatTurn("user", q)
                                app.prefs.appendChatTurn("assistant", routed.spokenFeedback)
                                if (autoSpeak) app.ttsEngine.speakAssistantReply(routed.spokenFeedback)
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
                                val ans = res.getOrElse { "Lỗi: ${it.message ?: "không xác định"}" }
                                app.prefs.appendChatTurn("assistant", ans)
                                if (autoSpeak) app.ttsEngine.speakAssistantReply(ans)
                            }
                        }
                        loading = false
                    }
                }
            ) {
                Text(if (loading) "..." else "Gửi")
            }
        }
    }
}

@Composable
private fun PermissionsAndSettingsTab(
    modifier: Modifier,
    context: Context,
    notifListenerGranted: Boolean,
    batteryIgnored: Boolean,
    onRequestPermissions: () -> Unit
) {
    val app = ViCantonApp.instance
    val autoSpeaker by app.prefs.autoSpeakerOnCall.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Quyền hệ thống & Chống ngủ đông", style = MaterialTheme.typography.titleMedium)
                Text("1. Quyền truy cập thông báo: ${if (notifListenerGranted) "Đã cấp" else "Chưa cấp"}")
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                ) {
                    Text("Mở Cài đặt truy cập thông báo")
                }

                Text("2. Bỏ tối ưu pin (chạy nền ổn định): ${if (batteryIgnored) "Đã bật" else "Chưa bật"}")
                Button(
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                ) {
                    Text("Xin quyền bỏ tối ưu pin")
                }

                Button(onClick = onRequestPermissions) {
                    Text("Cấp quyền Micro, Thông báo & Cuộc gọi")
                }

                Button(
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                        }
                    }
                ) {
                    Text("Mở cài đặt giọng nói / TTS hệ thống")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tự bật loa ngoài khi bắt máy bằng giọng nói")
                    Switch(
                        checked = autoSpeaker,
                        onCheckedChange = { app.prefs.setAutoSpeakerOnCall(it) }
                    )
                }
            }
        }
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?: return false
    val cn = ComponentName(context, NotificationReaderService::class.java)
    return flat.split(":").any {
        ComponentName.unflattenFromString(it) == cn || it.contains(context.packageName)
    }
}

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@SuppressLint("QueryPermissionsNeeded")
private fun loadInstalledLauncherApps(context: Context): List<InstalledAppItem> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN, null).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
    }
    @Suppress("DEPRECATION")
    return pm.queryIntentActivities(intent, 0)
        .mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            InstalledAppItem(pkg, label.ifEmpty { pkg })
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase(Locale("vi", "VN")) }
}
