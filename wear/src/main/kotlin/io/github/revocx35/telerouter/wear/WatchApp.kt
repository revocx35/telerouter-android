package io.github.revocx35.telerouter.wear

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import io.github.revocx35.telerouter.assist.AudioOut
import io.github.revocx35.telerouter.assist.Conversation
import io.github.revocx35.telerouter.assist.Transport
import io.github.revocx35.telerouter.audio.Chime
import io.github.revocx35.telerouter.audio.MicIn
import io.github.revocx35.telerouter.audio.Player
import io.github.revocx35.telerouter.core.Connection
import io.github.revocx35.telerouter.core.Handover
import io.github.revocx35.telerouter.core.HostCookies
import io.github.revocx35.telerouter.core.Protocol
import io.github.revocx35.telerouter.core.ServerConfig
import io.github.revocx35.telerouter.core.StoreCookieJar
import io.github.revocx35.telerouter.core.TelerouterError
import io.github.revocx35.telerouter.core.Trust
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

class WatchApp : Application() {
    lateinit var store: WatchStore
        private set
    lateinit var assistant: WatchAssistant
        private set

    override fun onCreate() {
        super.onCreate()
        store = WatchStore(this)
        assistant = WatchAssistant(this, store)
    }
}

val Context.watchApp get() = applicationContext as WatchApp

/**
 * The watch's conversations with Jarvis: telerouter's Whisper hears the watch's microphone and its voice answers on
 * the watch's speaker (or connected earbuds). The same [Conversation] logic as the phone app, without the wake word
 * and the on-device speech (a tap, the tile or the Home key starts it).
 */
class WatchAssistant(private val context: Context, private val store: WatchStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null
    private val _current = MutableStateFlow<Conversation?>(null)
    val current: StateFlow<Conversation?> = _current

    private var http: Pair<String, Pair<HostCookies, OkHttpClient>>? = null

    val hasMic get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The proxy's cookies for [base], kept sealed in the store, and a client that sends them. */
    @Synchronized private fun net(base: String): Pair<HostCookies, OkHttpClient> {
        http?.takeIf { it.first == base }?.let { return it.second }
        val cookies = HostCookies(base, store.cookies(), store::saveCookies)
        return (cookies to Trust.client(StoreCookieJar(cookies))).also { http = base to it }
    }

    /** Start (or ask again in) a conversation. False when the watch isn't set up yet. */
    fun begin(): Boolean {
        val cfg = store.server() ?: return false
        val conv = _current.value?.takeIf { it.active } ?: newConversation(cfg)
        requestFocus()
        if (hasMic) conv.start()
        return true
    }

    /** The phone set the watch up again or removed it: drop the open conversation and the old cookies. */
    fun reset() {
        scope.launch { _current.value?.end() }
        synchronized(this) { http = null }
    }

    private fun newConversation(cfg: ServerConfig): Conversation {
        val player = lazy { Player(AudioAttributes.USAGE_ASSISTANT) }
        val speech = store.spokenAnswers
        val (cookies, client) = net(cfg.baseUrl)
        val out = object : AudioOut {
            override fun play(pcm: ByteArray) { if (speech) player.value.play(pcm) }
            override fun flush() { if (player.isInitialized()) player.value.flush() }
            override fun chime(listening: Boolean) = player.value.play(if (listening) Chime.listening() else Chime.error())
            override fun release() { if (player.isInitialized()) player.value.release() }
        }
        val conv = Conversation(
            transportFactory = { l ->
                WatchTransport(Connection(cfg, BuildConfig.VERSION_NAME, Forget(l, store), client,
                    renewSignIn = { renewFromPhone(cfg.clientId, cookies) }, speech = speech, deviceStt = false,
                    platform = Protocol.PLATFORM_WATCH, device = "watch",
                    signInHint = "Sign in again in the telerouter app on your phone."), store)
            },
            mic = MicIn(),
            out = out,
            scope = scope,
            io = Dispatchers.IO,
            onEnded = ::abandonFocus,
        )
        _current.value = conv
        return conv
    }

    /**
     * The proxy wants a new sign-in: ask the phone (Data Layer, over Bluetooth or the cloud), which renews its own
     * and answers with fresh proxy cookies. Blocking; runs on the connection's IO thread.
     */
    private fun renewFromPhone(clientId: String, cookies: HostCookies): Boolean = try {
        val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 5, TimeUnit.SECONDS)
        nodes.sortedByDescending { it.isNearby }.any { n ->
            val r = try {
                Tasks.await(Wearable.getMessageClient(context).sendRequest(n.id, Handover.PATH_SIGN_IN,
                    Handover.signInRequest(clientId)), 20, TimeUnit.SECONDS)
            } catch (e: Exception) {
                null
            }
            val s = r?.let(Handover::parseSignIn)
            if (s != null && s.ok && s.cookies.isNotEmpty()) { cookies.replace(s.cookies); true } else false
        }
    } catch (e: Exception) {
        Log.w("telerouter.watch", "no phone to renew the sign-in: ${e.javaClass.simpleName}")
        false
    }

    private fun requestFocus() {
        if (focus != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build()
        audio.requestAudioFocus(req)
        focus = req
    }

    private fun abandonFocus() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }
}

/** telerouter refused the token: the watch was removed there, so it forgets it (set up again from the phone). */
private class WatchTransport(private val c: Connection, private val store: WatchStore) : Transport {
    override fun connect() = try {
        c.connect()
    } catch (e: TelerouterError) {
        if (e.unauthorized) store.forget()
        throw e
    }
    override fun talk() = c.talk()
    override fun cancel() = c.cancel()
    override fun utterance(text: String) = c.utterance(text)
    override fun wake() = c.wake()
    override fun sendAudio(pcm: ByteArray) = c.sendAudio(pcm)
    override fun close() = c.close()
}

private class Forget(private val l: Connection.Listener, private val store: WatchStore) : Connection.Listener by l {
    override fun onClosed(error: TelerouterError?) {
        if (error?.unauthorized == true) store.forget()
        l.onClosed(error)
    }
}
