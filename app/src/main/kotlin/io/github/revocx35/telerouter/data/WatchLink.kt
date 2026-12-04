package io.github.revocx35.telerouter.data

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.WearableListenerService
import com.google.android.gms.wearable.Wearable
import io.github.revocx35.telerouter.app
import io.github.revocx35.telerouter.core.Handover
import io.github.revocx35.telerouter.core.Protocol
import io.github.revocx35.telerouter.core.ServerConfig
import io.github.revocx35.telerouter.core.TelerouterError
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * The watch app (Galaxy Watch, Wear OS) can't sign in to the proxy in front of telerouter: it has no browser. The
 * phone adds it to telerouter as a device of its own with the dashboard's admin session and hands it the token and
 * the proxy's sign-in cookies (never telerouter's admin session) over the Wear OS Data Layer, which only reaches the
 * paired watch and an app with this package name and signing key. [PhoneWearService] renews the cookies later.
 */
class WatchLink(private val context: Context, private val store: Store) {
    data class Watch(val nodeId: String, val name: String)

    /** A reachable watch with the telerouter watch app, or null (none, or no Google Play services). */
    suspend fun find(): Watch? = try {
        withTimeout(5000) {
            Wearable.getCapabilityClient(context).getCapability(Handover.CAPABILITY, CapabilityClient.FILTER_REACHABLE).await()
                .nodes.sortedByDescending { it.isNearby }.firstOrNull()?.let { Watch(it.id, it.displayName) }
        }
    } catch (e: Exception) {
        null
    }

    /** Add [w] to telerouter (replacing the watch added before) and hand it over. Throws [IOException] with a reason. */
    suspend fun setUp(w: Watch): ServerConfig = withContext(Dispatchers.IO) {
        val base = store.baseUrl ?: throw IOException("Sign in to telerouter first")
        val api = Net.api(base)
        val s = api.session()
        if (!s.loggedIn) throw TelerouterError("Sign in to the dashboard first")
        store.watchClientId?.let { api.removeDevice(it) }
        store.watchClientId = null; store.watchName = null
        val name = w.name.replace(Regex("[\\x00-\\x1f<>]"), "").trim().take(64).ifEmpty { "Watch" }
        val cfg = api.registerDevice(name, s.csrf, Protocol.PLATFORM_WATCH)
        val cookies = Handover.proxyCookies(WebCookies.header(base))
        val answer = try {
            withTimeout(15000) {
                Wearable.getMessageClient(context).sendRequest(w.nodeId, Handover.PATH_SETUP, Handover.setup(cfg, cookies)).await()
            }
        } catch (e: Exception) {
            null
        }
        if (answer == null || String(answer) != "ok") {
            api.removeDevice(cfg.clientId)
            throw IOException("The watch didn't answer. Open telerouter on the watch and try again.")
        }
        store.watchClientId = cfg.clientId
        store.watchName = cfg.name
        cfg
    }

    /** Remove the watch from telerouter (while the dashboard's session works) and tell it to forget its sign-in. */
    suspend fun remove() = withContext(Dispatchers.IO) {
        val base = store.baseUrl
        val id = store.watchClientId
        if (base != null && id != null) Net.api(base).removeDevice(id)
        store.watchClientId = null; store.watchName = null
        try {
            withTimeout(5000) {
                val nodes = Wearable.getCapabilityClient(context).getCapability(Handover.CAPABILITY, CapabilityClient.FILTER_REACHABLE).await().nodes
                for (n in nodes) Wearable.getMessageClient(context).sendMessage(n.id, Handover.PATH_FORGET, ByteArray(0)).await()
            }
        } catch (_: Exception) {}
    }
}

/**
 * Answers the watch when the proxy's cookie it has expired: the phone renews its own sign-in (following the proxy's
 * redirects with the WebView's cookies, as for its own connection) and sends back fresh proxy cookies. Only for the
 * watch this phone set up.
 */
class PhoneWearService : WearableListenerService() {
    private val io = Executors.newSingleThreadExecutor()

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path != Handover.PATH_SIGN_IN) return null
        val store = app.store
        return Tasks.call(io) {
            val id = Handover.parseSignInRequest(request)
            val base = store.baseUrl
            if (id == null || id != store.watchClientId || base == null) return@call Handover.signIn(false, emptyMap())
            val ok = Net.api(base).renewSignIn()
            Handover.signIn(ok, if (ok) Handover.proxyCookies(WebCookies.header(base)) else emptyMap())
        }
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }
}
