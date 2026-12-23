package io.github.revocx35.telerouter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.revocx35.telerouter.BuildConfig
import io.github.revocx35.telerouter.R
import io.github.revocx35.telerouter.core.CallContact

// ------------------------------------------------------------------------------------------------ first start
data class ConnectState(val address: String = "", val busy: Boolean = false, val error: String? = null)

/** First start: the address you open telerouter with in the browser. The sign-in itself happens on its own pages. */
@Composable
fun ConnectScreen(s: ConnectState, onAddress: (String) -> Unit, onContinue: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.size(24.dp))
        Text("telerouter", style = MaterialTheme.typography.headlineMedium)
        Text("Your telerouter on the phone: the whole dashboard, and Jarvis as your assistant instead of Google Assistant.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            s.address, onAddress, Modifier.fillMaxWidth(), label = { Text("telerouter's address") },
            placeholder = { Text("telerouter.example.com") }, singleLine = true, enabled = !s.busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onContinue() }),
        )
        Hint("The address you open telerouter with in the browser. Next you sign in as you do there: your login page " +
            "(e.g. Authentik) and telerouter's. This phone then adds itself as a speaker; no setup code needed.")
        if (s.error != null) Text(s.error, color = MaterialTheme.colorScheme.error)
        Button(onClick = onContinue, enabled = s.address.isNotBlank() && !s.busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (s.busy) "Checking…" else "Continue")
        }
    }
}

// ------------------------------------------------------------------------------------------------ this phone
/** The phone's own settings (the assistant): what telerouter's web UI can't set. */
data class PhoneState(
    val base: String = "",
    val device: String? = null,        // the speaker this phone is in telerouter, null until it added itself
    val justAdded: Boolean = false,
    val isAssistant: Boolean = false,
    val wakeWord: Boolean = false,
    val hasMic: Boolean = false,
    val spokenAnswers: Boolean = true,
    val deviceSpeech: Boolean = true,
    /** The phone has on-device speech recognition that can hear the app's microphone (Android 13+). */
    val deviceSpeechAvailable: Boolean = true,
    /** The recogniser's language pack for telerouter's language is installed. */
    val speechPackReady: Boolean = true,
    val wakeScreen: Boolean = true,
    val confirmSignOut: Boolean = false,
    /** A reachable watch with the telerouter watch app (its name), or null. */
    val watchFound: String? = null,
    /** The watch this phone added to telerouter, or null. */
    val watchAdded: String? = null,
    val watchBusy: Boolean = false,
    val watchMessage: String? = null,
    /** Who Jarvis may call from this phone's SIM. */
    val callContacts: List<CallContact> = emptyList(),
    val callsAllowed: Boolean = false,
    /** Being named (just picked, or tapped in the list). */
    val callEdit: CallContact? = null,
    val callMessage: String? = null,
)

class PhoneActions(
    val onBack: () -> Unit = {}, val onTalk: () -> Unit = {}, val onMakeAssistant: () -> Unit = {},
    val onWake: (Boolean) -> Unit = {}, val onMic: () -> Unit = {}, val onSpoken: (Boolean) -> Unit = {},
    val onDeviceSpeech: (Boolean) -> Unit = {},
    val onScreen: (Boolean) -> Unit = {}, val onSignOut: () -> Unit = {}, val onConfirmSignOut: (Boolean) -> Unit = {},
    val onChangeServer: () -> Unit = {},
    val onAllowCalls: () -> Unit = {}, val onAddContact: () -> Unit = {},
    val onEditContact: (CallContact?) -> Unit = {}, val onSaveContact: (CallContact) -> Unit = {},
    val onRemoveContact: (CallContact) -> Unit = {},
    val onWatchSetUp: () -> Unit = {}, val onWatchRemove: () -> Unit = {},
)

@Composable
fun PhoneScreen(s: PhoneState, a: PhoneActions) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = a.onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back to the dashboard") }
                Text("This phone", style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DeviceCard(s, a)
                AssistantCard(s, a)
                WakeCard(s, a)
                AnswersCard(s, a)
                CallsCard(s, a)
                WatchCard(s, a)
                AccountCard(s, a)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().widthIn(max = 720.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Toggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Hint(text) }
        Spacer(Modifier.size(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

private fun host(url: String) = url.removePrefix("https://")

@Composable
private fun DeviceCard(s: PhoneState, a: PhoneActions) = Section(if (s.justAdded) "Added to telerouter" else "Jarvis") {
    if (s.device == null) {
        Hint("This phone isn't a telerouter speaker yet. It adds itself once you are signed in to the dashboard.")
    } else {
        Hint((if (s.justAdded) "This phone is now the speaker “${s.device}” in telerouter. Set up the assistant below. " else
            "This phone is the speaker “${s.device}”. ") + "It connects to ${host(s.base)} only while you talk to Jarvis.")
        if (!s.hasMic) {
            Hint("telerouter needs the microphone to hear you.")
            OutlinedButton(onClick = a.onMic) { Text("Allow the microphone") }
        }
        Button(onClick = a.onTalk, modifier = Modifier.fillMaxWidth()) { Text("Talk to Jarvis") }
    }
}

@Composable
private fun AssistantCard(s: PhoneState, a: PhoneActions) = Section("Replace Google Assistant") {
    if (s.isAssistant) {
        Hint("telerouter is your digital assistant: hold the power or home button, or swipe up from a bottom corner, and Jarvis listens.")
    } else {
        Hint("Make telerouter the digital assistant app (Default apps → Digital assistant app → telerouter). Then the assistant button and gesture open Jarvis, also on the lock screen.")
        Button(onClick = a.onMakeAssistant) { Text("Open default apps") }
    }
}

@Composable
private fun WakeCard(s: PhoneState, a: PhoneActions) = Section("“Hey Jarvis”") {
    Toggle("Listen for “Hey Jarvis” all the time. The wake word is recognised on the phone (microWakeWord, as in Home Assistant's app), so nothing is sent until you say it; Android shows a notification while it listens.",
        s.wakeWord, a.onWake, enabled = s.isAssistant && s.device != null)
    if (!s.isAssistant) Hint("Make telerouter the digital assistant first: Android lets only the assistant listen in the background cheaply.")
    Toggle("Turn the screen on: “Hey Jarvis” lights the screen and shows the conversation, also over the lock screen (it stays locked).",
        s.wakeScreen, a.onScreen)
}

@Composable
private fun AnswersCard(s: PhoneState, a: PhoneActions) = Section("Speech") {
    Toggle("Speech on this phone: the phone's own on-device speech recognition hears you and its voice reads the answers, " +
        "so only the words go to telerouter. Much faster, and better with noise around. Off: telerouter's Whisper and Piper.",
        s.deviceSpeech && s.deviceSpeechAvailable, a.onDeviceSpeech, enabled = s.deviceSpeechAvailable)
    if (s.deviceSpeech && s.deviceSpeechAvailable && !s.speechPackReady) {
        Hint("Android is downloading the speech recognition language for the phone. Until it is there, telerouter's Whisper hears you.")
    }
    if (!s.deviceSpeechAvailable) {
        Hint("This phone has no on-device speech recognition the app can use (it needs Android 13 and a speech " +
            "recognition service that runs on the phone, e.g. Google's Speech Services), so telerouter's Whisper hears you.")
    }
    Toggle("Spoken answers: Jarvis reads its answers aloud" +
        (if (s.deviceSpeech && s.deviceSpeechAvailable) " in the phone's voice" else " in telerouter's voice") +
        ", at the media volume. Off: answers only appear as text.",
        s.spokenAnswers, a.onSpoken)
}

@Composable
private fun CallsCard(s: PhoneState, a: PhoneActions) = Section("Phone calls") {
    Hint("“Hey Jarvis, call dad” makes a normal call from this phone's SIM. Jarvis sees only the people you add here, only by " +
        "name (numbers stay on the phone), and only while you talk to it from this phone. It asks for your yes before it calls.")
    if (!s.callsAllowed) OutlinedButton(onClick = a.onAllowCalls) { Text("Allow phone calls") }
    for (c in s.callContacts) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.name)
            Hint(listOf(c.numberType, c.number).filter { it.isNotEmpty() }.joinToString(" · "))
        }
        TextButton(onClick = { a.onEditContact(c) }) { Text("Rename") }
        TextButton(onClick = { a.onRemoveContact(c) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
    }
    s.callMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (s.callEdit != null) NameForm(s.callEdit, a)
    else if (s.callContacts.size < CallContact.MAX) Button(onClick = a.onAddContact) { Text("Add a contact") }
}

/** What you call this person when you talk to Jarvis ("dad"), which is often not the name in the address book. */
@Composable
private fun NameForm(c: CallContact, a: PhoneActions) {
    var name by rememberSaveable(c.id) { mutableStateOf(c.name) }
    Hint("What do you call them when you talk to Jarvis, e.g. “dad”?")
    OutlinedTextField(name, { name = it.take(CallContact.MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(listOf(c.numberType, c.number).filter { it.isNotEmpty() }.joinToString(" · ")) })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { a.onSaveContact(c.copy(name = name)) }, enabled = CallContact.cleanName(name).isNotEmpty()) { Text("Save") }
        TextButton(onClick = { a.onEditContact(null) }) { Text("Cancel") }
    }
}

@Composable
private fun WatchCard(s: PhoneState, a: PhoneActions) = Section("Watch") {
    when {
        s.watchAdded != null -> Hint("“${s.watchAdded}” talks to Jarvis on its own. The phone keeps its sign-in at " +
            "${host(s.base)} fresh while the watch is connected to the phone." +
            if (s.watchFound == null) " The watch isn't connected right now." else "")
        s.watchFound != null -> Hint("Found “${s.watchFound}” with the telerouter watch app. Set it up: the phone adds it to telerouter " +
            "as a speaker of its own and hands it the sign-in (the watch has no browser to sign in with).")
        else -> Hint("Install telerouter on your Galaxy Watch (Wear OS) and open it once; it shows up here to set up.")
    }
    s.watchMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.watchFound != null) Button(onClick = a.onWatchSetUp, enabled = !s.watchBusy && s.device != null) {
            Text(if (s.watchBusy) "Setting up…" else if (s.watchAdded != null) "Set up again" else "Set up the watch")
        }
        if (s.watchAdded != null) TextButton(onClick = a.onWatchRemove, enabled = !s.watchBusy) {
            Text("Remove", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AccountCard(s: PhoneState, a: PhoneActions) = Section("Account") {
    Hint("Signed in at ${host(s.base)}. Signing out removes this phone (and its watch) from telerouter's speakers and forgets the sign-in on the phone.")
    if (s.confirmSignOut) {
        Hint("Sign out and remove this phone from telerouter?")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = a.onSignOut) { Text("Sign out") }
            OutlinedButton(onClick = { a.onConfirmSignOut(false) }) { Text("Cancel") }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { a.onConfirmSignOut(true) }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = a.onChangeServer) { Text("Use another address") }
        }
    }
    Hint("telerouter for Android ${BuildConfig.VERSION_NAME}. Wake word engine and the “Hey Jarvis” model from Home Assistant's companion app and microWakeWord (Apache-2.0).")
}

// ------------------------------------------------------------------------------------------------ dashboard errors
/** Shown over the dashboard when telerouter's address doesn't load. */
@Composable
fun DashboardError(message: String, onRetry: () -> Unit, onPhone: () -> Unit, onChangeServer: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.size(24.dp))
            Text("Can't open telerouter", style = MaterialTheme.typography.titleLarge)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
            OutlinedButton(onClick = onPhone, modifier = Modifier.fillMaxWidth()) { Text("This phone") }
            TextButton(onClick = onChangeServer) { Text("Use another address") }
        }
    }
}
