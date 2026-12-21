package com.pocketagent.app.agent

import android.graphics.Rect
import com.pocketagent.app.data.LogEntry
import com.pocketagent.app.data.LogKind
import com.pocketagent.app.data.PendingConfirmation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AgentUiState(
    val accessibilityConnected: Boolean = false,
    val overlayRunning: Boolean = false,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val isBusy: Boolean = false,
    val currentTask: String = "",
    val statusText: String = "Idle",
    val activeStep: Int = 0,
    val guideRect: Rect? = null,
    val guideLabel: String = "",
    val pendingConfirmation: PendingConfirmation? = null,
    val logs: List<LogEntry> = emptyList()
)

object AgentState {
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val _state = MutableStateFlow(AgentUiState())
    val state: StateFlow<AgentUiState> = _state.asStateFlow()

    fun update(transform: (AgentUiState) -> AgentUiState) {
        _state.update(transform)
    }

    fun addLog(kind: LogKind, title: String, detail: String = "") {
        val entry = LogEntry(
            timeLabel = timeFmt.format(Date()),
            kind = kind,
            title = title,
            detail = detail
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.logs).take(80)
            current.copy(logs = updated)
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    fun showGuide(rect: Rect?, label: String = "") {
        _state.update { it.copy(guideRect = rect, guideLabel = label) }
    }

    fun clearGuide() {
        _state.update { it.copy(guideRect = null, guideLabel = "") }
    }
}
