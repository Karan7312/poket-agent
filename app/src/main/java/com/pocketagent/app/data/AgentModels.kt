package com.pocketagent.app.data

import android.graphics.Rect

enum class AgentMode(val label: String, val summary: String) {
    DRY_RUN("Dry-Run", "Plans and explains actions without touching your screen"),
    GUIDE("Guide", "Draws a highlight box over the control so you tap it"),
    DRIVE("Drive", "Performs taps, typing, and scrolling (asks before sensitive actions)")
}

enum class LogKind {
    USER,
    PLAN,
    ACTION,
    CONFIRM,
    REPLY,
    ERROR,
    SYSTEM
}

data class LogEntry(
    val id: Long = System.nanoTime(),
    val timeLabel: String,
    val kind: LogKind,
    val title: String,
    val detail: String = ""
)

data class UiElement(
    val id: Int,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val role: String,
    val bounds: Rect,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val password: Boolean
) {
    val centerX: Int get() = bounds.centerX()
    val centerY: Int get() = bounds.centerY()

    fun summaryLine(): String {
        val flags = buildList {
            if (clickable) add("tap")
            if (editable) add("input")
            if (scrollable) add("scroll")
            if (password) add("password")
        }.joinToString(",")
        val label = when {
            text.isNotBlank() && contentDesc.isNotBlank() && text != contentDesc -> "$text ($contentDesc)"
            text.isNotBlank() -> text
            contentDesc.isNotBlank() -> contentDesc
            else -> ""
        }.replace("\n", " ").take(80)
        val shortId = viewId.substringAfterLast("/").take(28)
        return "[$id] $role \"$label\"" +
            (if (shortId.isNotBlank()) " #$shortId" else "") +
            (if (flags.isNotBlank()) " {$flags}" else "") +
            " @(${centerX},${centerY})"
    }
}

data class ScreenSnapshot(
    val packageName: String,
    val width: Int,
    val height: Int,
    val elements: List<UiElement>,
    val screenshotJpegBase64: String? = null
) {
    fun signature(): String {
        val sample = elements.take(18).joinToString("|") { "${it.id}:${it.text.take(16)}" }
        return "$packageName#${elements.size}#$sample".hashCode().toString()
    }

    fun toCompactPromptText(maxElements: Int = 75): String {
        val header = "app=$packageName screen=${width}x${height} elements=${elements.size}"
        val seen = HashSet<String>()
        val deduped = elements.filter { el ->
            val key = "${el.role}|${el.text}|${el.contentDesc}|${el.clickable}|${el.editable}"
            if (el.text.isBlank() && el.contentDesc.isBlank() && !el.editable && !el.scrollable) {
                false
            } else {
                seen.add(key)
            }
        }
        val body = deduped
            .take(maxElements)
            .joinToString("\n") { it.summaryLine() }
        return if (body.isBlank()) "$header\n(no accessible elements found)" else "$header\n$body"
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val systemBlocked: Boolean
)

data class AgentDecision(
    val action: String,
    val targetId: Int? = null,
    val x: Int? = null,
    val y: Int? = null,
    val text: String = "",
    val direction: String = "down",
    val appName: String = "",
    val speak: String = "",
    val reason: String = "",
    val sensitive: Boolean = false
)

data class PendingConfirmation(
    val decision: AgentDecision,
    val description: String,
    val targetRect: Rect?
)

data class ModelPreset(
    val id: String,
    val label: String,
    val note: String
)

object GeminiPresets {
    val all = listOf(
        ModelPreset(
            id = "gemini-3.5-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            note = "Free tier default — fastest, lightest quota use"
        ),
        ModelPreset(
            id = "gemini-helium",
            label = "Gemini Helium",
            note = "Free tier — strong general reasoning & speed"
        ),
        ModelPreset(
            id = "gemini-3.8-flash",
            label = "Gemini 3.8 Flash",
            note = "Free tier — sharpest screen grounding & vision"
        ),
        ModelPreset(
            id = "gemini-3.6-flash",
            label = "Gemini 3.6 Flash",
            note = "Free tier fallback option"
        )
    )
}
