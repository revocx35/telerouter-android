package io.github.revocx35.telerouter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.revocx35.telerouter.assist.Message
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.assist.UiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every native screen renders (light and dark, phone width); screenshots land in app/build/screenshots/.
 *  The dashboard itself is telerouter's web UI (tested in telerouter). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val base = "https://telerouter.example.org"

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            TelerouterTheme(dark = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun firstStart() = shot("connect") { ConnectScreen(ConnectState("telerouter.example.org"), {}, {}) }

    @Test fun firstStartError() {
        shot("connect-error", dark = true) {
            ConnectScreen(ConnectState("telerouter.example.org", error = "The certificate of telerouter.example.org isn't trusted. The app needs an address with a public certificate, e.g. telerouter behind a reverse proxy."), {}, {})
        }
        compose.onNode(hasText("Continue") and hasClickAction()).assertExists()
    }

    @Test fun justAdded() = shot("phone-added") {
        PhoneScreen(PhoneState(base, device = "Zfold7", justAdded = true, hasMic = true), PhoneActions())
    }

    @Test fun assistantAndWakeWord() = shot("phone", dark = true) {
        PhoneScreen(PhoneState(base, device = "Zfold7", isAssistant = true, wakeWord = true, hasMic = true, spokenAnswers = false), PhoneActions())
    }

    @Test fun notAddedYet() = shot("phone-not-added") { PhoneScreen(PhoneState(base), PhoneActions()) }

    @Test fun phoneScreenButtonsWork() {
        var talked = false
        var spoken: Boolean? = null
        compose.setContent {
            TelerouterTheme {
                PhoneScreen(PhoneState(base, device = "Zfold7", isAssistant = true, hasMic = true),
                    PhoneActions(onTalk = { talked = true }, onSpoken = { spoken = it }))
            }
        }
        compose.onNodeWithText("Talk to Jarvis").performClick()
        assertTrue(talked)
        compose.onNodeWithText("Spoken answers", substring = true).assertExists()
        compose.onNodeWithText("Speech on this phone", substring = true).assertExists()
        compose.onNodeWithText("in the phone's voice", substring = true).assertExists()
        compose.onNode(hasText("Sign out") and hasClickAction()).assertExists()
        assertEquals(null, spoken)
    }

    @Test fun watchFoundCanBeSetUp() {
        var setUp = 0
        compose.setContent {
            TelerouterTheme {
                PhoneScreen(PhoneState(base, device = "Zfold7", hasMic = true, watchFound = "Galaxy Watch7 (4F2A)"),
                    PhoneActions(onWatchSetUp = { setUp++ }))
            }
        }
        compose.onNodeWithText("Set up the watch").performScrollTo().performClick()
        assertEquals(1, setUp)
        compose.onRoot().captureRoboImage("build/screenshots/phone-watch-found.png")
    }

    @Test fun watchAdded() {
        var removed = 0
        compose.setContent {
            TelerouterTheme {
                PhoneScreen(PhoneState(base, device = "Zfold7", hasMic = true, isAssistant = true,
                    watchFound = "Galaxy Watch7 (4F2A)", watchAdded = "Galaxy Watch7 (4F2A)"), PhoneActions(onWatchRemove = { removed++ }))
            }
        }
        compose.onNodeWithText("Set up again").performScrollTo().assertExists()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(1, removed)
        compose.onRoot().captureRoboImage("build/screenshots/phone-watch-added.png")
    }

    private val dad = io.github.revocx35.telerouter.core.CallContact("p1", "Dad", "mobile", "+1 555 0100")

    @Test fun phoneCalls() {
        val did = mutableListOf<String>()
        compose.setContent {
            TelerouterTheme(dark = true) {
                PhoneScreen(PhoneState(base, device = "Zfold7", hasMic = true, isAssistant = true,
                    callContacts = listOf(dad, dad.copy(id = "p2", name = "A friend with a rather long name", numberType = "home"))),
                    PhoneActions(onAllowCalls = { did += "allow" }, onAddContact = { did += "add" }, onRemoveContact = { did += it.id }))
            }
        }
        compose.onNodeWithText("Add a contact").performScrollTo().performClick()
        compose.onNodeWithText("Allow phone calls").performClick()
        compose.onAllNodesWithText("Remove")[0].performClick()
        assertEquals(listOf("add", "allow", "p1"), did)
        compose.onRoot().captureRoboImage("build/screenshots/phone-calls.png")
    }

    @Test fun namingAPickedContact() {
        var saved: String? = null
        compose.setContent {
            TelerouterTheme {
                PhoneScreen(PhoneState(base, device = "Zfold7", callsAllowed = true, callEdit = dad), PhoneActions(onSaveContact = { saved = it.name }))
            }
        }
        compose.onNodeWithText("Save").performScrollTo()
        compose.onRoot().captureRoboImage("build/screenshots/phone-calls-name.png")
        compose.onNodeWithText("Save").performClick()
        assertEquals("Dad", saved)
    }

    @Test fun dashboardDown() = shot("dashboard-error") {
        DashboardError("telerouter is not answering (HTTP 502 from the proxy in front of it).", {}, {}, {})
    }

    private fun sheet(name: String, st: UiState, dark: Boolean = false) = shot(name, dark) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000))) { AssistSheet(st, "Jarvis", {}, {}, {}) }
    }

    @Test fun sheetListening() = sheet("sheet-listening", UiState(Phase.LISTENING))

    @Test fun sheetHearsAsYouSpeak() {
        sheet("sheet-partial", UiState(Phase.LISTENING, partial = "Turn on the kitchen"))
        compose.onNodeWithText("Turn on the kitchen").assertExists()
    }

    @Test fun noOnDeviceRecognitionSaysSo() {
        shot("phone-no-device-speech") {
            PhoneScreen(PhoneState(base, device = "Zfold7", isAssistant = true, hasMic = true, deviceSpeechAvailable = false), PhoneActions())
        }
        compose.onNodeWithText("no on-device speech recognition", substring = true).assertExists()
        compose.onNodeWithText("in telerouter's voice", substring = true).assertExists()
    }

    @Test fun sheetAnswer() = sheet("sheet-answer", UiState(Phase.SPEAKING, listOf(
        Message(true, "Set Odam to 23 degrees."), Message(false, "Done, Odam is set to 23 degrees."),
    )), dark = true)

    @Test fun sheetSignInAgain() {
        sheet("sheet-sign-in", UiState(Phase.ERROR, error = "Sign in to telerouter again: open the telerouter app.", needsApp = true))
        compose.onNodeWithText("Open telerouter").assertExists()
    }

    @Test fun sheetActivity() {
        val activity = io.github.revocx35.telerouter.core.Protocol.Event.Activity("1", "Calendar", "Checking availability…", false)
        sheet("sheet-activity", UiState(Phase.THINKING, listOf(Message(true, "When am I free?")), activity = mapOf("1" to activity)), true)
        compose.onNodeWithText(activity.text).assertExists()
    }

    @Test fun sheetApproval() {
        val prompt = io.github.revocx35.telerouter.assist.Prompt("1", "Move the meeting to Friday?", true,
            android.os.SystemClock.elapsedRealtime() + 30000)
        val answers = mutableListOf<Boolean>()
        shot("sheet-approval") {
            AssistSheet(UiState(Phase.IDLE, prompts = listOf(prompt)), "Jarvis", {}, {}, {},
                onAnswer = { _, yes -> answers += yes })
        }
        assertTrue(answers.isEmpty())
        compose.onNodeWithText("Yes").performClick()
        assertEquals(listOf(true), answers)
    }

    @Test fun sheetLocked() {
        val prompt = io.github.revocx35.telerouter.assist.Prompt("1", "Call Alex?", false,
            android.os.SystemClock.elapsedRealtime() + 30000)
        shot("sheet-locked", true) {
            AssistSheet(UiState(Phase.IDLE, prompts = listOf(prompt)), "Jarvis", {}, {}, {}, locked = true)
        }
        compose.onNodeWithText(prompt.question).assertDoesNotExist()
        compose.onNodeWithText("Yes").assertDoesNotExist()
        compose.onNodeWithText("No").assertDoesNotExist()
        compose.onNodeWithText("Unlock to review").assertExists()
    }
}
