package io.github.revocx35.telerouter.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * telerouter's speaker protocol (`wss://<server>/ws/client` with the device token in `X-Telerouter-Token`), the
 * same one the Linux/macOS speaker client speaks. Audio both ways is 16 kHz mono PCM16 little-endian in binary frames.
 */
object Protocol {
    const val SAMPLE_RATE = 16000
    private val json = Json { ignoreUnknownKeys = true }

    /** Speaker states the server reports. Unknown ones fall back to [State.OTHER]. */
    enum class State { IDLE, LISTENING, THINKING, SPEAKING, RINGING, CALL, OTHER;
        companion object {
            fun of(s: String?): State = entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: OTHER
        }
    }

    sealed interface Event {
        data class StateChanged(val state: State) : Event
        data class Activity(val id: String, val label: String, val text: String, val done: Boolean) : Event
        class Approval(val id: String, val question: String, val token: String, val ttlMs: Long, val agent: Boolean) : Event
        /** Call [contact] (an id from this phone's own list) from the phone's SIM (telerouter 0.42). */
        data class PlaceCall(val id: String, val contact: String) : Event
        data class ApprovalDone(val id: String) : Event
        data object Flush : Event
        data object Ping : Event
        /** [features] contains "utterance" when the server takes speech recognised on the phone (telerouter 0.16+);
         *  [language] is telerouter's speech language ("" = auto). */
        data class Config(val volume: Int, val serverVersion: String, val clientId: String = "", val name: String = "",
                          val language: String = "", val features: Set<String> = emptySet()) : Event
        /** [say]: the answer as a voice should read it (no markdown, code or links), "" from older servers. */
        data class Transcript(val fromUser: Boolean, val text: String, val say: String = "") : Event
        /** Another device heard the same "Hey Jarvis" and answers ([by] = its name; telerouter 0.26, its Voice settings
         *  decide who answers): stop listening, telerouter drops what this phone sends for that request. */
        data class StandDown(val by: String) : Event
    }

    /** A text frame from the server, or null for anything unknown (newer servers may send more). */
    fun parse(text: String): Event? {
        val o: JsonObject = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            return null
        }
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        fun required(k: String) = str(k)?.takeIf { it.isNotBlank() }
        fun literal(k: String) = (o[k] as? JsonPrimitive)?.takeUnless { it.isString }
        return when (str("type")) {
            "activity" -> {
                val done = literal("done")?.booleanOrNull ?: return null
                Event.Activity(required("id") ?: return null, str("label") ?: if (done) "" else return null,
                    str("text") ?: if (done) "" else return null, done)
            }
            "approval" -> {
                if ("kind" in o && str("kind") !in listOf("agent", "call")) return null
                val seconds = literal("expires_in")?.doubleOrNull ?: return null
                if (!seconds.isFinite() || seconds < 0.001) return null
                Event.Approval(required("id") ?: return null, required("question") ?: return null,
                    required("token") ?: return null, (seconds * 1000).toLong(), str("kind") == "agent")
            }
            "place_call" -> Event.PlaceCall(required("id") ?: return null, required("contact") ?: return null)
            "approval_done" -> Event.ApprovalDone(required("id") ?: return null)
            "state" -> Event.StateChanged(State.of(str("state")))
            "flush" -> Event.Flush
            "ping" -> Event.Ping
            "config" -> Event.Config(o["volume"]?.jsonPrimitive?.intOrNull ?: 100, str("server_version") ?: "",
                str("client_id") ?: "", str("name") ?: "", str("language") ?: "",
                (o["features"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: emptySet())
            "transcript" -> {
                val t = str("text") ?: return null
                Event.Transcript(str("role") == "user", t, str("say") ?: "")
            }
            "stand_down" -> Event.StandDown(str("by") ?: "")
            else -> null
        }
    }

    /** [speech] false: answers come as text only (telerouter doesn't speak them to this phone).
     *  [deviceStt]: the phone recognises speech itself and sends [utterance]s instead of listening audio. */
    fun hello(version: String, aec: Boolean, speech: Boolean = true, deviceStt: Boolean = false,
              platform: String = PLATFORM_PHONE): String = buildJsonObject {
        put("type", "hello"); put("version", version); put("platform", platform)
        put("aec", aec); put("transcript", true); put("speech", speech)
        if (platform == PLATFORM_PHONE) put("agent_events", true)
        if (deviceStt) put("stt", "device")
    }.toString()

    /** What was said, recognised on the phone: answers telerouter's listen, or starts a turn. "" = nothing said. */
    fun utterance(text: String): String = buildJsonObject {
        put("type", "utterance"); put("text", text.take(MAX_UTTERANCE))
    }.toString()

    /** The phone started listening itself (wake word, tap) on an open connection: a speaker that the same
     *  "Hey Jarvis" woke stands down (telerouter 0.16.1+). */
    fun wake(): String = buildJsonObject { put("type", "wake") }.toString()

    const val MAX_UTTERANCE = 2000
    /** telerouter ranks "android*" devices as phones (Voice -> Who answers); the watch is a speaker of its own. */
    const val PLATFORM_PHONE = "android"
    const val PLATFORM_WATCH = "wearos"
    const val FEATURE_UTTERANCE = "utterance"
    const val FEATURE_PHONE_CALLS = "phone_calls"

    /** Who this phone may call from its SIM: names only, the numbers stay here. Only for a telerouter with
     *  [FEATURE_PHONE_CALLS] (older ones close the connection on a message this long). */
    fun phoneContacts(contacts: List<CallContact>): String = buildJsonObject {
        put("type", "phone_contacts")
        put("contacts", JsonArray(contacts.take(CallContact.MAX).map { c -> buildJsonObject {
            put("id", c.id); put("name", c.name); put("number_type", c.numberType)
        } }))
    }.toString()

    /** Answers a [Event.PlaceCall]: [error] null = the phone is dialling. */
    fun callResult(id: String, error: String?): String = buildJsonObject {
        put("type", "call_result"); put("id", id); put("ok", error == null)
        if (error != null) put("error", error.take(200))
    }.toString()

    /** Start a turn. cue=false: the phone played its own start sound, so the server listens at once. */
    fun talk(cue: Boolean = false): String = buildJsonObject {
        put("type", "button"); put("action", "talk"); put("cue", cue)
    }.toString()

    /**
     * Our assistant sheet opened ([open] true) or was closed. telerouter keeps it on the device, so an agent that is
     * still working on an answer knows the person stopped listening and can call them instead
     * (`list_speakers.assistant_open`, and `assistant_changed_at` says when).
     */
    fun assistant(open: Boolean): String = buildJsonObject {
        put("type", "assistant"); put("open", open)
    }.toString()

    fun approvalAnswer(id: String, token: String, yes: Boolean) = buildJsonObject {
        put("type", "approval_answer"); put("id", id); put("token", token); put("answer", if (yes) "yes" else "no")
    }.toString()

    fun cancel(): String = buildJsonObject { put("type", "button"); put("action", "cancel") }.toString()

    fun pong(): String = """{"type":"pong"}"""
}
