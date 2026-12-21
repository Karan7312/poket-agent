package com.pocketagent.app.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.pocketagent.app.agent.AgentState
import java.util.Locale

class VoiceController(private val context: Context) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var ttsReady = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            tts?.setSpeechRate(1.05f)
            ttsReady = true
        }
    }

    fun speak(text: String) {
        val cleaned = text.trim()
        if (!ttsReady || cleaned.isEmpty()) return
        mainHandler.post {
            tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, "pocket_agent_${System.nanoTime()}")
        }
    }

    fun stopSpeaking() {
        mainHandler.post { tts?.stop() }
    }

    private var sessionToken = 0L

    fun startListening(
        onFinalResult: (String) -> Unit,
        onErrorMessage: (String) -> Unit
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onErrorMessage("No speech recognition service available on this phone.")
                return@post
            }
            stopSpeaking()
            val myToken = ++sessionToken
            val hadPrevious = recognizer != null
            destroyRecognizer()

            val startAction = Runnable {
                if (myToken != sessionToken) return@Runnable
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (myToken != sessionToken) return
                        AgentState.update {
                            it.copy(isListening = true, partialTranscript = "", statusText = "Listening...")
                        }
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        if (myToken != sessionToken) return
                        AgentState.update { it.copy(statusText = "Processing voice...") }
                    }

                    override fun onError(error: Int) {
                        if (myToken != sessionToken) return
                        AgentState.update { it.copy(isListening = false, statusText = "Idle") }
                        if (error == SpeechRecognizer.ERROR_CLIENT) {
                            onErrorMessage("Voice service reset — tap mic once more.")
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
                            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Try again."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard."
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice service busy — wait a moment."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Network error during voice recognition."
                            else -> "Voice error ($error)."
                        }
                        onErrorMessage(msg)
                    }

                    override fun onResults(results: Bundle?) {
                        if (myToken != sessionToken) return
                        val spoken = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        AgentState.update {
                            it.copy(isListening = false, partialTranscript = spoken, statusText = "Idle")
                        }
                        if (spoken.isNotEmpty()) {
                            onFinalResult(spoken)
                        } else {
                            onErrorMessage("Didn't catch that. Try again.")
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (myToken != sessionToken) return
                        val text = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (text.isNotBlank()) {
                            AgentState.update { it.copy(partialTranscript = text) }
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                runCatching { sr.startListening(intent) }.onFailure {
                    AgentState.update { it.copy(isListening = false, statusText = "Idle") }
                    onErrorMessage("Could not start microphone. Try again.")
                }
            }

            if (hadPrevious) {
                mainHandler.postDelayed(startAction, 180L)
            } else {
                startAction.run()
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            AgentState.update { it.copy(isListening = false) }
        }
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun release() {
        mainHandler.post {
            destroyRecognizer()
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
        }
    }
}
