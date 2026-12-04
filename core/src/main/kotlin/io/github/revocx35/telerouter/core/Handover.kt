package io.github.revocx35.telerouter.core

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * What the phone app hands the watch app (Wear OS Data Layer: only the paired watch, and only an app with the same
 * package name and signing key, can send or receive these). The watch has no browser, so it can't sign in to the
 * proxy in front of telerouter (e.g. Authentik) itself:
 *
 * - [PATH_SETUP] phone → watch: the watch's own device token (the phone added it with its admin session) and the
 *   proxy's sign-in cookies. Never telerouter's admin session: that stays on the phone ([proxyCookies]).
 * - [PATH_SIGN_IN] watch → phone: the proxy's cookie expired; the phone renews its own sign-in and answers with
 *   fresh proxy cookies. Only for the watch the phone set up ([signInRequest] carries its device id).
 * - [PATH_FORGET] phone → watch: the watch was removed; forget the token and cookies.
 */
object Handover {
    /** Declared by the watch app (res/values/wear.xml), so the phone finds watches that have it installed. */
    const val CAPABILITY = "telerouter_watch"
    const val PATH_SETUP = "/telerouter/setup"
    const val PATH_SIGN_IN = "/telerouter/sign-in"
    const val PATH_FORGET = "/telerouter/forget"

    /** Cookies of telerouter itself (its admin session and SSO binding): never leave the phone. */
    const val OWN_COOKIE_PREFIX = "__Host-telerouter"

    private const val MAX_COOKIES = 20
    private const val MAX_BYTES = 16 * 1024
    private val json = Json { ignoreUnknownKeys = true }
    private val cookieName = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}$")

    data class Setup(val server: ServerConfig, val cookies: Map<String, String>)
    data class SignIn(val ok: Boolean, val cookies: Map<String, String>)

    /** The proxy's cookies from the phone's Cookie header for telerouter's address, without telerouter's own. */
    fun proxyCookies(header: String?): Map<String, String> = (header ?: "").split(";").mapNotNull { part ->
        val (n, v) = part.trim().split("=", limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        if (!cookieName.matches(n) || n.startsWith(OWN_COOKIE_PREFIX) || v.length > 4096) null else n to v
    }.take(MAX_COOKIES).toMap()

    fun setup(cfg: ServerConfig, cookies: Map<String, String>): ByteArray = buildJsonObject {
        put("v", 1); put("base", cfg.baseUrl); put("token", cfg.token); put("client_id", cfg.clientId); put("name", cfg.name)
        putJsonObject("cookies") { for ((k, v) in cookies) put(k, v) }
    }.toString().toByteArray()

    /** null for anything malformed: the address must be a plain https origin and the token a device token. */
    fun parseSetup(bytes: ByteArray): Setup? {
        val o = obj(bytes) ?: return null
        val base = str(o, "base") ?: return null
        val normal = try { ServerUrl.normalize(base) } catch (e: IllegalArgumentException) { return null }
        if (normal != base) return null
        val token = str(o, "token")?.takeIf { it.startsWith("trc_") && it.length in 20..200 } ?: return null
        val name = (str(o, "name") ?: "Watch").replace(Regex("[\\x00-\\x1f<>]"), "").take(64).ifEmpty { "Watch" }
        val cid = (str(o, "client_id") ?: "").takeIf { it.length <= 64 } ?: return null
        return Setup(ServerConfig(base, token, cid, name), cookies(o))
    }

    fun signInRequest(clientId: String): ByteArray = buildJsonObject { put("v", 1); put("client_id", clientId) }.toString().toByteArray()

    fun parseSignInRequest(bytes: ByteArray): String? = obj(bytes)?.let { str(it, "client_id") }?.takeIf { it.isNotEmpty() }

    fun signIn(ok: Boolean, cookies: Map<String, String>): ByteArray = buildJsonObject {
        put("v", 1); put("ok", ok)
        putJsonObject("cookies") { for ((k, v) in cookies) put(k, v) }
    }.toString().toByteArray()

    fun parseSignIn(bytes: ByteArray): SignIn? {
        val o = obj(bytes) ?: return null
        return SignIn(o["ok"]?.jsonPrimitive?.booleanOrNull == true, cookies(o))
    }

    private fun obj(bytes: ByteArray): JsonObject? {
        if (bytes.size > MAX_BYTES) return null
        return try { json.parseToJsonElement(String(bytes)).jsonObject } catch (e: Exception) { null }
    }

    private fun str(o: JsonObject, k: String) = try { o[k]?.jsonPrimitive?.contentOrNull } catch (e: Exception) { null }

    private fun cookies(o: JsonObject): Map<String, String> {
        val c = try { o["cookies"]?.jsonObject } catch (e: Exception) { null } ?: return emptyMap()
        return proxyCookies(c.entries.mapNotNull { (k, v) -> str(c, k)?.let { "$k=$it" } }.joinToString("; "))
    }
}

/**
 * The watch's cookies: only for telerouter's own host, never telerouter's session cookies (only the proxy's sign-in
 * is kept). [changed] persists them (the watch app seals them with a Keystore key).
 */
class HostCookies(base: String, initial: Map<String, String>, private val changed: (Map<String, String>) -> Unit) : CookieStore {
    private val host = URI(base).host
    private val jar = LinkedHashMap(initial)

    @Synchronized fun all(): Map<String, String> = LinkedHashMap(jar)

    @Synchronized fun replace(cookies: Map<String, String>) {
        jar.clear(); jar.putAll(cookies); changed(all())
    }

    @Synchronized override fun header(url: String): String? {
        if (!URI(url).host.equals(host, ignoreCase = true)) return null
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifEmpty { null }
    }

    @Synchronized override fun save(url: String, setCookie: String) {
        if (!URI(url).host.equals(host, ignoreCase = true)) return
        val (nv) = setCookie.split(";", limit = 2)
        val (n, v) = nv.split("=", limit = 2).map { it.trim() }.takeIf { it.size == 2 } ?: return
        if (n.startsWith(Handover.OWN_COOKIE_PREFIX)) return
        val gone = setCookie.contains("expires=Thu, 01 Jan 1970", ignoreCase = true) || setCookie.contains("max-age=0", true)
        val before = jar[n]
        if (gone) jar.remove(n) else if (Handover.proxyCookies("$n=$v").isNotEmpty()) jar[n] = v else return
        if (jar[n] != before) changed(all())
    }
}
