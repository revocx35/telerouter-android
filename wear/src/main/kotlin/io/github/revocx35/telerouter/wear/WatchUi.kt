package io.github.revocx35.telerouter.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import io.github.revocx35.telerouter.assist.Message
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.assist.UiState

fun phaseText(p: Phase): String = when (p) {
    Phase.CONNECTING -> "Connecting…"
    Phase.LISTENING -> "Listening…"
    Phase.THINKING -> "Thinking…"
    Phase.SPEAKING -> "Answering"
    Phase.CALL -> "In a call"
    Phase.IDLE -> "Tap to ask again"
    Phase.ERROR -> "Couldn't reach telerouter"
    Phase.ENDED -> "Tap to ask Jarvis"
}

class WatchActions(
    val onTalk: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onSpoken: (Boolean) -> Unit = {},
    val onMic: () -> Unit = {},
)

/** The watch's one screen: the conversation (or how to set the watch up) with the talk/stop button at the bottom edge. */
@Composable
fun WatchScreen(device: String?, state: UiState, hasMic: Boolean, spoken: Boolean, version: String, a: WatchActions) {
    MaterialTheme {
        AppScaffold {
            val list = rememberScalingLazyListState()
            if (device == null) SetUp(list, version) else Talk(list, state, hasMic, spoken, version, a)
        }
    }
}

@Composable
private fun SetUp(list: ScalingLazyListState, version: String) {
    ScreenScaffold(scrollState = list) { padding ->
        ScalingLazyColumn(state = list, contentPadding = padding, modifier = Modifier.fillMaxWidth()) {
            item { ListHeader { Text("telerouter") } }
            item {
                Text("Set this watch up on your phone: telerouter app → This phone → Watch → Set up the watch.",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Text("The phone adds the watch to telerouter and hands it the sign-in.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { Text(version, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Talk(list: ScalingLazyListState, s: UiState, hasMic: Boolean, spoken: Boolean, version: String, a: WatchActions) {
    val busy = s.phase in listOf(Phase.CONNECTING, Phase.LISTENING, Phase.THINKING, Phase.SPEAKING, Phase.CALL)
    val messages = s.messages.takeLast(MAX_SHOWN)
    LaunchedEffect(messages.size, s.phase) {
        // the newest message sits just above the button (index: header + messages)
        if (messages.isNotEmpty()) list.animateScrollToItem(messages.size)
    }
    ScreenScaffold(
        scrollState = list,
        edgeButton = {
            EdgeButton(onClick = if (!hasMic) a.onMic else if (busy) a.onStop else a.onTalk, buttonSize = EdgeButtonSize.Medium) {
                if (busy) Text(if (s.phase == Phase.CALL) "Hang up" else "Stop")
                else Icon(painterResource(R.drawable.ic_mic), contentDescription = "Talk to Jarvis", modifier = Modifier.size(28.dp))
            }
        },
    ) { padding ->
        ScalingLazyColumn(state = list, contentPadding = padding, modifier = Modifier.fillMaxWidth()) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (s.phase == Phase.CONNECTING || s.phase == Phase.THINKING) CircularProgressIndicator(Modifier.size(20.dp))
                    Text(if (!hasMic) "telerouter needs the microphone" else phaseText(s.phase),
                        style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                        color = if (s.phase == Phase.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
            items(messages) { m -> Bubble(m) }
            s.error?.let { e ->
                item {
                    Text(e, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!busy) {
                item {
                    SwitchButton(checked = spoken, onCheckedChange = a.onSpoken, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Spoken answers") })
                }
                item { Text(version, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun Bubble(m: Message) {
    Text(
        m.text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        textAlign = if (m.fromUser) TextAlign.End else TextAlign.Start,
        style = MaterialTheme.typography.bodyMedium,
        color = if (m.fromUser) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

/** A watch shows the last few turns; the full history is in telerouter's web UI. */
private const val MAX_SHOWN = 8
