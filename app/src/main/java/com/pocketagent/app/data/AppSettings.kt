package com.pocketagent.app.data

import android.content.Context
import com.pocketagent.app.security.SecureKeyStore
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
    val appLockEnabled: Boolean = false,
    val userBlockedPackages: Set<String> = emptySet(),
    val maxSteps: Int = 8,
    val stepDelayMs: Long = 1200L
)

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("pocket_agent_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsSnapshot> = _state.asStateFlow()

    private fun load(): SettingsSnapshot {
        val modeName = prefs.getString(KEY_MODE, AgentMode.DRY_RUN.name) ?: AgentMode.DRY_RUN.name
        val parsedMode = runCatching { AgentMode.valueOf(modeName) }.getOrDefault(AgentMode.DRY_RUN)

        // Read hardware-backed Keystore-encrypted API key, migrating any legacy plaintext key once.
        val encryptedKey = prefs.getString(KEY_API_KEY_ENC, "").orEmpty()
        val apiKey = if (encryptedKey.isNotEmpty()) {
            SecureKeyStore.decrypt(encryptedKey)
        } else {
            val legacy = prefs.getString(KEY_API_KEY_LEGACY, "").orEmpty()
            if (legacy.isNotEmpty()) {
                val enc = SecureKeyStore.encrypt(legacy)
                if (enc.isNotEmpty()) {
                    prefs.edit()
                        .putString(KEY_API_KEY_ENC, enc)
                        .remove(KEY_API_KEY_LEGACY)
                        .apply()
                }
            }
            legacy
        }

        val blocked = prefs.getStringSet(KEY_BLOCKED_APPS, emptySet())
            ?.toSet()
            .orEmpty()

        return SettingsSnapshot(
            apiKey = apiKey,
            modelId = prefs.getString(KEY_MODEL_ID, "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            mode = parsedMode,
            speakReplies = prefs.getBoolean(KEY_SPEAK, true),
            sendScreenshot = prefs.getBoolean(KEY_SCREENSHOT, false),
            confirmSensitive = prefs.getBoolean(KEY_CONFIRM_SENSITIVE, true),
            appLockEnabled = prefs.getBoolean(KEY_APP_LOCK, false),
            userBlockedPackages = blocked,
            maxSteps = prefs.getInt(KEY_MAX_STEPS, 8).coerceIn(1, 20),
            stepDelayMs = prefs.getLong(KEY_STEP_DELAY, 1200L).coerceIn(600L, 5000L)
        )
    }

    fun update(transform: (SettingsSnapshot) -> SettingsSnapshot) {
        val prev = _state.value
        val next = transform(prev)
        _state.value = next

        val editor = prefs.edit()
            .putString(KEY_MODEL_ID, next.modelId.trim().ifBlank { "gemini-3.5-flash-lite" })
            .putString(KEY_MODE, next.mode.name)
            .putBoolean(KEY_SPEAK, next.speakReplies)
            .putBoolean(KEY_SCREENSHOT, next.sendScreenshot)
            .putBoolean(KEY_CONFIRM_SENSITIVE, next.confirmSensitive)
            .putBoolean(KEY_APP_LOCK, next.appLockEnabled)
            .putStringSet(KEY_BLOCKED_APPS, next.userBlockedPackages.toSet())
            .putInt(KEY_MAX_STEPS, next.maxSteps.coerceIn(1, 20))
            .putLong(KEY_STEP_DELAY, next.stepDelayMs.coerceIn(600L, 5000L))

        if (next.apiKey != prev.apiKey) {
            val clean = next.apiKey.trim()
            val enc = if (clean.isEmpty()) "" else SecureKeyStore.encrypt(clean)
            if (clean.isEmpty() || enc.isNotEmpty()) {
                editor.putString(KEY_API_KEY_ENC, enc)
                editor.remove(KEY_API_KEY_LEGACY)
            }
        }
        editor.apply()
    }

    companion object {
        private const val KEY_API_KEY_LEGACY = "gemini_api_key"
        private const val KEY_API_KEY_ENC = "gemini_api_key_enc_v1"
        private const val KEY_MODEL_ID = "gemini_model_id"
        private const val KEY_MODE = "agent_mode"
        private const val KEY_SPEAK = "speak_replies"
        private const val KEY_SCREENSHOT = "send_screenshot"
        private const val KEY_CONFIRM_SENSITIVE = "confirm_sensitive"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_BLOCKED_APPS = "user_blocked_packages"
        private const val KEY_MAX_STEPS = "max_steps"
        private const val KEY_STEP_DELAY = "step_delay_ms"
    }
}
