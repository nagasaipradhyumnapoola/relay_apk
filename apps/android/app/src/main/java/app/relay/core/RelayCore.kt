package app.relay.core

import org.json.JSONArray
import org.json.JSONObject

/** JNI entry points (src/main/cpp/relay_jni.c). UTF-8 bytes in, UTF-8 bytes out. */
internal object RelayCoreNative {
    @JvmStatic external fun abiVersion(): Int
    @JvmStatic external fun call(request: ByteArray): ByteArray?

    /** Null when loaded; otherwise why the native core is missing from this build. */
    val loadError: String? = try {
        System.loadLibrary("relay_jni")
        null
    } catch (e: UnsatisfiedLinkError) {
        "Relay's core library is missing from this build (${e.message})."
    }
}

class RelayCoreException(val code: String, message: String) : Exception(message)

enum class Autonomy(val wire: String) { Guide("guide"), Assist("assist"), Delegate("delegate") }

/** Transport for relay-core JSON calls; the JNI bridge in the app, a fake-free direct handler is not needed in tests. */
fun interface CoreTransport {
    fun call(requestJson: String): String
}

/**
 * relay-core: parsing, policy, validation of model proposals and the voice state machine — the
 * same Rust code the Windows and macOS apps use (ADR-0003). Every call is a JSON request.
 */
class RelayCore(private val transport: CoreTransport = JniTransport) {

    object JniTransport : CoreTransport {
        override fun call(requestJson: String): String {
            RelayCoreNative.loadError?.let { throw RelayCoreException("not_loaded", it) }
            val out = RelayCoreNative.call(requestJson.toByteArray(Charsets.UTF_8))
                ?: throw RelayCoreException("null_response", "relay-core returned nothing")
            return String(out, Charsets.UTF_8)
        }
    }

    fun abiVersion(): Int = RelayCoreNative.abiVersion()

    fun plan(utterance: String, isFinal: Boolean, autonomy: Autonomy): PlanResult {
        val r = request(JSONObject().put("op", "plan").put("utterance", utterance).put("final", isFinal).put("autonomy", autonomy.wire))
        return PlanResult(
            utterance = r.getString("utterance"),
            steps = Models.steps(r.getJSONArray("steps")),
            unresolved = Models.strings(r.optJSONArray("unresolved")),
            needsConfirmation = r.optBoolean("needs_confirmation"),
        )
    }

    /** Validate and authorize model-proposed actions (untrusted JSON objects). */
    fun decide(actions: JSONArray, isFinal: Boolean, autonomy: Autonomy): DecideResult {
        val steps = mutableListOf<PlannedStep>()
        val rejected = mutableListOf<String>()

        val nativeActions = JSONArray()

        for (i in 0 until minOf(actions.length(), 8)) {
            val a = actions.optJSONObject(i) ?: continue
            val kind = a.optString("kind")
            if (isUiAction(kind)) {
                val step = decideUiAction(a, isFinal, autonomy)
                if (step != null) {
                    steps.add(step)
                } else {
                    rejected.add("Invalid UI action: $a")
                }
            } else {
                nativeActions.put(a)
            }
        }

        if (nativeActions.length() > 0 || actions.length() == 0) {
            try {
                val r = request(JSONObject().put("op", "decide").put("actions", nativeActions).put("final", isFinal).put("autonomy", autonomy.wire))
                steps.addAll(Models.steps(r.getJSONArray("steps")))
                val nativeRejected = Models.strings(r.optJSONArray("rejected"))
                for (rej in nativeRejected) {
                    if (!rej.contains("unknown variant `tap`") && !rej.contains("unknown variant `scroll`") && !rej.contains("unknown variant `back`")) {
                        rejected.add(rej)
                    }
                }
            } catch (e: RelayCoreException) {
                throw e
            } catch (e: Exception) {
                rejected.add("Native decide failed: ${e.message}")
            }
        }

        val needsConfirmation = steps.any { it.decision is Decision.Confirm }
        return DecideResult(steps, rejected, needsConfirmation)
    }

    fun resolveName(spoken: String, candidates: List<String>, limit: Int = 3): List<NameMatch> {
        val r = requestArray(JSONObject().put("op", "resolve_name").put("spoken", spoken).put("candidates", JSONArray(candidates)).put("limit", limit))
        return (0 until r.length()).map { i -> r.getJSONObject(i).let { NameMatch(it.getString("candidate"), it.getDouble("score").toFloat()) } }
    }

    fun voiceStep(session: VoiceSession, event: JSONObject): VoiceSession {
        val r = request(JSONObject().put("op", "voice_step").put("session", session.toJson()).put("event", event))
        return VoiceSession(r.getString("state"), r.optBoolean("always_on"))
    }

    private fun raw(req: JSONObject): Any {
        val response = JSONObject(transport.call(req.toString()))
        if (!response.optBoolean("ok")) {
            val e = response.optJSONObject("error")
            throw RelayCoreException(e?.optString("code") ?: "unknown", e?.optString("message") ?: "relay-core error")
        }
        return response.get("result")
    }

    private fun request(req: JSONObject): JSONObject = raw(req) as JSONObject
    private fun requestArray(req: JSONObject): JSONArray = raw(req) as JSONArray

    companion object {
        private val RISKY_WORDS = setOf(
            "delete", "remove", "erase", "clear", "cancel", "discard", "trash", "empty", "purge",
            "send", "post", "share", "publish", "upload", "submit", "tweet", "broadcast",
            "pay", "buy", "purchase", "order", "checkout", "transfer", "subscribe", "tip",
            "block", "report", "unfollow", "unsubscribe", "leave", "end call", "log out", "logout", "sign out",
            "book", "reserve", "withdraw", "deposit", "redeem", "claim", "trade", "sell", "bid"
        )

        fun isRiskyLabel(label: String): Boolean {
            val lower = label.lowercase()
            val head = lower.substringBefore(',').trim()
            val words = head.split(Regex("[^a-zA-Z0-9]+")).filter { it.isNotEmpty() }.take(4)
            val joined = words.joinToString(" ")
            val currencySymbols = setOf('₹', '$', '€', '£', '¥')
            val money = head.any { it in currencySymbols } || words.any { it in setOf("rs", "inr", "usd", "rupees", "dollars") }
            if (money) return true
            return RISKY_WORDS.any { r ->
                if (r.contains(' ')) {
                    " $joined ".contains(" $r ")
                } else {
                    words.any { w -> w == r || (w.length > r.length + 1 && w.startsWith(r) && (w.endsWith("ing") || w.endsWith("s") || w.endsWith("ed"))) }
                }
            }
        }

        fun isUiAction(kind: String): Boolean = kind in setOf(
            "tap", "long_press", "set_text", "scroll", "tap_label", "back", "home", "press_key", "describe_screen", "compose_message"
        )

        fun decideUiAction(o: JSONObject, isFinal: Boolean, autonomy: Autonomy): PlannedStep? {
            val kind = o.optString("kind")
            val action = try {
                Models.action(o)
            } catch (e: Exception) {
                return null
            }
            if (!isFinal) {
                return PlannedStep(action, actionDescription(action), "safe", Decision.Deny("I'll act once you've finished speaking."))
            }
            if (autonomy == Autonomy.Guide) {
                return PlannedStep(action, actionDescription(action), "safe", Decision.Deny("You're in Guide mode, so I won't do that myself."))
            }
            return when (kind) {
                "tap" -> {
                    val label = o.optString("label")
                    val risky = isRiskyLabel(label)
                    val decision = if (risky) Decision.Confirm("Press “$label”?") else Decision.Allow
                    PlannedStep(action, actionDescription(action), if (risky) "consequential" else "safe", decision)
                }
                "long_press" -> {
                    val label = o.optString("label")
                    val risky = isRiskyLabel(label)
                    val decision = if (risky) Decision.Confirm("Press and hold “$label”?") else Decision.Allow
                    PlannedStep(action, actionDescription(action), if (risky) "consequential" else "safe", decision)
                }
                "scroll" -> PlannedStep(action, actionDescription(action), "safe", Decision.Allow)
                "back" -> PlannedStep(action, actionDescription(action), "safe", Decision.Allow)
                "home" -> PlannedStep(action, actionDescription(action), "safe", Decision.Allow)
                "describe_screen" -> PlannedStep(action, actionDescription(action), "informational", Decision.Allow)
                "set_text" -> {
                    val label = o.optString("label")
                    val text = o.optString("text")
                    if (text.length > 200) {
                        PlannedStep(action, actionDescription(action), "reversible", Decision.Deny("That's more than 200 characters, too long to read back before typing."))
                    } else {
                        PlannedStep(action, actionDescription(action), "reversible", Decision.Confirm("Type “$text” into $label?"))
                    }
                }
                "press_key" -> {
                    val key = o.optString("key", "enter")
                    if (key.equals("enter", ignoreCase = true)) {
                        PlannedStep(action, "Press Enter", "reversible", Decision.Confirm("Press Enter?"))
                    } else {
                        PlannedStep(action, "Press $key", "safe", Decision.Allow)
                    }
                }
                "compose_message" -> PlannedStep(action, actionDescription(action), "safe", Decision.Allow)
                "tap_label" -> {
                    val label = o.optString("label")
                    val risky = isRiskyLabel(label)
                    val decision = if (risky) Decision.Confirm("Press “$label”?") else Decision.Allow
                    PlannedStep(action, actionDescription(action), if (risky) "consequential" else "safe", decision)
                }
                else -> null
            }
        }

        private fun actionDescription(a: RelayAction): String = when (a) {
            is RelayAction.Tap -> if (a.label.isNotBlank()) "Press ${a.label}" else "Press item ${a.target}"
            is RelayAction.LongPress -> if (a.label.isNotBlank()) "Press and hold ${a.label}" else "Press and hold item ${a.target}"
            is RelayAction.Scroll -> "Scroll ${a.direction}"
            is RelayAction.SetText -> if (a.label.isNotBlank()) "Type in ${a.label}" else "Type text"
            RelayAction.Back -> "Go back"
            RelayAction.Home -> "Go home"
            RelayAction.DescribeScreen -> "Describe screen"
            is RelayAction.PressKey -> "Press ${a.key}"
            is RelayAction.ComposeMessage -> "Draft ${a.channel} to ${a.to}"
            is RelayAction.TapLabel -> "Press ${a.label}"
            else -> "Action"
        }
    }
}
