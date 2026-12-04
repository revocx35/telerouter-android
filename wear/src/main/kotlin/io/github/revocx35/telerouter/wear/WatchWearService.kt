package io.github.revocx35.telerouter.wear

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import io.github.revocx35.telerouter.core.Handover

/**
 * The phone app hands over the watch's sign-in ([Handover.PATH_SETUP], answered "ok") or says the watch was removed
 * ([Handover.PATH_FORGET]). The Data Layer only delivers these from the paired phone's app with this package name
 * and signing key.
 */
class WatchWearService : WearableListenerService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path != Handover.PATH_SETUP) return null
        val setup = Handover.parseSetup(request) ?: return Tasks.forResult("invalid".toByteArray())
        watchApp.store.save(setup)
        main.post { watchApp.assistant.reset() }
        return Tasks.forResult("ok".toByteArray())
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != Handover.PATH_FORGET) return
        watchApp.store.forget()
        main.post { watchApp.assistant.reset() }
    }
}
