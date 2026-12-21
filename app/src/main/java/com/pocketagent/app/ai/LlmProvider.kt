package com.pocketagent.app.ai

import com.pocketagent.app.data.AgentDecision
import com.pocketagent.app.data.ScreenSnapshot

/**
 * Pluggable interface so additional providers (OpenRouter, Ollama, OpenAI, Claude)
 * can be wired in later without touching the agent loop.
 */
interface LlmProvider {
    suspend fun decideNextAction(
        apiKey: String,
        modelId: String,
        goal: String,
        snapshot: ScreenSnapshot?,
        history: List<String>,
        step: Int,
        maxSteps: Int
    ): Result<AgentDecision>

    suspend fun testConnection(
        apiKey: String,
        modelId: String
    ): Result<String>
}
