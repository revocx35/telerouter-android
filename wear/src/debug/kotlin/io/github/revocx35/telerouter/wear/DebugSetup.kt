package io.github.revocx35.telerouter.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.revocx35.telerouter.core.Handover

/**
 * Debug builds only: set the watch up without a paired phone, for emulator tests against a local telerouter:
 * `adb shell am broadcast -a io.github.revocx35.telerouter.wear.DEBUG_SETUP -n <pkg>/io.github.revocx35.telerouter.wear.DebugSetup
 *   --es setup '<Handover.setup JSON>'`. Only the shell can send it (android.permission.DUMP).
 */
class DebugSetup : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val raw = intent.getStringExtra("setup")
        val app = context.watchApp
        if (raw == "forget") { app.store.forget(); app.assistant.reset(); return }
        val s = raw?.let { Handover.parseSetup(it.toByteArray()) } ?: return
        app.store.save(s)
        app.assistant.reset()
    }
}
