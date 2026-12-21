package com.pocketagent.app

import android.Manifest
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.pocketagent.app.accessibility.PocketAccessibilityService
import com.pocketagent.app.agent.AgentState
import com.pocketagent.app.data.LogKind
import com.pocketagent.app.overlay.FloatingAssistantService
import com.pocketagent.app.ui.MainScreen
import com.pocketagent.app.ui.PocketAgentTheme

class MainActivity : ComponentActivity() {

    private var refreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PocketAgentApp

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
                ) { /* Optional notification permission on Android 13+ */ }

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
                    // If launched via Android's ASSIST intent, start listening immediately.
                    if (intent?.action == Intent.ACTION_ASSIST && hasMic) {
                        app.voice.startListening(
                            onFinalResult = { spoken -> app.orchestrator.runGoal(spoken) },
                            onErrorMessage = { msg -> AgentState.addLog(LogKind.ERROR, msg) }
                        )
                    }
                }

                MainScreen(
                    settings = settings,
                    agentUi = agentUi,
                    hasMic = hasMic,
                    hasOverlay = hasOverlay,
                    hasAccessibility = hasAccessibility,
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

    private fun checkMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
}
