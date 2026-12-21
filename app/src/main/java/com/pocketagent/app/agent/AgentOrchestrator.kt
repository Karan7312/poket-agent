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
import com.pocketagent.app.security.SecurityPolicy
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

    fun runGoal(rawGoal: String) {
        val goal = rawGoal.trim()
        if (goal.isEmpty()) return

        stop()
        val cfg = settings.state.value
        AgentState.addLog(LogKind.USER, goal, "Mode: ${cfg.mode.label}")

        // Pre-flight guard: block explicit commands targeting payment/bank/ATM/password apps immediately.
        if (isGoalTargetingProtectedApp(goal)) {
            val msg = "Blocked for your security: PocketAgent cannot access payment, banking, ATM, or password apps."
            AgentState.addLog(LogKind.CONFIRM, "Security block", msg)
            maybeSpeak(cfg.speakReplies, msg)
            return
        }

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
            val seenStepActions = HashMap<String, Int>()
            val maxSteps = if (cfg.mode == AgentMode.DRY_RUN) 1 else cfg.maxSteps

            try {
                for (step in 1..maxSteps) {
                    AgentState.update { it.copy(activeStep = step, statusText = "Step $step/$maxSteps: reading screen") }
                    val service = PocketAccessibilityService.instance
                    val snapshot = service?.captureSnapshot(
                        includeScreenshot = cfg.sendScreenshot,
                        userBlockedPackages = cfg.userBlockedPackages
                    )

                    // Block ALL modes (Dry-Run, Guide, Drive) on protected or user-blocked apps so no data leaves the phone.
                    if (snapshot != null && SecurityPolicy.isPackageBlocked(snapshot.packageName, cfg.userBlockedPackages)) {
                        val msg = "Security stop: this app is protected and cannot be read or controlled."
                        AgentState.addLog(LogKind.CONFIRM, msg, snapshot.packageName)
                        maybeSpeak(cfg.speakReplies, msg)
                        return@launch
                    }

                    // Block ALL modes on credential/PIN/password/OTP screens.
                    if (snapshot != null) {
                        val sensitiveReason = SecurityPolicy.isSensitiveCredentialScreen(snapshot)
                        if (sensitiveReason != null) {
                            val msg = "Security stop: $sensitiveReason."
                            AgentState.addLog(LogKind.CONFIRM, msg, "No screen data was sent to Gemini.")
                            maybeSpeak(cfg.speakReplies, "Paused for your security on a password or PIN screen.")
                            return@launch
                        }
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

                    // Hard code-level check: block open_app on financial/ATM/password/user-blocked apps.
                    if (decision.action == "open_app" &&
                        SecurityPolicy.isAppLaunchBlocked(
                            decision.appName,
                            userBlockedPackages = cfg.userBlockedPackages
                        )
                    ) {
                        val msg = "Blocked opening \"${decision.appName}\" for your security."
                        AgentState.addLog(LogKind.CONFIRM, "Security block", msg)
                        maybeSpeak(cfg.speakReplies, msg)
                        return@launch
                    }

                    // Hard code-level check: never type into password/PIN fields.
                    if (decision.action == "type" && service?.isPasswordElement(decision.targetId) == true) {
                        val msg = "Blocked typing into a password or PIN field."
                        AgentState.addLog(LogKind.CONFIRM, "Security block", msg)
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

                    // Smart loop detection: stop if repeating the same action on the same screen.
                    if (snapshot != null && cfg.mode == AgentMode.DRIVE) {
                        val key = "${snapshot.signature()}::${decision.action}::${decision.targetId}::${decision.text}"
                        val hits = (seenStepActions[key] ?: 0) + 1
                        seenStepActions[key] = hits
                        if (hits >= 3) {
                            val msg = "Stopped because the screen wasn't changing (loop protection)."
                            AgentState.addLog(LogKind.SYSTEM, msg, actionDesc)
                            maybeSpeak(cfg.speakReplies, msg)
                            return@launch
                        }
                    }

                    if (cfg.mode == AgentMode.DRY_RUN) {
                        AgentState.addLog(
                            LogKind.PLAN,
                            "Would do: $actionDesc",
                            decision.reason.ifBlank { "Dry-run prevented any touch." }
                        )
                        maybeSpeak(cfg.speakReplies, decision.speak.ifBlank { "In dry-run, I would $actionDesc." })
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

                    if (cfg.confirmSensitive && needsConfirmation(decision, snapshot)) {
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
                    val ok = executeAction(service, decision, cfg.userBlockedPackages)
                    history.add("Step $step: $actionDesc -> ${if (ok) "ok" else "failed"}")
                    AgentState.addLog(
                        if (ok) LogKind.ACTION else LogKind.ERROR,
                        actionDesc,
                        if (ok) decision.reason else "Blocked or could not perform action."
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

    private fun isGoalTargetingProtectedApp(goal: String): Boolean {
        val g = goal.lowercase()
        val triggers = listOf("open ", "launch ", "start ", "pay ", "send money", "check balance", "show password", "saved password")
        if (triggers.none { g.contains(it) }) return false
        return SecurityPolicy.isAppLaunchBlocked(g, userBlockedPackages = settings.state.value.userBlockedPackages)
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
        snapshot: ScreenSnapshot?
    ): Boolean {
        val targetText = snapshot?.elements?.firstOrNull { it.id == decision.targetId }
            ?.let { "${it.text} ${it.contentDesc}" }
            .orEmpty()
        return SecurityPolicy.requiresUserConfirmation(targetText, decision.sensitive)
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
        decision: AgentDecision,
        userBlockedPackages: Set<String>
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
            "open_app" -> service.launchAppByName(decision.appName, userBlockedPackages)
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
