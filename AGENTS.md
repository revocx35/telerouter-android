# AGENTS.md: notes for AI coding agents

telerouter for Android: telerouter's web UI as the phone's dashboard (WebView) and the phone as a telerouter speaker
and digital assistant ("Hey Jarvis" on the device), plus a Wear OS watch app (`wear/`, Galaxy Watch) that talks to
Jarvis from the wrist and gets its sign-in from the phone.

## Layout

| Module | What |
|---|---|
| `core/` (JVM) | protocol, connection, API, `Handover` (phone ↔ watch messages, `HostCookies`), **and `assist/Conversation`** (shared by phone and watch, JVM-tested) |
| `audio/` (Android lib) | `Mic`, `MicIn` (20 ms frames), `Player`, `Chime`, `wake/WakeWord` + the "Hey Jarvis" model (`assets/wakeword`): shared by phone and watch |
| `microwakeword/` | the wake word engine (C++/JNI), used through `audio/`'s `WakeWord` |
| `app/` | the phone app (WebView dashboard, assistant, wake word, `data/WatchLink` + `PhoneWearService`) |
| `wear/` | the watch app (`WatchAssistant`, `WatchStore`, `WatchWearService`, `WakeService` + `BootReceiver`, `TalkTile`, `WatchUi`; debug-only `DebugSetup`) |
Read [ARCHITECTURE.md](ARCHITECTURE.md) first, and telerouter's ARCHITECTURE.md §3 for the speaker protocol
(github.com/revocx35/telerouter). [CLAUDE.md](CLAUDE.md) holds the same rules for Claude sessions.

## Commands

```bash
./gradlew :core:test :app:testDebugUnitTest :wear:testDebugUnitTest :app:lintDebug :wear:lintDebug :app:assembleDebug :wear:assembleDebug   # JDK 21, SDK 37, NDK 27.2.12479018, CMake 3.22.1
./gradlew :app:testDebugUnitTest :wear:testDebugUnitTest -Proborazzi.test.record=true   # screenshots -> app|wear/build/screenshots/
./gradlew :app:connectedDebugAndroidTest                                          # wake word engine + on-device speech on an emulator (x86_64 lib is built)
TR_IT_URL=... TR_IT_USER=... TR_IT_PASSWORD=... TR_IT_WAV=... ./gradlew :core:test --tests '*LiveServerTest*'   # real telerouter (README)
```
Releases are signed by hand (key outside the repo, never in CI): bump `versionCode`/`versionName`, build
`:app:assembleRelease` with `keystore.properties`, then `gh release create vX.Y.Z <apk>`.
The watch app is released **separately** as `wear-vX.Y.Z` with `--latest=false`, signed with the **same key**
(`:wear:assembleRelease`): the self-hosted F-Droid repo serves every APK of the *latest* release, and the watch APK
has the phone's package name, so it must never be in a phone release. Install it on the watch with
`adb pair`/`adb connect` (Wi-Fi debugging on the watch) and `adb install`.

## Conventions

- Protocol changes go into `core/Protocol.kt` together with telerouter's `voice/client_conn.py` docstring.
  The sheet-open frame (`assistant{open}`, 0.2.2) is sent from `Connection` itself: open right after `hello`,
  closed right before our own `close()`, never on a connection that failed on its own.
  Unknown server messages must be ignored (`Protocol.parse` returns null).
- Conversation logic lives in `Conversation` (no Android types), so it stays JVM-testable with fakes. Android
  glue goes in `Assistant`; the phone's speech services in `DeviceSpeech` behind the `Recognizer`/`Voice` interfaces.
- Speech on the phone (0.3) must always be able to fall back to Whisper with the same audio (recogniser failure,
  older telerouter): keep the audio while the recogniser listens.
- Only the phone subscribes to `agent_events`. Keep tokens out of UI state. An approval answer requires
  an unlocked tap on the current unexpired prompt. Never answer on unlock, timeout, dismissal or wake.
- New screen: a Robolectric screenshot test (light/dark, phone width).
- Dashboard features belong in telerouter's web UI, not here: the app shows it. Only what a page can't do is
  native (assistant, wake word, sheet, audio/screen settings). Links from the UI into the app: `telerouter-app://`.
- Phone ↔ watch messages live in `core/Handover.kt` (JSON, size-capped, parsed defensively) and nowhere else.
  The phone hands over only the proxy's cookies (`Handover.proxyCookies`): telerouter's own `__Host-telerouter*`
  session never leaves the phone, and the watch's `HostCookies` refuses to keep them too.
- The watch has no on-device speech: telerouter's Whisper hears it and Piper answers (USAGE_ASSISTANT). Its
  "Hey Jarvis" (wear 0.2.0, off by default) listens **only while the screen is on**: `WakeService` is a microphone
  foreground service that opens the mic on `SCREEN_ON` and closes it on `SCREEN_OFF` (ambient counts as off). It
  can only be started from the open app (`MainActivity.onResume`); `START_NOT_STICKY`, and after a reboot
  `BootReceiver` only posts a "open the app once" notification. On `SCREEN_OFF` the engine is kept and warmed up
  (`WakeWord.rest()`): a new one is deaf for 3 s, which made "raise the wrist and say it" impossible.
- **Late server messages revived an ended conversation** (crash on the real watch: `Player.release` twice):
  `Conversation` handles events only while open (`ifOpen`), and `Player` ignores calls after `release`.
- **Phone and watch both hear "Hey Jarvis"**: telerouter's *Who answers* decides, phones first by default.
- **Opening the watch app from `WakeService`** needs `SYSTEM_ALERT_WINDOW` ("Appear on top", `appops set <pkg>
  SYSTEM_ALERT_WINDOW allow`), or startActivity is silently ignored. A full-screen intent did not open it with the
  screen on (Wear OS 5 emulator). Without the permission a notification opens it. Emulator check without a voice:
  debug build, `adb root`, `am start-foreground-service -n <pkg>.debug/io.github.revocx35.telerouter.wear.WakeService
  -a io.github.revocx35.telerouter.wear.TEST_WAKE` (fires after 15 s, when adb's own launch right has expired).
  It says `platform: "wearos"` in `hello` and enrollment, so telerouter ranks it as a speaker, not a phone.
- **SIM calls** (0.6): `Dialer`/`placeCall` in `Conversation` (JVM-tested), `PhoneCalls` dials, `CallContact` cleans names and
  numbers. Never dial a number the server sent, never send numbers to it, and don't add `READ_CONTACTS`: the picker
  gives the one number the owner taps. New message types go only to a telerouter that lists the feature in `config.features`.
  `PhoneCallsDeviceTest` really dials: emulator only (simulated modem), never run it on a phone.
- Network calls never on the main thread (`DeviceLink.ensure` runs on IO): StrictMode crashes the app.
- Update README, ARCHITECTURE.md and this file with every feature. Commits end with the `Co-Authored-By`
  trailer. Run gitleaks before pushing (no LAN addresses, home paths or keys in the repo).

## Never

- Send audio before a trigger, or log tokens or transcripts.
- Trust user-installed CAs in release builds, turn off hostname verification, or skip WebView certificate errors.
- Add a JavaScript bridge to the WebView, or honour `telerouter-app://` links from other origins.
- Commit keystores or `keystore.properties`. Add analytics or Google SDKs (the one exception the owner chose:
  `play-services-wearable` for the phone → watch hand-over, Data Layer only, no other Play services).
- Hand the watch telerouter's admin session, or answer `PATH_SIGN_IN` for any device id but the watch this phone set up.
- Give the watch a different package name or signing key than the phone app: the Data Layer then silently connects nothing.
- Attach the watch APK to a phone release (F-Droid would index it as the phone app).
- Start the watch's `WakeService` from the background (boot, a receiver, the system restarting it): Android 14+
  refuses a microphone service started there (`ForegroundServiceStartNotAllowedException`/no mic access).
- Try to use the watch's wake word DSP: on the Galaxy Watch7 it needs `MANAGE_SOUND_TRIGGER`/`CAPTURE_AUDIO_HOTWORD`
  (signature|privileged), its 3 slots (`/vendor/etc/sound_trigger_info.xml`) are Bixby's, Google's and a sound
  detector's fixed models, and it is off with the screen off anyway.
- Use Android's network speech recogniser (`createSpeechRecognizer`): only `createOnDeviceSpeechRecognizer`, so the
  audio stays on the phone.

## Hard-won facts

- **"Hey Jarvis" again while the sheet was open did nothing** (0.1.1): the wake word was paused for the whole
  conversation and reset when it ended (reset = 3 s deaf). Since 0.1.2 the model always runs, `WakeWord.paused`
  only drops detections (connecting/listening/thinking/call), and `Conversation.wake()` asks again or interrupts.
  An interruption must wait for the server's `idle` before `talk`: the server drops a `talk` while the old
  turn's task is still being cancelled.

- **Authentik's login was an empty page (0.2.0, only its background colour)**: the WebView had Compose
  AndroidView's default wrap_content layout params, and with those the WebView's viewport height is 0, so `100vh` /
  `100dvh` are 0 px. Authentik sizes its page with `min-height: 100dvh`; telerouter's own UI didn't care, so tests
  passed. `Dashboard` sets MATCH_PARENT (DashboardTest). Debug it with DevTools: `adb forward tcp:9222
  localabstract:webview_devtools_remote_<pid>` (debug builds) and `Runtime.evaluate` over the page's WebSocket.
- **Short answers were never heard** (0.1.x): a streaming AudioTrack starts only once its start threshold is
  buffered, by default the whole buffer (1 s), and telerouter sends speech only ~250 ms ahead. The chime (0.16 s)
  never played and short answers were released unplayed (seen in `dumpsys media.audio_flinger`: frames ready,
  position 0). Since 0.2.0: 20 ms start threshold (API 31+), else a 200 ms buffer and chimes padded past it.
- **The sheet closed at once when opened by a button** (0.1.x): a new Conversation reports ENDED before `start()`.
  It closes only on an end after an active phase now.
- **Sign-in happens inside the SPA**: telerouter's login is a fetch, not a page load, so `DeviceLink` also polls
  every 3 s while the dashboard is open and the phone isn't added.
- **telerouter flushes a phone's playback when its turn starts** (meant for server audio): it cut the phone's chime.
  `Conversation` ignores a flush until telerouter has sent audio in that turn.
- Emulator end-to-end against a local telerouter behind a sign-in proxy: Caddy `forward_auth` + a small fake
  Authentik outpost/IdP, a test CA as a user CA (`adb root`, `/data/misc/user/0/cacerts-added/<subject_hash_old>.0`),
  `adb reverse tcp:9443 tcp:9443`, address `localhost:9443`. `dumpsys media.audio_flinger` shows whether audio played.
- **Setup from a page opened through a reverse proxy** (0.1.x, gone in 0.2): the old setup link pinned
  telerouter's CA; a proxy's Let's Encrypt certificate failed that pin.

- **microWakeWord ignores the first 100 slices (3 s) after it is created or reset** (`MIN_SLICES_BEFORE_DETECTION`,
  as in ESPHome). Test audio needs ≥3 s of lead-in, or nothing fires. The engine itself was fine. The
  reference Python `pymicro-wakeword` (`pip install pymicro-wakeword`) is a quick way to check a recording.
- Piper's `en_US-lessac-medium` saying "Hey Jarvis." is detected by the model (cut-off 0.97, window 5) on device
  and by pymicro-wakeword. A normal sentence ("Call my mom please.") is not.
- HA's CMakeLists has a HWASan block for debug builds that needs their `wrap.sh`. Without it the debug .so fails to
  load, so it is removed here.
- JNI methods are registered by class name in `MicroWakeWord_jni.cpp` (`FindClass`). Renaming the Kotlin
  package means changing that string too.
- The shared emulator (`npm_test`, API 37): its Pixel Launcher shows "isn't responding" under software
  rendering. Dismiss it, it is not this app. `adb reverse tcp:<port> tcp:<port>` lets the emulator reach a
  telerouter on the host's 127.0.0.1 with hostname checks intact. `input keyevent KEYCODE_ASSIST` triggers the
  assistant the way the button does. `cmd voiceinteraction show` is not allowed from the shell.
- **The on-device recogniser without its language pack takes ~20 s to fail** (error 13, `LANGUAGE_PACK_ERROR`, API 37
  emulator), so it is only used once `checkRecognitionSupport` lists the language as installed (~0.1 s check).
  The `google_apis` emulator image (no Play Store) can't download packs, so `DeviceSpeechTest`'s recogniser test
  skips there; `DeviceVoice` (Google TTS) works on it. Test the recogniser on a real phone or a Play image.
- **The sheet stayed on "listening" long after the user stopped talking** (0.3.0, Galaxy Z Fold 7): with
  `EXTRA_AUDIO_SOURCE` the on-device recogniser's own end-of-speech detection is very slow (the silence-length
  extras are only hints). Since 0.3.1 `Conversation` ends the request once the partial words stop changing for
  `END_OF_SPEECH_MS` (1 s), or after `NO_WORDS_MS` (7 s) without any words.
- **…and then it never got the final words** (0.3.1, Fold 7, seen in telerouter's prod log: not one `utterance`
  arrived). After `stopListening` + closing the pipe the on-device recogniser sent no `onResults`; at the 30 s
  give-up it failed, so the turn fell back to Whisper with the 10 s pre-roll and the sheet showed "Listening…" until
  the answer. Since 0.3.2 `Conversation.endSession` takes the last partial words when no result came within
  `FINAL_RESULT_MS` (0.8 s), and a failure after `finish()` keeps them too. Don't rely on `onResults` with
  `EXTRA_AUDIO_SOURCE`.
- **One "Hey Jarvis", phone and speaker**: telerouter stands the speaker down when the phone says so at the wake word,
  not when the words arrive (seconds later). A new connection's `hello{stt:"device"}` says it; on an open connection
  `listen()` sends `wake` (telerouter 0.16.1+).
  Since telerouter 0.26 the owner ranks the devices (Voice -> *Who answers*); when another device wins, telerouter
  sends `stand_down{by}` and drops this phone's words: `Conversation.standDown` ends the conversation (closes the
  sheet), except while the phone reads an answer or is in a call. Build note: if Gradle picks a JRE-only Java 25 as
  toolchain ("does not provide JAVA_COMPILER"), run with `JAVA_HOME=<jdk21>` and
  `-Porg.gradle.java.installations.auto-detect=false -Porg.gradle.java.installations.paths=<jdk21>`.
- Android 11+ needs `<queries>` for `android.speech.RecognitionService` and `TTS_SERVICE`, or the services are hidden.
- **Watch (0.4.0 / wear 0.1.0)**: the Wear OS 5 emulator (`system-images;android-34;android-wear;x86_64`, AVD
  `wearos_large_round`) is userdebug: `adb root`, the test CA as a user CA, `adb reverse tcp:8443 tcp:8443`, address
  `https://localhost:8443`, and the debug-only `DebugSetup` receiver (`am broadcast -a
  io.github.revocx35.telerouter.wear.DEBUG_SETUP -n <pkg>.debug/io.github.revocx35.telerouter.wear.DebugSetup --es setup '<Handover.setup JSON>'`)
  replace the phone. Its screen sleeps on the charger face: `input keyevent KEYCODE_WAKEUP` + `svc power stayon true`.
  Verified there against telerouter 0.32.1: connect (`wearos`), listen → idle on the emulator's silent mic, a `say`
  played (~5.7 s of frames in `dumpsys media.audio_flinger`), device removed → the watch forgets it. The Data Layer
  hand-over itself needs a real paired phone + watch (not testable on emulators without the companion app).
- Gradle needs `-Xmx2560m`/Metaspace 1 g with the wear module (512 m ran out of Metaspace).
- `play-services-wearable` pulls Fragment 1.0, which breaks `registerForActivityResult` (lint error): Fragment is pinned.
- **Watch screen: the EdgeButton only shows in full at the end of the list.** With the two switches the idle list is
  longer than the round screen, so the mic button was collapsed (tests clicked nothing). `Talk` scrolls to the last
  item whenever the items or the phase change; keep the idle screen short (no version line there).
- Real-watch checks: Wireless debugging on the watch shows up over mDNS (`adb mdns services`), so `adb pair <ip:port>
  <code>` needs only the code; the watch drops Wi-Fi debugging when it sleeps or goes back to Bluetooth.
- An Android 17 VoiceInteractionService can start the microphone foreground service (types=0x80 seen in
  `dumpsys activity services`).
