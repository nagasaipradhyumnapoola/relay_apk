package app.relay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import app.relay.assistant.Assistant
import app.relay.assistant.AssistantEvents
import app.relay.assistant.StepReport
import app.relay.assistant.YesNo
import app.relay.core.RelayCore
import app.relay.core.RelayCoreException
import app.relay.core.RelayCoreNative
import app.relay.core.VoiceSession
import app.relay.data.History
import app.relay.data.Outcome
import app.relay.data.Secrets
import app.relay.data.SettingsStore
import app.relay.data.SpeechSettings
import app.relay.exec.AppCatalog
import app.relay.exec.Executor
import app.relay.net.UrlConnectionTransport
import app.relay.assistant.ExperienceController
import app.relay.assistant.ScreenConsent
import app.relay.providers.AgentPlanner
import app.relay.providers.ReasoningService
import app.relay.service.RelayAccessibilityService
import app.relay.service.RelayService
import app.relay.speech.CloudSpeech
import app.relay.speech.DeviceRecognizer
import app.relay.speech.MicCapture
import app.relay.speech.SpeechKind
import app.relay.speech.SpeechResult
import app.relay.speech.VoiceOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the screen, the edge light and the task pop show. */
data class HostState(
    val listening: Boolean = false,
    val busy: Boolean = false,
    val voiceState: String = "idle",
    /** Real microphone level 0–1 while listening (never synthesized). */
    val level: Float = 0f,
    val question: String? = null,
    /** Step n of total while working: honest progress, no invented percentages. */
    val step: Int = 0,
    val total: Int = 0,
    val stepText: String = "",
    val problem: String? = null,
)

/** A finished step, for the notch-like pop on the phone. */
data class TaskCard(val text: String, val outcome: Outcome)

/**
 * The whole Android engine behind one object, shared by the activity, the foreground service and
 * the accessibility service: always-on listening, the conversation loop, questions answered by
 * voice or by tap, and state for every surface. Mirrors apps/windows RelayHost.
 */
class RelayHost(private val app: Context) {
    val settings = SettingsStore(app)
    val secrets = Secrets(app)
    val history = History(app)
    val apps = AppCatalog(app)
    val core = RelayCore()
    val reasoning = ReasoningService(UrlConnectionTransport, { settings.reasoning }, secrets::read)
    val speech = CloudSpeech(UrlConnectionTransport, { settings.speech }, { settings.reasoning.allowCloud }, secrets::read,
        freeUrl = { settings.reasoning.freeUrl })
    private val voice = VoiceOut(app)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Any()

    private val _state = MutableStateFlow(HostState(problem = RelayCoreNative.loadError))
    val state: StateFlow<HostState> = _state
    private val _cards = MutableSharedFlow<TaskCard>(extraBufferCapacity = 8)
    val cards: SharedFlow<TaskCard> = _cards
    private val _historyChanged = MutableStateFlow(0)
    val historyChanged: StateFlow<Int> = _historyChanged
    private val _edgeLight = MutableStateFlow(settings.edgeLight)
    val edgeLight: StateFlow<Boolean> = _edgeLight
    private val _highContrast = MutableStateFlow(settings.highContrast)
    val highContrast: StateFlow<Boolean> = _highContrast

    fun setEdgeLight(on: Boolean) {
        settings.edgeLight = on
        _edgeLight.value = on
    }

    fun setHighContrast(on: Boolean) {
        settings.highContrast = on
        _highContrast.value = on
    }

    private var current: Job? = null
    private var pendingAnswer: CompletableDeferred<String?>? = null
    private var queued: Triple<String, Float, Boolean>? = null
    private var recognizer: DeviceRecognizer? = null
    private var mic: MicCapture? = null

    private val executor = Executor(app, core, apps, reasoning) { RelayAccessibilityService.access }
    private val agent = AgentPlanner(reasoning) { apps.apps.map { it.name } }
    private val consent = object : ScreenConsent {
        override var shareScreen: Boolean
            get() = settings.shareScreen
            set(v) { settings.shareScreen = v }
        override val providerName: String get() = ReasoningService.find(settings.reasoning.providerId)?.name ?: "your reasoning provider"
    }
    /** Normal / Accessibility Mode behaviour on the same engine (Addendum E). */
    val experience = ExperienceController(
        settings, { RelayAccessibilityService.access }, ::speak, { voice.stopAll() },
        { outcome -> RelayAccessibilityService.feedback(outcome, settings.experience.haptics) },
        { x -> voice.configure(x.rate, x.language, x.privateAudio, x.screenReaderStream) },
        { element -> pressElement(element) },
    )
    private val assistant: Assistant = Assistant(core, executor, history, ::speak, { line -> android.util.Log.i("Relay", line) },
        agent, reasoning, { RelayAccessibilityService.access }, consent,
        object : AssistantEvents {
            override fun stateChanged(session: VoiceSession) = _state.update { it.copy(voiceState = session.state) }
            override fun stepStarted(index: Int, total: Int, description: String) =
                _state.update { it.copy(step = index + 1, total = total, stepText = description) }
            override fun stepRecorded(report: StepReport) {
                _historyChanged.update { it + 1 }
                _cards.tryEmit(TaskCard(report.spoken.ifBlank { report.description }, report.outcome))
            }
            override fun finished() = _state.update { it.copy(step = 0, total = 0, stepText = "") }
            override fun stopListeningRequested() = stopListening()
        },
        afterStep = { outcome -> experience.afterStep(outcome) })

    init {
        scope.launch(Dispatchers.IO) { apps.refresh() }
        settings.experience.let { x -> voice.configure(x.rate, x.language, x.privateAudio, x.screenReaderStream) }
    }

    val coreReady get() = RelayCoreNative.loadError == null

    fun hasMicPermission() = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // ------------------------------------------------------------------ listening

    fun toggleListening() {
        if (_state.value.listening) stopListening() else startListening()
    }

    /** Starts the foreground service, which calls [beginCapture] once it is in the foreground. */
    fun startListening() {
        if (_state.value.listening) return
        if (!hasMicPermission()) {
            _state.update { it.copy(problem = "Relay needs the microphone permission. Open Relay and allow it.") }
            return
        }
        ContextCompat.startForegroundService(app, Intent(app, RelayService::class.java))
    }

    internal fun beginCapture() {
        main.post { beginCaptureNow() }
    }

    private fun beginCaptureNow() {
        if (_state.value.listening) return
        _state.update { it.copy(listening = true, problem = null) }
        assistant.transition("activate", alwaysOn = true)
        RelayAccessibilityService.haptic(listening = true)
        if (speech.isCloud(SpeechKind.Stt)) {
            mic = MicCapture(onUtterance = { wav -> scope.launch { onCloudUtterance(wav) } }, onLevel = ::onLevel).also {
                if (!it.start()) stopListening("The microphone couldn't be opened.")
            }
        } else {
            recognizer = DeviceRecognizer(app, onHeard = { text, conf -> submit(text, conf, fromVoice = true) }, onLevel = ::onLevel,
                onProblem = { msg -> stopListening(msg) }).also { if (!it.start()) stopListening(null) }
        }
    }

    fun stopListening(problem: String? = null) {
        main.post { stopListeningNow(problem) }
    }

    private fun stopListeningNow(problem: String?) {
        val was = _state.value.listening
        recognizer?.stop(); recognizer = null
        mic?.stop(); mic = null
        synchronized(gate) { cancelCurrent() }
        _state.update { it.copy(listening = false, level = 0f, problem = problem ?: it.problem) }
        if (was) {
            assistant.transition("deactivate")
            RelayAccessibilityService.haptic(listening = false)
        }
        app.stopService(Intent(app, RelayService::class.java))
    }

    private fun onLevel(level: Float) = _state.update { it.copy(level = level) }

    private suspend fun onCloudUtterance(wav: ByteArray) {
        if (!_state.value.listening) return
        val r = withContext(Dispatchers.IO) { speech.transcribe(wav) }
        if (!r.ok) {
            android.util.Log.w("Relay", "cloud speech to text: ${r.message}")
            _state.update { it.copy(problem = r.message) }
            return
        }
        // A cloud transcript has no confidence score and there is no second recognizer to agree
        // with it here, so anything that would change something is read back first.
        if (!r.text.isNullOrBlank() && _state.value.listening) submit(r.text, 1f, fromVoice = true)
    }

    // ------------------------------------------------------------------ requests

    /** A command typed or spoken. While a question is pending, this is its answer. */
    fun submit(raw: String, confidence: Float = 1f, fromVoice: Boolean = false) {
        val text = raw.trim()
        if (text.isEmpty()) return
        synchronized(gate) {
            pendingAnswer?.let {
                it.complete(text)
                return
            }
            // Repeat, more/less detail, explore, pause, switch mode: instant, local, work even mid-task.
            experience.localCommand(text)?.let { run ->
                scope.launch { run() }
                return
            }
            if (current != null) {
                when {
                    YesNo.parse(text) == false || text.equals("stop", ignoreCase = true) -> cancelCurrent()
                    YesNo.parse(text) != null -> Unit // a bare yes/no with no question waiting is never queued
                    else -> queued = Triple(text, confidence, fromVoice)
                }
                return
            }
            current = launchRequest(text, confidence).also { it.start() }
        }
    }

    /** "Press this" while exploring: tap that exact element, authorized like any other step. */
    fun pressElement(element: app.relay.exec.UiElement) {
        synchronized(gate) {
            if (current != null) return
            current = scope.launch(start = CoroutineStart.LAZY) {
                _state.update { it.copy(busy = true) }
                try {
                    assistant.pressElement(element, ::ask)
                } finally {
                    _state.update { it.copy(busy = false, step = 0, total = 0, stepText = "") }
                    replayQueued(coroutineContext[Job])
                }
            }.also { it.start() }
        }
    }

    /** Answer the pending yes/no question from a button. */
    fun answer(yes: Boolean) {
        synchronized(gate) { pendingAnswer }?.complete(if (yes) "yes" else "no")
    }

    /** Stop talking and cancel what is in progress. */
    fun interrupt() = synchronized(gate) { cancelCurrent() }

    /** Created lazily so [current] is assigned before the request can finish. */
    private fun launchRequest(text: String, confidence: Float): Job = scope.launch(start = CoroutineStart.LAZY) {
        _state.update { it.copy(busy = true) }
        try {
            if (!coreReady) {
                speak(RelayCoreNative.loadError ?: "Relay's core is missing.")
                return@launch
            }
            experience.beforeRequest()
            assistant.handle(text, confidence, ::ask)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RelayCoreException) {
            android.util.Log.e("Relay", "core error", e)
            speak("Something went wrong, so I stopped.")
        } finally {
            if (BuildConfig.DEBUG) android.util.Log.i("RelayTest", "FINISHED $text")
            _state.update { it.copy(busy = false, step = 0, total = 0, stepText = "") }
            replayQueued(coroutineContext[Job])
        }
    }

    private fun replayQueued(finished: Job?) {
        synchronized(gate) {
            if (current === finished) current = null
            val q = queued
            queued = null
            // Only when nothing else started, no question waits, and (for voice) the user still listens.
            if (q != null && current == null && pendingAnswer == null && (!q.third || _state.value.listening)) {
                current = launchRequest(q.first, q.second).also { it.start() }
            }
        }
    }

    private suspend fun ask(question: String): String? {
        val answer = CompletableDeferred<String?>()
        synchronized(gate) { pendingAnswer = answer }
        _state.update { it.copy(question = question) }
        return try {
            speak(question)
            if (BuildConfig.DEBUG && testAutoAnswer) {
                android.util.Log.i("RelayTest", "ASKED $question -> yes (auto)")
                return "yes"
            }
            withTimeoutOrNull(15_000) { answer.await() }
        } finally {
            synchronized(gate) { if (pendingAnswer === answer) pendingAnswer = null }
            _state.update { it.copy(question = null) }
        }
    }

    private fun cancelCurrent() {
        queued = null
        voice.stopAll()
        pendingAnswer?.complete(null)
        current?.cancel()
    }

    // ------------------------------------------------------------------ speaking

    /** The chosen cloud voice when it works; the phone's voice otherwise (never silent). Relay never hears itself. */
    suspend fun speak(text: String) {
        if (text.isNotBlank()) experience.lastSpoken = text
        setCapturePaused(true)
        try {
            if (speech.isCloud(SpeechKind.Tts) && text.isNotBlank()) {
                val r = withContext(Dispatchers.IO) { speech.synthesize(text) }
                if (r.ok) {
                    try {
                        voice.play(r.audio!!)
                        return
                    } catch (e: IllegalArgumentException) {
                        android.util.Log.w("Relay", "cloud voice couldn't play: ${e.message}")
                    }
                } else {
                    android.util.Log.w("Relay", "cloud voice: ${r.message} Using the phone's voice.")
                }
            }
            voice.speak(text)
        } finally {
            setCapturePaused(false)
        }
    }

    private fun setCapturePaused(paused: Boolean) {
        mic?.paused = paused
        main.post { recognizer?.setPaused(paused) }
    }

    fun saveSpeech(s: SpeechSettings) {
        val wasListening = _state.value.listening
        settings.speech = s
        if (wasListening) {
            // The capture path depends on the transcriber: restart listening on the new one.
            stopListening()
            main.postDelayed({ startListening() }, 400)
        }
    }

    fun clearProblem() = _state.update { it.copy(problem = null) }

    /** Debug builds only (set by the scenario runner): answer every question "yes" after asking it. */
    @Volatile var testAutoAnswer = false

    /**
     * Real round trip with the chosen cloud speech provider. Voice: synthesize a sentence and play
     * it. Speech to text: the phone's own voice renders a sentence to WAV, which is transcribed.
     */
    suspend fun speechTest(kind: SpeechKind): SpeechResult {
        if (!speech.isCloud(kind)) {
            return SpeechResult(true, if (kind == SpeechKind.Stt) "Speech to text uses this phone's recognizer." else "The voice is this phone's voice.")
        }
        if (kind == SpeechKind.Tts) {
            val r = withContext(Dispatchers.IO) { speech.synthesize("Relay's voice is connected.") }
            if (r.ok) voice.play(r.audio!!)
            return r
        }
        val phrase = "Open the calculator and tell me the time."
        val wav = voice.render(phrase, app.cacheDir)
            ?: return SpeechResult(false, "This phone's voice couldn't make a test recording.")
        val r = withContext(Dispatchers.IO) { speech.transcribe(wav) }
        return if (r.ok) r.copy(message = "Sent a recording of “$phrase” and heard back “${r.text}”.") else r
    }
}
