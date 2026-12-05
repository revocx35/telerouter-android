package io.github.revocx35.telerouter.wear

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.revocx35.telerouter.assist.Message
import io.github.revocx35.telerouter.assist.Phase
import io.github.revocx35.telerouter.assist.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Galaxy Watch7 44 mm: 480 px round at ~2.1x. Screenshots go to build/outputs/roborazzi (record with -Proborazzi.test.record=true). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w225dp-h225dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class WatchScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(device: String?, s: UiState, hasMic: Boolean = true, a: WatchActions = WatchActions(), wake: Boolean = false) =
        rule.setContent { WatchScreen(device, s, hasMic, true, "telerouter for Wear OS test", a, wake) }

    @Test fun notSetUpSaysHowToFromThePhone() {
        show(null, UiState())
        rule.onNodeWithText("Set up the watch", substring = true).assertExists()
        rule.onRoot().captureRoboImage("build/screenshots/watch_setup.png")
    }

    @Test fun readyShowsTheMicButton() {
        var talks = 0
        show("Galaxy Watch7", UiState(), a = WatchActions(onTalk = { talks++ }))
        rule.onNodeWithText("Tap to ask Jarvis").assertExists()
        rule.onNodeWithContentDescription("Talk to Jarvis").performClick()
        assertEquals(1, talks)
        rule.onRoot().captureRoboImage("build/screenshots/watch_ready.png")
    }

    @Test fun answerWithStopWhileSpeaking() {
        var stops = 0
        show("Galaxy Watch7", UiState(Phase.SPEAKING, listOf(Message(true, "What's the weather tomorrow?"),
            Message(false, "Tomorrow: sunny, 14 degrees, light wind from the north."))), a = WatchActions(onStop = { stops++ }))
        rule.onNodeWithText("Answering").assertExists()
        rule.onNodeWithText("Stop").performClick()
        assertEquals(1, stops)
        rule.onRoot().captureRoboImage("build/screenshots/watch_answer.png")
    }

    @Test fun errorTellsWhatToDo() {
        show("Galaxy Watch7", UiState(Phase.ERROR, error = "Sign in again in the telerouter app on your phone.", needsApp = true))
        rule.onNodeWithText("Sign in again", substring = true).assertExists()
        rule.onRoot().captureRoboImage("build/screenshots/watch_error.png")
    }

    @Test fun noMicAsksForIt() {
        var asks = 0
        show("Galaxy Watch7", UiState(), hasMic = false, a = WatchActions(onMic = { asks++ }))
        rule.onNodeWithText("telerouter needs the microphone").assertExists()
        rule.onNodeWithContentDescription("Talk to Jarvis").performClick()
        assertEquals(1, asks)
    }

    @Test fun heyJarvisSwitch() {
        val turned = mutableListOf<Boolean>()
        show("Galaxy Watch7", UiState(), a = WatchActions(onWakeWord = { turned += it }))
        rule.onNodeWithText("Screen on only").performScrollTo().assertExists()
        rule.onNodeWithText("Hey Jarvis").performClick()
        assertEquals(listOf(true), turned)
        rule.onRoot().captureRoboImage("build/screenshots/watch_wake_switch.png")
    }

    @Test fun heyJarvisHiddenWhileBusy() {
        show("Galaxy Watch7", UiState(Phase.LISTENING), wake = true)
        rule.onNodeWithText("Hey Jarvis").assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onRoot() = onNode(androidx.compose.ui.test.isRoot())
}
