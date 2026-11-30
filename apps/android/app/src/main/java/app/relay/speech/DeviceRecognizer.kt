package app.relay.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Always-on listening with the phone's own recognizer. On Android 12+ the on-device recognizer is
 * used when available (nothing leaves the phone); older phones get the default recognizer with
 * "prefer offline" set — the OS may still use its own network service there (KNOWN_LIMITATIONS).
 * The recognizer stops after each phrase, so it is restarted for always-on use. Main thread only.
 */
class DeviceRecognizer(
    private val context: Context,
    private val onHeard: (text: String, confidence: Float) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onProblem: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var paused = false
    private var failures = 0

    val onDevice: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start(): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !onDevice) {
            onProblem("This phone has no speech recognizer. Install one, or choose a cloud speech provider in API setup.")
            return false
        }
        active = true
        failures = 0
        listen()
        return true
    }

    fun stop() {
        active = false
        main.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    /** Stop hearing while Relay speaks; resume after. */
    fun setPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        if (value) {
            try { recognizer?.cancel() } catch (_: Exception) {}
        } else if (active) {
            main.postDelayed({ listen() }, 400)
        }
    }

    private fun listen() {
        if (!active || paused) return
        try {
            val r = recognizer ?: create().also { recognizer = it }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false) // partial transcripts never authorize anything
            }
            r.startListening(intent)
        } catch (e: Exception) {
            android.util.Log.w("RelaySpeech", "listen() exception: ${e.message}")
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = null
            if (active && !paused) main.postDelayed({ listen() }, 500)
        }
    }

    private fun create(): SpeechRecognizer {
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                android.util.Log.i("RelaySpeech", "onReadyForSpeech")
                onLevel(0.2f)
            }
            override fun onBeginningOfSpeech() {
                android.util.Log.i("RelaySpeech", "onBeginningOfSpeech")
                onLevel(0.6f)
            }
            override fun onRmsChanged(rmsdB: Float) {
                val lvl = ((rmsdB + 2f) / 12f).coerceIn(0.15f, 1f)
                onLevel(lvl)
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = onLevel(0.1f)
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onResults(results: Bundle?) {
                failures = 0
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                android.util.Log.i("RelaySpeech", "DeviceRecognizer onResults: '$text'")
                // -1 / missing means the engine gives no score; treat as trusted so benign commands execute immediately.
                val confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.takeIf { it >= 0f } ?: 1f
                if (text.isNotBlank() && !paused) onHeard(text, confidence)
                main.postDelayed({ listen() }, 150)
            }

            override fun onError(error: Int) {
                android.util.Log.w("RelaySpeech", "DeviceRecognizer onError: $error, paused=$paused, active=$active, failures=$failures")
                if (paused) return
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        failures = 0
                        main.postDelayed({ listen() }, 150)
                    }
                    SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        try { recognizer?.destroy() } catch (_: Exception) {}
                        recognizer = null
                        main.postDelayed({ listen() }, 350)
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        onProblem("Relay needs the microphone permission to listen.")
                        active = false
                    }
                    else -> {
                        failures++
                        if (failures >= 15) {
                            onProblem("The phone's speech recognizer keeps failing (error $error). Listening is paused.")
                            active = false
                        } else {
                            try { recognizer?.destroy() } catch (_: Exception) {}
                            recognizer = null
                            main.postDelayed({ listen() }, 400L * minOf(failures, 3))
                        }
                    }
                }
            }
        })
        return r
    }
}
