package com.example.util

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

sealed interface VoiceCommand {
    data object MarkDelivered : VoiceCommand
    data object NextStop : VoiceCommand
    data object PreviousStop : VoiceCommand
    data object CheckTrunk : VoiceCommand
    data object RepeatStop : VoiceCommand
    data object OpenMaps : VoiceCommand
    data object PauseVoice : VoiceCommand
}

class VoiceNavigationHelper(
    context: Context,
    private val onCommand: (VoiceCommand) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile private var isTtsReady = false
    @Volatile private var ttsInitializing = false
    @Volatile private var pendingSpeakMessage: String? = null
    @Volatile private var continuousMode = false
    private var consecutiveTimeouts = 0
    private var consecutiveErrors = 0

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSessionActive = MutableStateFlow(false)
    val isSessionActive: StateFlow<Boolean> = _isSessionActive.asStateFlow()

    private val _lastHeardText = MutableStateFlow("")
    val lastHeardText: StateFlow<String> = _lastHeardText.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private fun ensureTtsInitialized() {
        if (tts != null || ttsInitializing) return
        ttsInitializing = true
        try {
            tts = TextToSpeech(appContext) { status ->
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    val res = tts?.setLanguage(Locale.ITALIAN)
                    isTtsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                    val queued = pendingSpeakMessage
                    pendingSpeakMessage = null
                    if (isTtsReady && !queued.isNullOrBlank()) {
                        try {
                            tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "waystone_tts_${System.currentTimeMillis()}")
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            ttsInitializing = false
        }
    }

    fun speak(message: String) {
        if (isTtsReady) {
            try {
                tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "waystone_tts_${System.currentTimeMillis()}")
            } catch (_: Exception) {
            }
        } else {
            pendingSpeakMessage = message
            ensureTtsInitialized()
        }
    }

    fun startListening(continuous: Boolean = true) {
        continuousMode = continuous
        _isSessionActive.value = true
        consecutiveTimeouts = 0
        consecutiveErrors = 0
        ensureTtsInitialized()
        startListeningInternal()
    }

    private fun startListeningInternal() {
        mainHandler.post {
            if (!continuousMode) {
                _isSessionActive.value = false
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                continuousMode = false
                _isSessionActive.value = false
                _voiceError.value = "Riconoscimento vocale non disponibile su questo dispositivo."
                return@post
            }
            _voiceError.value = null
            if (speechRecognizer == null) {
                speechRecognizer = try {
                    SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                        setRecognitionListener(createListener())
                    }
                } catch (t: Throwable) {
                    Log.e("VoiceNav", "Failed to create SpeechRecognizer", t)
                    _voiceError.value = "Servizio vocale non disponibile su questo dispositivo."
                    _isListening.value = false
                    continuousMode = false
                    _isSessionActive.value = false
                    return@post
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            }
            try {
                speechRecognizer?.startListening(intent)
                _isListening.value = true
            } catch (t: Throwable) {
                Log.e("VoiceNav", "Failed to start SpeechRecognizer", t)
                _voiceError.value = "Impossibile avviare il microfono."
                _isListening.value = false
                continuousMode = false
                _isSessionActive.value = false
            }
        }
    }

    fun stopListening() {
        continuousMode = false
        _isSessionActive.value = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            _isListening.value = false
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
        }
    }

    private fun scheduleRestartIfContinuous(delayMs: Long = 850L) {
        if (!continuousMode) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (continuousMode) {
                startListeningInternal()
            }
        }, delayMs)
    }

    private fun createListener() = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _isListening.value = true
        }

        override fun onBeginningOfSpeech() {
            consecutiveTimeouts = 0
            consecutiveErrors = 0
        }

        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            _isListening.value = false
        }

        override fun onError(error: Int) {
            _isListening.value = false
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    consecutiveTimeouts++
                    if (consecutiveTimeouts >= 6) {
                        continuousMode = false
                        _isSessionActive.value = false
                        _voiceError.value = "Voce guida in pausa per inattività (tocca per riattivare)."
                    } else {
                        scheduleRestartIfContinuous(900L * consecutiveTimeouts)
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    consecutiveErrors++
                    if (consecutiveErrors >= 4) {
                        continuousMode = false
                        _isSessionActive.value = false
                    } else {
                        scheduleRestartIfContinuous(1100L)
                    }
                }
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    consecutiveErrors++
                    if (consecutiveErrors >= 3) {
                        continuousMode = false
                        _isSessionActive.value = false
                        _voiceError.value = "Rete vocale non disponibile: voce messa in pausa."
                    } else {
                        scheduleRestartIfContinuous(2000L)
                    }
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    continuousMode = false
                    _isSessionActive.value = false
                    _voiceError.value = "Permesso microfono necessario per i comandi vocali."
                }
                else -> {
                    consecutiveErrors++
                    if (consecutiveErrors >= 4) {
                        continuousMode = false
                        _isSessionActive.value = false
                    } else {
                        scheduleRestartIfContinuous(1500L)
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            _isListening.value = false
            consecutiveTimeouts = 0
            consecutiveErrors = 0
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val spoken = matches.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                _lastHeardText.value = spoken
                val cmd = parseCommand(spoken)
                if (cmd != null) {
                    onCommand(cmd)
                    if (cmd == VoiceCommand.PauseVoice) {
                        continuousMode = false
                        _isSessionActive.value = false
                        return
                    }
                }
            }
            scheduleRestartIfContinuous(950L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!partial.isNullOrBlank()) {
                _lastHeardText.value = partial
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    fun parseCommand(spoken: String): VoiceCommand? {
        val norm = spoken.lowercase(Locale.ITALIAN).trim()
        return when {
            "consegna fatta" in norm || "consegnato" in norm || "consegna completata" in norm || "fatto" == norm ->
                VoiceCommand.MarkDelivered
            "fermata precedente" in norm ||
                "destinazione precedente" in norm ||
                "stop precedente" in norm ||
                "precedente" in norm ||
                "torna indietro" in norm ||
                "indietro" in norm ||
                "quella prima" in norm ||
                "quello prima" in norm ||
                "fermata prima" in norm ->
                VoiceCommand.PreviousStop
            "prossima fermata" in norm || "prossimo" in norm || "avanti" in norm || "salta" in norm ->
                VoiceCommand.NextStop
            "baule" in norm || "bagagliaio" in norm ->
                VoiceCommand.CheckTrunk
            "ripeti" in norm || "dove vado" in norm || "indirizzo" in norm ->
                VoiceCommand.RepeatStop
            "apri mappa" in norm || "naviga" in norm || "google maps" in norm ->
                VoiceCommand.OpenMaps
            "stop voce" in norm || "ferma voce" in norm || "pausa" in norm ->
                VoiceCommand.PauseVoice
            else -> null
        }
    }

    fun release() {
        continuousMode = false
        _isSessionActive.value = false
        _isListening.value = false
        mainHandler.removeCallbacksAndMessages(null)
        val rec = speechRecognizer
        speechRecognizer = null
        if (rec != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                try {
                    rec.destroy()
                } catch (_: Exception) {
                }
            } else {
                mainHandler.post {
                    try {
                        rec.destroy()
                    } catch (_: Exception) {
                    }
                }
            }
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }
}
