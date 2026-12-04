package io.github.revocx35.telerouter.wear

import android.Manifest
import android.content.Intent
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
 */
class MainActivity : ComponentActivity() {
    private var hasMic by mutableStateOf(false)
    private var spoken by mutableStateOf(true)

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMic = granted
        if (granted) watchApp.assistant.begin()
    }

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
            ))
        }
        if (savedInstanceState == null) talk()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        talk()
    }

    override fun onResume() {
        super.onResume()
        hasMic = watchApp.assistant.hasMic
        spoken = watchApp.store.spokenAnswers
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
}
