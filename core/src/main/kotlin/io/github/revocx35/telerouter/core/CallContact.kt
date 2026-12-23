package io.github.revocx35.telerouter.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Someone Jarvis may call from this phone's SIM. Picked by the owner and kept on the phone; telerouter gets everything
 *  but the [number]. */
data class CallContact(val id: String, val name: String, val numberType: String, val number: String) {
    companion object {
        const val MAX = 100
        const val MAX_NAME = 60

        fun cleanName(s: String): String =
            s.map { if (it.isISOControl() || it in "<>\"\\") ' ' else it }.joinToString("").trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim()

        /** A number as it is dialled, or null when it isn't a plain phone number. `*` and `#` are refused: those are
         *  network codes (call forwarding and the like), not people. */
        fun cleanNumber(s: String): String? {
            val n = s.filterNot { it.isWhitespace() || it in "-()./\u00a0\u202a\u202c" }
            return n.takeIf { Regex("\\+?[0-9]{3,20}").matches(it) }
        }

        fun toJson(list: List<CallContact>): String = JsonArray(list.map { c -> buildJsonObject {
            put("id", c.id); put("name", c.name); put("type", c.numberType); put("number", c.number)
        } }).toString()

        fun fromJson(s: String): List<CallContact> = try {
            (Json.parseToJsonElement(s) as JsonArray).mapNotNull { e ->
                fun str(k: String) = ((e as? JsonObject)?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
                CallContact(str("id"), str("name"), str("type"), str("number")).takeIf { it.id.isNotEmpty() && it.number.isNotEmpty() }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
