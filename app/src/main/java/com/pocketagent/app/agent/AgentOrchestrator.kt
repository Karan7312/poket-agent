package com.pocketagent.app.agent

import android.graphics.Rect
import com.pocketagent.app.accessibility.PocketAccessibilityService
import com.pocketagent.app.ai.LlmProvider
import com.pocketagent.app.data.AgentDecision
import com.pocketagent.app.data.AgentMode
import com.pocketagent.app.data.AppSettings
import com.pocketagent.app.data.LogKind
import com.pocketagent.app.data.PendingConfirmation
import com.pocketagent.app.data.ScreenSnapshot
import com.pocketagent.app.voice.VoiceController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AgentOrchestrator(
    private val settings: AppSettings,
    private val llm: LlmProvider,
    private val voice: VoiceController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null

    private val sensitiveWords = listOf(
        "send", "pay", "buy", "purchase", "order", "checkout",
        "delete", "remove", "uninstall", "transfer", "confirm payment",
        "place order", "submit", "post"
    )

    private val protectedPackages = listOf(
        "com.google.android.apps.nbu.paisa",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.paypal.android.p2pmobile"
    )

    fun runGoal(rawGoal: String) {
        val goal = rawGoal.trim()
        if (goal.isEmpty()) return

        stop()
        val cfg = settings.state.value
        AgentState.addLog(LogKind.USER, goal, "Mode: ${cfg.mode.label}")

        activeJob = scope.launch {
            AgentState.update {
                it.copy(
                    isBusy = true,
                    currentTask = goal,
                    activeStep = 0,
                    statusText = "Thinking...",
                    pendingConfirmation = null
                )
            }
            AgentState.clearGuide()

            val history = mutableListOf<String>()
            val maxSteps = if (cfg.mode == AgentMode.DRY_RUN) 1 else cfg.maxSteps

            try {
                for (step in 1..maxSteps) {
                    AgentState.update { it.copy(activeStep = step, statusText = "Step $step/$maxSteps: reading screen") }
                    val service = PocketAccessibilityService.instance
                    val snapshot = service?.captureSnapshot(includeScreenshot = cfg.sendScreenshot)

                    if (snapshot != null && isProtectedApp(snapshot.packageName) && cfg.mode == AgentMode.DRIVE) {
                        val msg = "Paused on a protected payment app for your safety."
                        AgentState.addLog(LogKind.CONFIRM, msg, snapshot.packageName)
                        maybeSpeak(cfg.speakReplies, msg)
                        return@launch
                    }

                    AgentState.update { it.copy(statusText = "Step $step/$maxSteps: asking Gemini") }
                    val result = llm.decideNextAction(
                        apiKey = cfg.apiKey,
                        modelId = cfg.modelId,
                        goal = goal,
                        snapshot = snapshot,
                        history = history,
                        step = step,
                        maxSteps = maxSteps
                    )

                    val decision = result.getOrElse { err ->
                        val msg = err.message ?: "Gemini request failed."
                        AgentState.addLog(LogKind.ERROR, "AI error", msg)
                        maybeSpeak(cfg.speakReplies, msg)
                        return@launch
                    }

                    val actionDesc = describeDecision(decision, snapshot)
                    val targetRect = resolveTargetRect(decision, service)

                    when (decision.action) {
                        "done" -> {
                            val reply = decision.speak.ifBlank { decision.reason.ifBlank { "Done." } }
                            AgentState.addLog(LogKind.REPLY, reply, "Completed")
                            maybeSpeak(cfg.speakReplies, reply)
                            return@launch
                        }

                        "error" -> {
                            val reply = decision.speak.ifBlank { decision.reason.ifBlank { "Could not complete that." } }
                            AgentState.addLog(LogKind.ERROR, reply)
                            maybeSpeak(cfg.speakReplies, reply)
                            return@launch
                        }
                    }

                    if (cfg.mode == AgentMode.DRY_RUN) {
                        AgentState.addLog(
                            LogKind.PLAN,
                            "Would do: $actionDesc",
                            decision.reason.ifBlank { "Dry-run prevented any touch." }
                        )
                        val speakMsg = decision.speak.ifBlank { "In dry-run, I would $actionDesc." }
                        maybeSpeak(cfg.speakReplies, speakMsg)
                        return@launch
                    }

                    if (cfg.mode == AgentMode.GUIDE) {
                        AgentState.showGuide(targetRect, actionDesc)
                        AgentState.addLog(
                            LogKind.PLAN,
                            "Guide: $actionDesc",
                            decision.reason.ifBlank { "Tap the highlighted area on your screen." }
                        )
                        maybeSpeak(cfg.speakReplies, decision.speak.ifBlank { "Please $actionDesc." })
                        return@launch
                    }

                    // DRIVE mode safety guardrails
                    if (cfg.confirmSensitive && needsConfirmation(decision, snapshot, service)) {
                        AgentState.showGuide(targetRect, "Confirm: $actionDesc")
                        AgentState.addLog(LogKind.CONFIRM, "Approval needed", actionDesc)
                        maybeSpeak(cfg.speakReplies, "Should I $actionDesc?")

                        val approved = awaitConfirmation(decision, actionDesc, targetRect)
                        AgentState.clearGuide()
                        if (!approved) {
                            AgentState.addLog(LogKind.SYSTEM, "Cancelled by user", actionDesc)
                            maybeSpeak(cfg.speakReplies, "Cancelled.")
                            return@launch
                        }
                    }

                    if (service == null) {
                        val msg = "Enable PocketAgent Accessibility Service to perform screen actions."
                        AgentState.addLog(LogKind.ERROR, msg)
                        maybeSpeak(cfg.speakReplies, msg)
                        return@launch
                    }

                    if (decision.speak.isNotBlank()) {
                        maybeSpeak(cfg.speakReplies, decision.speak)
                    }

                    AgentState.update { it.copy(statusText = actionDesc) }
                    val ok = executeAction(service, decision)
                    history.add("Step $step: $actionDesc -> ${if (ok) "ok" else "failed"}")
                    AgentState.addLog(
                        if (ok) LogKind.ACTION else LogKind.ERROR,
                        actionDesc,
                        if (ok) decision.reason else "Action did not succeed on screen."
                    )

                    delay(cfg.stepDelayMs)
                }

                val limitMsg = "Reached max steps ($maxSteps). Stopping."
                AgentState.addLog(LogKind.SYSTEM, limitMsg)
                maybeSpeak(cfg.speakReplies, limitMsg)
            } finally {
                AgentState.update {
                    it.copy(
                        isBusy = false,
                        currentTask = "",
                        activeStep = 0,
                        statusText = "Idle",
                        pendingConfirmation = null
                    )
                }
            }
        }
    }

    fun respondToConfirmation(approved: Boolean) {
        confirmDeferred?.complete(approved)
        confirmDeferred = null
        AgentState.update { it.copy(pendingConfirmation = null) }
    }

    fun stop() {
        confirmDeferred?.complete(false)
        confirmDeferred = null
        activeJob?.cancel()
        activeJob = null
        voice.stopSpeaking()
        AgentState.clearGuide()
        AgentState.update {
            it.copy(
                isBusy = false,
                currentTask = "",
                statusText = "Stopped",
                pendingConfirmation = null
            )
        }
    }

    private suspend fun awaitConfirmation(
        decision: AgentDecision,
        description: String,
        rect: Rect?
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmDeferred = deferred
        AgentState.update {
            it.copy(
                statusText = "Waiting for approval...",
                pendingConfirmation = PendingConfirmation(decision, description, rect)
            )
        }
        return deferred.await()
    }

    private fun needsConfirmation(
        decision: AgentDecision,
        snapshot: ScreenSnapshot?,
        service: PocketAccessibilityService?
    ): Boolean {
        if (decision.sensitive) return true
        if (decision.action == "type" && service?.isPasswordElement(decision.targetId) == true) {
            return true
        }
        val targetText = snapshot?.elements?.firstOrNull { it.id == decision.targetId }
            ?.let { "${it.text} ${it.contentDesc}" }
            ?.lowercase()
            .orEmpty()
        return sensitiveWords.any { word ->
            targetText == word || targetText.contains(" $word") || targetText.startsWith("$word ")
        }
    }

    private fun isProtectedApp(pkg: String): Boolean {
        return protectedPackages.any { pkg.startsWith(it) }
    }

    private fun resolveTargetRect(
        decision: AgentDecision,
        service: PocketAccessibilityService?
    ): Rect? {
        val byId = service?.findElementBounds(decision.targetId)
        if (byId != null) return byId
        if (decision.x != null && decision.y != null) {
            val pad = 48
            return Rect(decision.x - pad, decision.y - pad, decision.x + pad, decision.y + pad)
        }
        return null
    }

    private suspend fun executeAction(
        service: PocketAccessibilityService,
        decision: AgentDecision
    ): Boolean {
        return when (decision.action) {
            "tap" -> {
                val id = decision.targetId
                if (id != null) {
                    service.tapById(id)
                } else if (decision.x != null && decision.y != null) {
                    service.tapCoordinates(decision.x, decision.y)
                } else {
                    false
                }
            }
            "tap_xy" -> {
                if (decision.x != null && decision.y != null) {
                    service.tapCoordinates(decision.x, decision.y)
                } else {
                    false
                }
            }
            "type" -> service.typeInto(decision.targetId, decision.text)
            "scroll" -> service.scrollScreen(decision.direction)
            "back", "home", "recents", "notifications" -> service.performNavAction(decision.action)
            "open_app" -> service.launchAppByName(decision.appName)
            "wait" -> {
                delay(1200L)
                true
            }
            else -> false
        }
    }

    private fun describeDecision(decision: AgentDecision, snapshot: ScreenSnapshot?): String {
        val targetLabel = snapshot?.elements?.firstOrNull { it.id == decision.targetId }
            ?.let { it.text.ifBlank { it.contentDesc } }
            ?.take(32)
            .orEmpty()
        return when (decision.action) {
            "tap" -> if (targetLabel.isNotBlank()) "tap \"$targetLabel\"" else "tap item [${decision.targetId}]"
            "tap_xy" -> "tap (${decision.x}, ${decision.y})"
            "type" -> "type \"${decision.text.take(28)}\""
            "scroll" -> "scroll ${decision.direction}"
            "open_app" -> "open ${decision.appName}"
            "back" -> "press Back"
            "home" -> "go Home"
            "recents" -> "open Recents"
            "notifications" -> "open Notifications"
            "wait" -> "wait briefly"
            else -> decision.action
        }
    }

    private fun maybeSpeak(enabled: Boolean, text: String) {
        if (enabled && text.isNotBlank()) {
            voice.speak(text)
        }
    }
}
