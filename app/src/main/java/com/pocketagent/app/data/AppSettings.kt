package com.pocketagent.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SettingsSnapshot(
    val apiKey: String = "",
    val modelId: String = "gemini-3.5-flash-lite",
    val mode: AgentMode = AgentMode.DRY_RUN,
    val speakReplies: Boolean = true,
    val sendScreenshot: Boolean = false,
    val confirmSensitive: Boolean = true,
    val maxSteps: Int = 8,
    val stepDelayMs: Long = 1400L
)

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("pocket_agent_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsSnapshot> = _state.asStateFlow()

    private fun load(): SettingsSnapshot {
        val modeName = prefs.getString(KEY_MODE, AgentMode.DRY_RUN.name) ?: AgentMode.DRY_RUN.name
        val parsedMode = runCatching { AgentMode.valueOf(modeName) }.getOrDefault(AgentMode.DRY_RUN)
        return SettingsSnapshot(
            apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            modelId = prefs.getString(KEY_MODEL_ID, "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            mode = parsedMode,
            speakReplies = prefs.getBoolean(KEY_SPEAK, true),
            sendScreenshot = prefs.getBoolean(KEY_SCREENSHOT, false),
            confirmSensitive = prefs.getBoolean(KEY_CONFIRM_SENSITIVE, true),
            maxSteps = prefs.getInt(KEY_MAX_STEPS, 8).coerceIn(1, 20),
            stepDelayMs = prefs.getLong(KEY_STEP_DELAY, 1400L).coerceIn(600L, 5000L)
        )
    }

    fun update(transform: (SettingsSnapshot) -> SettingsSnapshot) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putString(KEY_API_KEY, next.apiKey.trim())
            .putString(KEY_MODEL_ID, next.modelId.trim().ifBlank { "gemini-3.5-flash-lite" })
            .putString(KEY_MODE, next.mode.name)
            .putBoolean(KEY_SPEAK, next.speakReplies)
            .putBoolean(KEY_SCREENSHOT, next.sendScreenshot)
            .putBoolean(KEY_CONFIRM_SENSITIVE, next.confirmSensitive)
            .putInt(KEY_MAX_STEPS, next.maxSteps.coerceIn(1, 20))
            .putLong(KEY_STEP_DELAY, next.stepDelayMs.coerceIn(600L, 5000L))
            .apply()
    }

    companion object {
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_MODEL_ID = "gemini_model_id"
        private const val KEY_MODE = "agent_mode"
        private const val KEY_SPEAK = "speak_replies"
        private const val KEY_SCREENSHOT = "send_screenshot"
        private const val KEY_CONFIRM_SENSITIVE = "confirm_sensitive"
        private const val KEY_MAX_STEPS = "max_steps"
        private const val KEY_STEP_DELAY = "step_delay_ms"
    }
}
