package io.github.revocx35.telerouter.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.os.SystemClock
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Brush
import io.github.revocx35.telerouter.assist.Prompt
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.revocx35.telerouter.R
import io.github.revocx35.telerouter.assist.Message
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.assist.UiState

fun phaseText(p: Phase): String = when (p) {
    Phase.CONNECTING -> "Connecting…"
    Phase.LISTENING -> "Listening…"
    Phase.THINKING -> "Thinking…"
    Phase.SPEAKING -> "Answering"
    Phase.CALL -> "In a call"
    Phase.IDLE -> "Tap the mic to ask again"
    Phase.ERROR -> "Couldn't reach telerouter"
    Phase.ENDED -> "Tap the mic to ask"
}

/** The conversation as a bottom sheet over whatever is on screen. */
@Composable
fun AssistSheet(state: UiState, name: String, onMic: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit, extra: String? = null,
                onOpenApp: () -> Unit = {}, locked: Boolean = false, onUnlock: () -> Unit = {},
                onAnswer: (Prompt, Boolean) -> Unit = { _, _ -> }) {
    val colors = MaterialTheme.colorScheme
    val prompt = state.prompts.firstOrNull { it.id !in state.answered } ?: state.prompts.firstOrNull()
    val working = state.activity.isNotEmpty()
    val status = when {
        prompt != null && prompt.id in state.answered -> "Waiting for confirmation…"
        prompt != null -> "Approval requested"
        working && state.phase in listOf(Phase.THINKING, Phase.IDLE) -> "Working…"
        else -> phaseText(state.phase)
    }
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Hide Jarvis", onClick = onDismiss))
        Surface(
            Modifier.widthIn(max = 640.dp).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Signal(state.phase, working)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleLarge)
                        Text(status, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    TextButton(onClick = onStop) {
                        Text(if (state.phase in listOf(Phase.SPEAKING, Phase.THINKING, Phase.LISTENING) || working) "Stop" else "Close")
                    }
                }
                Spacer(Modifier.size(12.dp))
                if (prompt != null) key(prompt) {
                    Approval(prompt, prompt.id in state.answered, locked, onUnlock, onAnswer, Modifier.weight(1f, fill = false))
                } else {
                    Column(Modifier.weight(1f, fill = false)) {
                        Messages(state.messages, state.partial, Modifier.weight(1f, fill = false))
                        if (working && !locked) {
                            Column(Modifier.fillMaxWidth().heightIn(max = 156.dp).verticalScroll(rememberScrollState())
                                .padding(top = 10.dp).clip(RoundedCornerShape(18.dp)).background(colors.surfaceVariant)
                                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.activity.values.forEach {
                                    Text(it.label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                    if (it.text.isNotBlank()) Text(it.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    state.error?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp))
                        if (state.needsApp) TextButton(onClick = onOpenApp) { Text("Open telerouter") }
                    }
                    if (extra != null) {
                        Text(extra, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp))
                    }
                    if (!working && state.phase in listOf(Phase.ERROR, Phase.IDLE, Phase.ENDED, Phase.SPEAKING)) {
                        Spacer(Modifier.size(12.dp))
                        MicButton(onMic, Modifier.align(Alignment.CenterHorizontally))
                    }
                }
            }
        }
    }
}

@Composable
private fun Messages(messages: List<Message>, partial: String?, modifier: Modifier) {
    val list = rememberLazyListState()
    // what the phone's recogniser understands so far, as the person speaks (a lighter bubble)
    val shown = if (partial != null) messages + Message(true, partial) else messages
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) list.animateScrollToItem(shown.size - 1) }
    LazyColumn(modifier.fillMaxWidth().heightIn(max = 320.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(shown) { m ->
            val live = partial != null && m === shown.last()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                Text(
                    m.text,
                    modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (live) MaterialTheme.colorScheme.primaryContainer
                            else if (m.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = if (live) MaterialTheme.colorScheme.onPrimaryContainer
                        else if (m.fromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun Approval(prompt: Prompt, sent: Boolean, locked: Boolean, unlock: () -> Unit,
                     answer: (Prompt, Boolean) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val seconds by produceState(0L, prompt) {
        do {
            value = ((prompt.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999) / 1000
            delay(1000)
        } while (value > 0)
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.primaryContainer)
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text((if (prompt.agent) "Agent request" else "Call request") + "  ·  ${seconds}s left",
            style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
        when {
            sent -> Text("Answer sent", color = colors.onPrimaryContainer)
            locked -> Button(onClick = unlock, modifier = Modifier.fillMaxWidth()) { Text("Unlock to review") }
            else -> {
                Text(prompt.question, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ answer(prompt, false) }, Modifier.weight(1f), enabled = seconds > 0) { Text("No", color = colors.onPrimaryContainer) }
                    Button({ answer(prompt, true) }, Modifier.weight(1f), enabled = seconds > 0) { Text("Yes") }
                }
            }
        }
    }
}

@Composable
private fun Signal(phase: Phase, working: Boolean) {
    val colors = MaterialTheme.colorScheme
    val active = working || phase in listOf(Phase.CONNECTING, Phase.LISTENING, Phase.SPEAKING, Phase.THINKING)
    val accent = if (phase == Phase.ERROR) colors.error else colors.primary
    Row(Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(listOf(accent, accent.copy(alpha = .72f)))),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        listOf(10, 20, 30, 18, 12).forEachIndexed { i, height ->
            val scale = if (active) {
                val wave = rememberInfiniteTransition(label = "voice")
                val level by wave.animateFloat(.55f, 1.12f, infiniteRepeatable(tween(340 + i * 70), RepeatMode.Reverse), label = "bar")
                level
            } else .75f
            Box(Modifier.size(4.dp, (height * scale).dp).clip(CircleShape).background(colors.onPrimary))
        }
    }
}

@Composable
private fun MicButton(onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.size(60.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick).semantics { contentDescription = "Talk to Jarvis" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_mic), contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(32.dp))
    }
}
