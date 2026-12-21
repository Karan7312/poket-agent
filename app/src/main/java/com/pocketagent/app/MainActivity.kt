package com.pocketagent.app

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pocketagent.app.accessibility.PocketAccessibilityService
import com.pocketagent.app.agent.AgentState
import com.pocketagent.app.data.InstalledAppInfo
import com.pocketagent.app.data.LogKind
import com.pocketagent.app.overlay.FloatingAssistantService
import com.pocketagent.app.security.SecurityPolicy
import com.pocketagent.app.ui.BgDark
import com.pocketagent.app.ui.MainScreen
import com.pocketagent.app.ui.PocketAgentTheme
import com.pocketagent.app.ui.TextMuted
import com.pocketagent.app.ui.TextPrimary

class MainActivity : ComponentActivity() {

    private var refreshTick by mutableIntStateOf(0)
    private var appUnlocked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PocketAgentApp
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager

        // If App Lock is off (or device has no PIN/lock), open right away.
        appUnlocked = !app.settings.state.value.appLockEnabled || !keyguard.isDeviceSecure

        setContent {
            PocketAgentTheme {
                val settings by app.settings.state.collectAsState()
                val agentUi by AgentState.state.collectAsState()
                val tick = refreshTick

                var hasMic by remember(tick) { mutableStateOf(checkMicPermission()) }
                var hasOverlay by remember(tick) { mutableStateOf(Settings.canDrawOverlays(this)) }
                var hasAccessibility by remember(tick, agentUi.accessibilityConnected) {
                    mutableStateOf(PocketAccessibilityService.instance != null)
                }

                val installedApps = remember(tick) { loadInstalledApps() }

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasMic = granted
                    if (!granted) {
                        AgentState.addLog(LogKind.ERROR, "Microphone permission denied.")
                    }
                }

                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { /* Optional notification permission */ }

                val lockLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    if (res.resultCode == RESULT_OK) {
                        appUnlocked = true
                    }
                }

                @Suppress("DEPRECATION")
                fun promptUnlock() {
                    if (!keyguard.isDeviceSecure) {
                        appUnlocked = true
                        return
                    }
                    val authIntent = keyguard.createConfirmDeviceCredentialIntent(
                        "Unlock PocketAgent",
                        "Verify your PIN, pattern, or fingerprint to continue."
                    )
                    if (authIntent != null) {
                        lockLauncher.launch(authIntent)
                    } else {
                        appUnlocked = true
                    }
                }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (!appUnlocked) {
                        promptUnlock()
                    } else if (intent?.action == Intent.ACTION_ASSIST && hasMic) {
                        app.voice.startListening(
                            onFinalResult = { spoken -> app.orchestrator.runGoal(spoken) },
                            onErrorMessage = { msg -> AgentState.addLog(LogKind.ERROR, msg) }
                        )
                    }
                }

                if (settings.appLockEnabled && !appUnlocked) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BgDark)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "PocketAgent Locked",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Confirm your phone PIN or fingerprint to open settings and controls.",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = { promptUnlock() }) {
                            Text("Unlock")
                        }
                    }
                    return@PocketAgentTheme
                }

                MainScreen(
                    settings = settings,
                    agentUi = agentUi,
                    installedApps = installedApps,
                    hasMic = hasMic,
                    hasOverlay = hasOverlay,
                    hasAccessibility = hasAccessibility,
                    deviceSecure = keyguard.isDeviceSecure,
                    onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onOpenOverlaySettings = {
                        val uri = Uri.parse("package:$packageName")
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
                    },
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onToggleOverlay = {
                        if (!Settings.canDrawOverlays(this)) {
                            val uri = Uri.parse("package:$packageName")
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
                        } else if (agentUi.overlayRunning) {
                            FloatingAssistantService.stop(this)
                        } else {
                            FloatingAssistantService.start(this)
                        }
                    },
                    onStartVoice = {
                        if (!checkMicPermission()) {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else if (agentUi.isListening) {
                            app.voice.stopListening()
                        } else {
                            app.voice.startListening(
                                onFinalResult = { spoken -> app.orchestrator.runGoal(spoken) },
                                onErrorMessage = { msg -> AgentState.addLog(LogKind.ERROR, msg) }
                            )
                        }
                    },
                    onSubmitCommand = { cmd -> app.orchestrator.runGoal(cmd) },
                    onStopAgent = { app.orchestrator.stop() },
                    onConfirmAction = { approved -> app.orchestrator.respondToConfirmation(approved) },
                    onClearLogs = { AgentState.clearLogs() },
                    onUpdateSettings = { updater -> app.settings.update(updater) },
                    onTestApiKey = { key, model -> app.geminiClient.testConnection(key, model) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
    }

    private fun loadInstalledApps(): List<InstalledAppInfo> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0)
                .map { ri ->
                    val pkg = ri.activityInfo.packageName
                    val label = ri.loadLabel(pm).toString()
                    InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        systemBlocked = SecurityPolicy.isPackageBlocked(pkg, emptySet())
                    )
                }
                .filter { it.packageName != packageName }
                .distinctBy { it.packageName }
                .sortedWith(compareByDescending<InstalledAppInfo> { it.systemBlocked }.thenBy { it.label.lowercase() })
        }.getOrDefault(emptyList())
    }

    private fun checkMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
}
