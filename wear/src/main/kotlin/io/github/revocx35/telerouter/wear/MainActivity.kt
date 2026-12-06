package io.github.revocx35.telerouter.wear

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.assist.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Opening the app (launcher, the Jarvis tile, the Home key's double press, an assist gesture) starts listening at
 * once, like an assistant. The screen stays on while the conversation is going; swiping the app away ends it.
 * "Hey Jarvis" ([WakeService]) can only be started from here: Android doesn't let a background app start recording.
 */
class MainActivity : ComponentActivity() {
    private var hasMic by mutableStateOf(false)
    private var spoken by mutableStateOf(true)
    private var wakeWord by mutableStateOf(false)
    private var wakeAfterMic = false

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMic = granted
        if (granted && wakeAfterMic) turnWakeWord(true)
        else if (granted) watchApp.assistant.begin()
        wakeAfterMic = false
    }

    /** For opening the app on "Hey Jarvis" and the listening notification's "Turn off"; listening works without it. */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val assistant = watchApp.assistant
        val state = assistant.current.flatMapLatest { it?.state ?: MutableStateFlow(UiState()) }
        lifecycleScope.launch {
            state.collect { st ->
                val on = st.phase != Phase.ENDED
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        setContent {
            val device by watchApp.store.device.collectAsState()
            val st by state.collectAsState(UiState())
            WatchScreen(device, st, hasMic, spoken, "telerouter for Wear OS ${BuildConfig.VERSION_NAME}", WatchActions(
                onTalk = ::talk,
                onStop = { assistant.current.value?.stop() },
                onSpoken = { watchApp.store.spokenAnswers = it; spoken = it },
                onMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                onWakeWord = ::turnWakeWord,
            ), wakeWord)
        }
        if (savedInstanceState == null && !intent.getBooleanExtra(EXTRA_WAKE, false)) talk()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!intent.getBooleanExtra(EXTRA_WAKE, false)) talk()     // "Hey Jarvis" already started listening
    }

    override fun onStart() {
        super.onStart()
        visible = true
        getSystemService(NotificationManager::class.java).cancel(WakeService.SHOW_ID)
    }

    override fun onStop() {
        visible = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        hasMic = watchApp.assistant.hasMic
        spoken = watchApp.store.spokenAnswers
        wakeWord = watchApp.store.wakeWord
        // (re)start listening for "Hey Jarvis": after a restart, or if Android stopped the service
        if (wakeWord) WakeService.start(this)
    }

    private fun turnWakeWord(on: Boolean) {
        if (on && !watchApp.assistant.hasMic) {
            wakeAfterMic = true
            askMic.launch(Manifest.permission.RECORD_AUDIO); return
        }
        watchApp.store.wakeWord = on
        wakeWord = on
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            WakeService.start(this)
        } else {
            WakeService.stop(this)
        }
    }

    override fun onDestroy() {
        if (isFinishing) watchApp.assistant.current.value?.end()
        super.onDestroy()
    }

    private fun talk() {
        if (watchApp.store.device.value == null) return
        if (!watchApp.assistant.hasMic) {
            askMic.launch(Manifest.permission.RECORD_AUDIO); return
        }
        watchApp.assistant.begin()
    }

    companion object {
        /** Opened by "Hey Jarvis": the conversation is already listening. */
        const val EXTRA_WAKE = "io.github.revocx35.telerouter.wear.WAKE"
        @Volatile var visible = false
            private set
    }
}
