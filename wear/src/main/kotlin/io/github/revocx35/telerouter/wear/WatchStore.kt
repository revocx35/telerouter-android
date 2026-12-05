package io.github.revocx35.telerouter.wear

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import io.github.revocx35.telerouter.core.Handover
import io.github.revocx35.telerouter.core.ServerConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Encrypts secrets with an AES-GCM key that never leaves the watch's Android Keystore. */
interface Sealer {
    fun seal(plain: String): String
    fun open(sealed: String): String
}

class KeystoreSealer : Sealer {
    private val alias = "telerouter-watch"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }
}

/**
 * What the phone handed over (address, the watch's device token, the proxy's sign-in cookies; token and cookies
 * sealed) and the watch's own settings.
 */
class WatchStore(context: Context, private val sealer: Sealer = KeystoreSealer()) {
    private val prefs = context.getSharedPreferences("telerouter-watch", Context.MODE_PRIVATE)
    private val _device = MutableStateFlow(prefs.getString("name", null)?.takeIf { prefs.contains("token") })

    /** The speaker this watch is in telerouter, or null until the phone set it up. */
    val device: StateFlow<String?> = _device

    fun server(): ServerConfig? {
        val base = prefs.getString("base", null) ?: return null
        val token = try {
            sealer.open(prefs.getString("token", null) ?: return null)
        } catch (e: Exception) {
            return null                     // the Keystore key is gone: set up again from the phone
        }
        return ServerConfig(base, token, prefs.getString("client_id", "")!!, prefs.getString("name", "Watch")!!)
    }

    @Synchronized fun save(s: Handover.Setup) {
        prefs.edit(commit = true) {
            putString("base", s.server.baseUrl); putString("token", sealer.seal(s.server.token))
            putString("client_id", s.server.clientId); putString("name", s.server.name)
            putString("cookies", sealer.seal(JsonObject(s.cookies.mapValues { JsonPrimitive(it.value) }).toString()))
        }
        _device.value = s.server.name
    }

    @Synchronized fun cookies(): Map<String, String> = try {
        val sealed = prefs.getString("cookies", null) ?: return emptyMap()
        Json.parseToJsonElement(sealer.open(sealed)).jsonObject.mapValues { it.value.jsonPrimitive.content }
    } catch (e: Exception) {
        emptyMap()
    }

    @Synchronized fun saveCookies(c: Map<String, String>) {
        if (!prefs.contains("token")) return
        prefs.edit { putString("cookies", sealer.seal(JsonObject(c.mapValues { JsonPrimitive(it.value) }).toString())) }
    }

    /** The watch was removed (by the phone, or telerouter refused the token): set up again from the phone. */
    @Synchronized fun forget() {
        prefs.edit(commit = true) { for (k in listOf("base", "token", "client_id", "name", "cookies")) remove(k) }
        _device.value = null
    }

    /** Jarvis speaks its answers on the watch (telerouter's voice); off: text only. */
    var spokenAnswers: Boolean
        get() = prefs.getBoolean("spoken_answers", true)
        set(v) = prefs.edit { putBoolean("spoken_answers", v) }

    /** Listen for "Hey Jarvis" while the screen is on ([WakeService]). Off by default: it costs battery. */
    var wakeWord: Boolean
        get() = prefs.getBoolean("wake_word", false)
        set(v) = prefs.edit { putBoolean("wake_word", v) }
}
