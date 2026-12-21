package com.pocketagent.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketagent.app.agent.AgentUiState
import com.pocketagent.app.data.AgentMode
import com.pocketagent.app.data.GeminiPresets
import com.pocketagent.app.data.InstalledAppInfo
import com.pocketagent.app.data.LogEntry
import com.pocketagent.app.data.LogKind
import com.pocketagent.app.data.PendingConfirmation
import com.pocketagent.app.data.SettingsSnapshot
import com.pocketagent.app.security.SecurityPolicy
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    settings: SettingsSnapshot,
    agentUi: AgentUiState,
    installedApps: List<InstalledAppInfo>,
    hasMic: Boolean,
    hasOverlay: Boolean,
    hasAccessibility: Boolean,
    deviceSecure: Boolean,
    onRequestMic: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleOverlay: () -> Unit,
    onStartVoice: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onStopAgent: () -> Unit,
    onConfirmAction: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onUpdateSettings: ((SettingsSnapshot) -> SettingsSnapshot) -> Unit,
    onTestApiKey: suspend (String, String) -> Result<String>
) {
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.HelpOutline, contentDescription = "Guide") },
                    label = { Text("Guide") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                0 -> HomeTab(
                    settings = settings,
                    agentUi = agentUi,
                    hasMic = hasMic,
                    hasOverlay = hasOverlay,
                    hasAccessibility = hasAccessibility,
                    onOpenApiSettings = { tab = 1 },
                    onRequestMic = onRequestMic,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onToggleOverlay = onToggleOverlay,
                    onStartVoice = onStartVoice,
                    onSubmitCommand = onSubmitCommand,
                    onStopAgent = onStopAgent,
                    onConfirmAction = onConfirmAction,
                    onClearLogs = onClearLogs,
                    onChangeMode = { mode -> onUpdateSettings { it.copy(mode = mode) } }
                )
                1 -> SettingsTab(
                    settings = settings,
                    installedApps = installedApps,
                    deviceSecure = deviceSecure,
                    onUpdateSettings = onUpdateSettings,
                    onTestApiKey = onTestApiKey
                )
                else -> GuideTab()
            }
        }
    }
}

@Composable
private fun HomeTab(
    settings: SettingsSnapshot,
    agentUi: AgentUiState,
    hasMic: Boolean,
    hasOverlay: Boolean,
    hasAccessibility: Boolean,
    onOpenApiSettings: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleOverlay: () -> Unit,
    onStartVoice: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onStopAgent: () -> Unit,
    onConfirmAction: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onChangeMode: (AgentMode) -> Unit
) {
    var typedCommand by remember { mutableStateOf("") }
    val hasKey = settings.apiKey.isNotBlank()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "PocketAgent",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${settings.modelId} • ${agentUi.statusText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (agentUi.isBusy || agentUi.isListening) AccentCyan else TextMuted
                    )
                }
                Button(
                    onClick = onToggleOverlay,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (agentUi.overlayRunning) StatusRed else AccentCyan
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (agentUi.overlayRunning) "Stop Orb" else "Start Orb",
                        color = if (agentUi.overlayRunning) Color.White else Color(0xFF082F49),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        agentUi.pendingConfirmation?.let { pending ->
            item {
                ConfirmationCard(pending = pending, onDecision = onConfirmAction)
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "Operation Mode",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AgentMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.mode == mode,
                                onClick = { onChangeMode(mode) },
                                label = { Text(mode.label, fontSize = 12.sp) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = settings.mode.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Setup Checklist",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted
                    )
                    ChecklistRow("Gemini Free Tier API key", hasKey, "Set Key", onOpenApiSettings)
                    ChecklistRow("Microphone access", hasMic, "Allow", onRequestMic)
                    ChecklistRow("Floating orb overlay", hasOverlay, "Enable", onOpenOverlaySettings)
                    ChecklistRow("Screen control (Accessibility)", hasAccessibility, "Enable", onOpenAccessibilitySettings)
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (agentUi.isListening && agentUi.partialTranscript.isNotBlank()) {
                        Text(
                            text = "Hearing: \"${agentUi.partialTranscript}\"",
                            color = AccentCyan,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = typedCommand,
                            onValueChange = { typedCommand = it },
                            placeholder = { Text("Type or speak a command...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (agentUi.isBusy) {
                                    onStopAgent()
                                } else {
                                    onStartVoice()
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        agentUi.isBusy -> StatusRed
                                        agentUi.isListening -> AccentIndigo
                                        else -> AccentCyan
                                    }
                                )
                        ) {
                            Icon(
                                imageVector = if (agentUi.isBusy) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (agentUi.isBusy) "Stop" else "Speak",
                                tint = if (agentUi.isBusy || agentUi.isListening) Color.White else Color(0xFF082F49)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (typedCommand.isNotBlank()) {
                                    onSubmitCommand(typedCommand)
                                    typedCommand = ""
                                }
                            }
                        ) {
                            Icon(Icons.Default.Send, contentDescription = "Run", tint = AccentCyan)
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Activity Log (${agentUi.logs.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextMuted
                )
                if (agentUi.logs.isNotEmpty()) {
                    IconButton(onClick = onClearLogs) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Clear logs",
                            tint = TextMuted
                        )
                    }
                }
            }
        }

        if (agentUi.logs.isEmpty()) {
            item {
                Text(
                    text = "No actions yet. Tap the mic or type a command like \"What's the weather tip for packing?\" or \"Open YouTube\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }
        } else {
            items(agentUi.logs, key = { it.id }) { entry ->
                LogRow(entry)
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ChecklistRow(
    title: String,
    ready: Boolean,
    buttonLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (ready) StatusGreen else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
        if (!ready) {
            OutlinedButton(onClick = onAction, shape = RoundedCornerShape(10.dp)) {
                Text(buttonLabel, fontSize = 12.sp)
            }
        } else {
            Text("Ready", color = StatusGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ConfirmationCard(
    pending: PendingConfirmation,
    onDecision: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2D1B10)),
        border = BorderStroke(1.dp, StatusAmber),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "Approval Required",
                color = StatusAmber,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Allow agent to ${pending.description}?",
                color = TextPrimary,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onDecision(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreen)
                ) {
                    Text("Approve", color = Color(0xFF052E16), fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = { onDecision(false) }) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: LogEntry) {
    val badgeColor = when (entry.kind) {
        LogKind.USER -> AccentCyan
        LogKind.PLAN -> AccentIndigo
        LogKind.ACTION -> StatusGreen
        LogKind.CONFIRM -> StatusAmber
        LogKind.REPLY -> Color(0xFF67E8F9)
        LogKind.ERROR -> StatusRed
        LogKind.SYSTEM -> TextMuted
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = entry.kind.name,
                    color = badgeColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(text = entry.timeLabel, color = TextMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(3.dp))
            Text(text = entry.title, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
            if (entry.detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = entry.detail, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: SettingsSnapshot,
    installedApps: List<InstalledAppInfo>,
    deviceSecure: Boolean,
    onUpdateSettings: ((SettingsSnapshot) -> SettingsSnapshot) -> Unit,
    onTestApiKey: suspend (String, String) -> Result<String>
) {
    val scope = rememberCoroutineScope()
    var showKey by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var customModel by remember(settings.modelId) { mutableStateOf(settings.modelId) }
    var appSearch by remember { mutableStateOf("") }
    var showBlockedList by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Gemini Free Tier API Key", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                OutlinedTextField(
                    value = settings.apiKey,
                    onValueChange = { value -> onUpdateSettings { it.copy(apiKey = value) } },
                    label = { Text("Paste key from aistudio.google.com") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        testing = true
                        testResult = null
                        scope.launch {
                            val res = onTestApiKey(settings.apiKey, settings.modelId)
                            testResult = res.fold(
                                onSuccess = { "OK: $it" },
                                onFailure = { "Error: ${it.message}" }
                            )
                            testing = false
                        }
                    },
                    enabled = !testing && settings.apiKey.isNotBlank()
                ) {
                    Text(if (testing) "Testing..." else "Test Connection")
                }
                testResult?.let { msg ->
                    Text(
                        text = msg,
                        color = if (msg.startsWith("OK:")) StatusGreen else StatusRed,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Model Preset (Free Tier)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                GeminiPresets.all.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                customModel = preset.id
                                onUpdateSettings { it.copy(modelId = preset.id) }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.modelId == preset.id,
                            onClick = {
                                customModel = preset.id
                                onUpdateSettings { it.copy(modelId = preset.id) }
                            }
                        )
                        Column {
                            Text(preset.label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                            Text(preset.note, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = customModel,
                    onValueChange = {
                        customModel = it
                        onUpdateSettings { s -> s.copy(modelId = it) }
                    },
                    label = { Text("Custom model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Voice, Vision & Safety", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                ToggleRow(
                    title = "Speak replies (TTS)",
                    subtitle = "Uses built-in free Android text-to-speech",
                    checked = settings.speakReplies,
                    onChange = { v -> onUpdateSettings { it.copy(speakReplies = v) } }
                )
                ToggleRow(
                    title = "Send compressed screenshot (Android 11+)",
                    subtitle = "Helps with visual apps, uses more free-tier quota",
                    checked = settings.sendScreenshot,
                    onChange = { v -> onUpdateSettings { it.copy(sendScreenshot = v) } }
                )
                ToggleRow(
                    title = "Confirm sensitive actions",
                    subtitle = "Pauses before Send, Pay, Buy, Delete, Transfer",
                    checked = settings.confirmSensitive,
                    onChange = { v -> onUpdateSettings { it.copy(confirmSensitive = v) } }
                )
                Column {
                    Text(
                        "Max steps per task: ${settings.maxSteps}",
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = settings.maxSteps.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(maxSteps = v.toInt()) } },
                        valueRange = 2f..15f,
                        steps = 12
                    )
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Security Shield (Active)", color = StatusGreen, fontWeight = FontWeight.Bold)
                Text(
                    "• API key encrypted via Android Keystore (AES-256-GCM)\n" +
                        "• HTTPS-only network policy (cleartext HTTP blocked)\n" +
                        "• Anti-prompt-injection tags around screen data\n" +
                        "• Auto-redacts OTP, PIN, CVV, Card, Aadhaar & PAN\n" +
                        "• Loop guard stops repeated stuck taps automatically",
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall
                )
                ToggleRow(
                    title = "App Lock (PIN / Fingerprint)",
                    subtitle = if (deviceSecure) {
                        "Require phone unlock to open PocketAgent"
                    } else {
                        "Set a phone screen lock first to enable App Lock"
                    },
                    checked = settings.appLockEnabled && deviceSecure,
                    onChange = { v ->
                        if (deviceSecure) {
                            onUpdateSettings { it.copy(appLockEnabled = v) }
                        }
                    }
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Protected & Blocked Apps", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                SecurityPolicy.protectedCategorySummary.forEach { line ->
                    Text("• $line", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { showBlockedList = !showBlockedList },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        if (showBlockedList) {
                            "Hide App Blocklist"
                        } else {
                            "Manage Blocked Personal Apps (${settings.userBlockedPackages.size} custom)"
                        }
                    )
                }
                if (showBlockedList) {
                    OutlinedTextField(
                        value = appSearch,
                        onValueChange = { appSearch = it },
                        label = { Text("Search installed apps...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val filtered = installedApps.filter {
                        appSearch.isBlank() ||
                            it.label.contains(appSearch, ignoreCase = true) ||
                            it.packageName.contains(appSearch, ignoreCase = true)
                    }.take(30)
                    filtered.forEach { appInfo ->
                        val isChecked = appInfo.systemBlocked ||
                            settings.userBlockedPackages.contains(appInfo.packageName)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !appInfo.systemBlocked) {
                                    onUpdateSettings { s ->
                                        val next = s.userBlockedPackages.toMutableSet()
                                        if (!next.add(appInfo.packageName)) {
                                            next.remove(appInfo.packageName)
                                        }
                                        s.copy(userBlockedPackages = next)
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                enabled = !appInfo.systemBlocked,
                                onCheckedChange = { checked ->
                                    if (!appInfo.systemBlocked) {
                                        onUpdateSettings { s ->
                                            val next = s.userBlockedPackages.toMutableSet()
                                            if (checked) next.add(appInfo.packageName) else next.remove(appInfo.packageName)
                                            s.copy(userBlockedPackages = next)
                                        }
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(appInfo.label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (appInfo.systemBlocked) "Locked by system policy" else appInfo.packageName,
                                    color = if (appInfo.systemBlocked) StatusGreen else TextMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF172033)),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("Free Tier Privacy Note", color = AccentCyan, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "On Google's free Gemini tier, non-blocked UI labels and optional screenshots may be used by Google to improve models. Payment, ATM, banking, and password screens are strictly blocked.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun GuideTab() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Quick Setup Guide",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        GuideStep(
            "1. Get a free Gemini API key",
            "Open aistudio.google.com on your phone or PC, sign in with Google, tap 'Get API key' → 'Create API key', and paste it in the Settings tab."
        )
        GuideStep(
            "2. Enable Accessibility on Android 13–15",
            "If Android greys out PocketAgent in Accessibility Settings (for sideloaded APKs): go to Settings → Apps → PocketAgent → tap the 3-dot menu (top right) → 'Allow restricted settings', then enable Accessibility."
        )
        GuideStep(
            "3. Start in Dry-Run mode first",
            "Keep mode on Dry-Run while testing. Once it plans actions accurately, try Guide mode (visual highlight box), then Drive mode."
        )
        GuideStep(
            "4. Emergency Stop",
            "Tap or long-press the floating orb at any time to stop a running task immediately."
        )
        GuideStep(
            "5. Example commands to try",
            "• \"Open YouTube\"\n• \"Scroll down\"\n• \"Go back\"\n• \"What is the difference between RAM and ROM?\"\n• \"Open Settings and tap Wi-Fi\""
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun GuideStep(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = AccentCyan, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(body, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
