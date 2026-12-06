package io.github.revocx35.telerouter.wear

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.wake.WakeWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * "Hey Jarvis" on the watch, only while the screen is on (like "Hi Bixby": Samsung's wake word chip is off with
 * the screen off too, and only Samsung's and Google's own models run on it). A microphone foreground service:
 * Android only lets an app record in the background that way, and only if it was started while the app was open,
 * so [MainActivity] starts it. While the screen is off (or dimmed to ambient) the microphone is closed and the
 * service only waits for the screen to come on, with the detector warmed up. The detector runs on the watch; nothing is sent until it fires.
 */
class WakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wake: WakeWord? = null
    private var screenOn = false
    private var receiver: BroadcastReceiver? = null
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            foreground()
            inForeground = true
        } catch (e: Exception) {            // not started from the open app (e.g. restarted by the system): give up
            Log.w(TAG, "can't listen in the background: ${e.javaClass.simpleName}")
            stopSelf(); return
        }
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                screenOn = i.action == Intent.ACTION_SCREEN_ON
                apply()
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        val app = watchApp
        @OptIn(ExperimentalCoroutinesApi::class)
        val busy = app.assistant.current.flatMapLatest { it?.state ?: MutableStateFlow(null) }
            .map { it?.phase in BUSY }
        scope.launch {
            // the watch was removed or set up again: stop or keep going; a conversation using the mic: don't trigger
            combine(app.store.device, busy) { device, b -> device to b }.collect { (_, b) ->
                wake?.paused = b
                apply()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            watchApp.store.wakeWord = false
            stopSelf()
        } else if (BuildConfig.DEBUG && intent?.action == ACTION_TEST) {
            // emulator check (silent mic): after adb's own right to open activities from the background has run out
            android.os.Handler(mainLooper).postDelayed(::onWake, 15_000)
        } else {
            apply()
        }
        return START_NOT_STICKY             // a restart from the background couldn't record anyway
    }

    override fun onDestroy() {
        scope.cancel()
        receiver?.let { r -> receiver = null; try { unregisterReceiver(r) } catch (_: IllegalArgumentException) {} }
        stopWake()
        super.onDestroy()
    }

    /** Listen while it is on, set up, allowed and the screen is on; stop the service when it is turned off. */
    private fun apply() {
        val app = watchApp
        if (!inForeground || !app.store.wakeWord || app.store.device.value == null || !app.assistant.hasMic) {
            stopWake(); stopSelf(); return
        }
        if (screenOn) startWake() else wake?.takeIf { it.running }?.rest()
    }

    private fun startWake() {
        if (wake?.running == true) return
        val fresh = wake == null
        val w = wake ?: WakeWord(this, ::onWake)
        try {
            w.start()
            if (fresh) w.warmUp()
        } catch (e: Exception) {
            Log.e(TAG, "wake word could not start", e)
            return
        }
        w.paused = watchApp.assistant.current.value?.state?.value?.phase in BUSY
        wake = w
    }

    private fun stopWake() {
        wake?.stop()
        wake = null
    }

    /** Runs on the mic thread. The conversation starts on the same microphone at once, then the app shows it. */
    private fun onWake() {
        ContextCompat.getMainExecutor(this).execute {
            if (!watchApp.assistant.begin()) return@execute
            buzz()
            show()
        }
    }

    /**
     * Bring the app up. Android silently ignores a background service's startActivity unless the app may "appear on
     * top" (SYSTEM_ALERT_WINDOW, the owner's choice; nothing is drawn over other apps). Without it a notification
     * opens the app with a tap (a full-screen intent doesn't open anything while the screen is on), and the
     * conversation goes on by voice either way.
     */
    @SuppressLint("WearRecents")    // a service can only start an activity in a new task (MainActivity is singleTask)
    private fun show() {
        if (MainActivity.visible) return
        val app = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_WAKE, true)
        if (Settings.canDrawOverlays(this)) {
            startActivity(app); return
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(SHOW_CHANNEL, getString(R.string.show_channel), NotificationManager.IMPORTANCE_HIGH)
            .apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 2, app, PendingIntent.FLAG_IMMUTABLE)
        nm.notify(SHOW_ID, Notification.Builder(this, SHOW_CHANNEL)
            .setContentTitle(getString(R.string.show_title))
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(20_000)
            .build())
    }

    private fun buzz() {
        getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
            ?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.wake_channel), NotificationManager.IMPORTANCE_LOW)
            .apply { description = getString(R.string.wake_channel_description); setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.wake_title))
            .setContentText(getString(R.string.wake_text))
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, getString(R.string.wake_stop), stop).build())
            .build()
        startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    }

    companion object {
        private const val TAG = "telerouter.wake"
        private const val CHANNEL = "wake_word"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "io.github.revocx35.telerouter.wear.STOP_WAKE_WORD"
        private const val ACTION_TEST = "io.github.revocx35.telerouter.wear.TEST_WAKE"
        private const val SHOW_CHANNEL = "wake_show"
        const val SHOW_ID = 3
        private val BUSY = setOf(Phase.CONNECTING, Phase.LISTENING, Phase.THINKING, Phase.SPEAKING, Phase.CALL)

        /** From the open app only (Android refuses a microphone service started from the background). */
        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, WakeService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "can't start listening: ${e.javaClass.simpleName}")
            }
        }

        fun stop(c: Context) = c.stopService(Intent(c, WakeService::class.java))
    }
}

/**
 * After a restart Android doesn't let the watch start listening by itself: a quiet notification asks to open the
 * app once, which turns "Hey Jarvis" back on.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = c.watchApp
        if (!app.store.wakeWord || app.store.device.value == null) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(REMIND_CHANNEL, c.getString(R.string.wake_channel),
            NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(REMIND_ID, Notification.Builder(c, REMIND_CHANNEL)
            .setContentTitle(c.getString(R.string.wake_after_boot_title))
            .setContentText(c.getString(R.string.wake_after_boot_text))
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    companion object {
        private const val REMIND_CHANNEL = "wake_word_reminder"
        const val REMIND_ID = 2
    }
}
