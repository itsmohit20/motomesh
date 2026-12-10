package com.example.ride.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class VoiceCommandState(
    val enabled: Boolean = true,
    val listening: Boolean = false,
    val available: Boolean = true,
    val lastHeardPhrase: String = "",
    val statusNote: String = "Say \"Mute\" or \"Unmute\""
)

/**
 * Hands-free voice command listener for helmet headphones.
 * Listens for spoken mute/unmute commands without touching the screen.
 */
class VoiceCommandController(
    context: Context,
    private val onMuteCommand: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var shouldRun = false
    private var destroyed = false
    private var consecutiveErrors = 0

    private val _state = MutableStateFlow(
        VoiceCommandState(
            available = SpeechRecognizer.isRecognitionAvailable(appContext)
        )
    )
    val state: StateFlow<VoiceCommandState> = _state.asStateFlow()

    private val restartRunnable = Runnable {
        if (shouldRun && !destroyed) {
            beginListeningCycle()
        }
    }

    fun setEnabled(enabled: Boolean) {
        mainHandler.post {
            shouldRun = enabled
            mainHandler.removeCallbacks(restartRunnable)
            if (!enabled) {
                stopRecognizerInternal()
                _state.value = _state.value.copy(
                    enabled = false,
                    listening = false,
                    statusNote = "Voice toggle paused"
                )
            } else {
                val isAvail = SpeechRecognizer.isRecognitionAvailable(appContext)
                if (!isAvail) {
                    _state.value = _state.value.copy(
                        enabled = false,
                        listening = false,
                        available = false,
                        statusNote = "On-device speech engine unavailable"
                    )
                    return@post
                }
                consecutiveErrors = 0
                _state.value = _state.value.copy(
                    enabled = true,
                    available = true,
                    statusNote = "Listening for \"Mute\" / \"Unmute\""
                )
                beginListeningCycle()
            }
        }
    }

    fun release() {
        mainHandler.post {
            destroyed = true
            shouldRun = false
            mainHandler.removeCallbacks(restartRunnable)
            stopRecognizerInternal()
        }
    }

    private fun beginListeningCycle() {
        if (!shouldRun || destroyed) return
        runCatching {
            stopRecognizerInternal()
            val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
            sr.setRecognitionListener(listener)
            recognizer = sr

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            sr.startListening(intent)
            _state.value = _state.value.copy(
                listening = true,
                statusNote = "Listening for \"Mute\" / \"Unmute\""
            )
        }.onFailure { err ->
            Log.w(TAG, "Unable to start SpeechRecognizer: ${err.message}")
            _state.value = _state.value.copy(
                listening = false,
                statusNote = "Mic busy — tap fallback ready"
            )
            scheduleRestart(3500L)
        }
    }

    private fun stopRecognizerInternal() {
        recognizer?.let { sr ->
            runCatching { sr.cancel() }
            runCatching { sr.destroy() }
        }
        recognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!shouldRun || destroyed) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun evaluateTranscripts(candidates: List<String>) {
        if (candidates.isEmpty()) return
        for (raw in candidates) {
            val normalized = raw.lowercase(Locale.US).trim()
            if (normalized.isBlank()) continue
            val matchedUnmute = UNMUTE_KEYWORDS.any { normalized.contains(it) }
            val matchedMute = !matchedUnmute && MUTE_KEYWORDS.any { normalized.contains(it) }

            if (matchedUnmute) {
                consecutiveErrors = 0
                _state.value = _state.value.copy(
                    lastHeardPhrase = "\"$raw\" -> MIC LIVE",
                    statusNote = "Voice command: Mic unmuted"
                )
                onMuteCommand(false)
                return
            } else if (matchedMute) {
                consecutiveErrors = 0
                _state.value = _state.value.copy(
                    lastHeardPhrase = "\"$raw\" -> MUTED",
                    statusNote = "Voice command: Mic muted"
                )
                onMuteCommand(true)
                return
            }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = _state.value.copy(listening = true)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(listening = false)
        }

        override fun onError(error: Int) {
            _state.value = _state.value.copy(listening = false)
            val delay = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    consecutiveErrors = 0
                    500L
                }
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    consecutiveErrors += 1
                    (1800L * consecutiveErrors.coerceAtMost(4))
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shouldRun = false
                    _state.value = _state.value.copy(
                        enabled = false,
                        statusNote = "Microphone permission required"
                    )
                    return
                }
                else -> {
                    consecutiveErrors += 1
                    2000L
                }
            }
            scheduleRestart(delay)
        }

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            evaluateTranscripts(list)
            scheduleRestart(450L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val list =
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            evaluateTranscripts(list)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val TAG = "VoiceCmdCtrl"
        val UNMUTE_KEYWORDS = listOf(
            "unmute",
            "un mute",
            "mic on",
            "mike on",
            "open mic",
            "talk",
            "speak"
        )
        val MUTE_KEYWORDS = listOf(
            "mute",
            "mic off",
            "mike off",
            "quiet",
            "silence",
            "stop talking"
        )
    }
}
