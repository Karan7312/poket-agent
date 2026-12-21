package com.pocketagent.app

import android.app.Application
import com.pocketagent.app.agent.AgentOrchestrator
import com.pocketagent.app.ai.GeminiClient
import com.pocketagent.app.data.AppSettings
import com.pocketagent.app.voice.VoiceController

class PocketAgentApp : Application() {
    lateinit var settings: AppSettings
        private set
    lateinit var geminiClient: GeminiClient
        private set
    lateinit var voice: VoiceController
        private set
    lateinit var orchestrator: AgentOrchestrator
        private set

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        geminiClient = GeminiClient()
        voice = VoiceController(this)
        orchestrator = AgentOrchestrator(settings, geminiClient, voice)
    }

    override fun onTerminate() {
        orchestrator.stop()
        voice.release()
        super.onTerminate()
    }
}
