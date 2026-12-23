# Architecture

## Components

| Module | What |
|---|---|
| `core/` (plain Kotlin/JVM) | `ServerUrl` (the sign-in address), `Protocol` (speaker protocol messages), `Trust` (OkHttp clients: system CAs, optional cookie jar and redirect following), `CookieStore`/`StoreCookieJar` (cookies shared with the WebView), `Api` (session check, adding a device, removing one, sign-out, renewing the proxy's sign-in), `Connection` (the WebSocket), `Handover` + `HostCookies` (phone ↔ watch messages, the watch's cookie jar), `assist/Conversation` (one conversation's logic, shared by phone and watch, JVM-tested) |
| `audio/` (Android library) | `Mic` (one shared AudioRecord, 10 ms chunks), `MicIn` (20 ms frames for the conversation), `Player` (AudioTrack for telerouter's audio, 20 ms start threshold, usage chosen by the app), `Chime` |
| `wear/` (the watch app) | `WatchAssistant` (conversations on the watch: Whisper + Piper, renewing the proxy sign-in through the phone), `WatchStore` (address, token + proxy cookies sealed with a Keystore key), `WatchWearService` (setup/forget from the phone), `WakeService` ("Hey Jarvis" while the screen is on) + `BootReceiver`, `MainActivity` + `WatchUi` (one round screen, EdgeButton talk/stop, two switches), `TalkTile`, debug-only `DebugSetup` |
| `microwakeword/` (C++/JNI) | microWakeWord inference: TFLite Micro + its audio frontend, from Home Assistant's companion app (see NOTICE) |
| `app/.../assist/` | `AssistService` (VoiceInteractionService: default assistant, wake word foreground service, screen wake), `AssistSession`, `RecognitionStub`, `AssistTile`, `AssistActivity` (the sheet, over the lock screen), `Assistant` (app-wide: starts conversations, audio focus, the language-pack check), `DeviceSpeech` (`DeviceRecognizer`: Android's on-device recogniser fed through a pipe; `DeviceVoice`: TextToSpeech; `checkLanguagePack`) |
| `app/.../wake/` | `WakeWord` (the model on the shared mic, 2 s cool-down) |
| `app/.../data/` | `Store` (address, device token sealed with an AES-GCM Keystore key, settings, the watch it set up), `WebCookies` (CookieManager), `Net`, `DeviceLink` (adds the phone once signed in), `WatchLink` + `PhoneWearService` (sets the watch up, renews its proxy sign-in) |
| `app/.../ui/` | `MainActivity` (address → dashboard, "This phone" over it), `Dashboard` (the WebView and its navigation rules), `Screens` (ConnectScreen, PhoneScreen, DashboardError), `AssistSheet`, theme |

## Sign-in and the dashboard

```
address ─▶ WebView https://<address>/ ─▶ proxy login (e.g. Authentik) ─▶ telerouter login / "Sign in with Authentik"
                                                                      │ the web UI (dashboard)
DeviceLink (every 3 s while not added, and on page loads): GET /api/session with the WebView's cookies
   └─ logged in ─▶ POST /api/clients/enroll (CSRF) ─▶ POST /api/client/enroll ─▶ trc_ token (Keystore) ─▶ "This phone"
```

- The dashboard is telerouter's own web UI. It recognises the app by the user agent `telerouter-android/<version>`
  and adds `telerouter-app://talk` and `telerouter-app://assistant` links (honoured only on telerouter's origin).
- WebView rules: https only, certificate errors are never skipped, no JavaScript bridge, no file access. Pages of
  telerouter's origin stay in the app; so do redirects and non-tap navigations (sign-in flows) and anything while a
  sign-in page is open. A tap from telerouter's page to another site opens the browser.
- Folding/rotating doesn't recreate the activity (`configChanges`), so the page and its state stay.

## Voice data flow

```
"Hey Jarvis" ─▶ Mic ─▶ WakeWord (on the phone) ──fires──▶ Assistant.begin()  (+ screen on: wake lock, sheet over the lock screen)
                  │                                          │ chime, Conversation.start()
                  └──────────────▶ Conversation (buffers audio while connecting)
                                       │ Connection.connect(): wss://<address>/ws/client, X-Telerouter-Token + the WebView's cookies
                                       │   proxy redirect/401 ─▶ Api.renewSignIn() (follow /api/health's redirects) ─▶ retry once
                                       │ hello{transcript:true, speech} · talk{cue:false} · buffered audio · live audio
                                       ▼
                                  telerouter: Whisper → Jarvis → Piper (skipped when speech:false)
                                       │ state · transcript(user/assistant) · PCM audio · config{client_id}
                                       ▼
                         AssistActivity sheet (text) · Player (voice)
```

### Speech on the phone (0.3, telerouter 0.16)

```
"Hey Jarvis" ─▶ chime ─▶ Mic ─▶ DeviceRecognizer (pipe, EXTRA_AUDIO_SOURCE) ── partial ─▶ sheet (live text)
                  │            (+ the same audio kept, ≤10 s, for a fallback)   └ result ─▶ utterance{text} ─▶ telerouter ─▶ agent
                  │                                    (connecting in parallel; sent once telerouter's config says "utterance")
                  ▼
   transcript{text, say} ─▶ sheet + DeviceVoice (TextToSpeech, media volume) ─▶ done ─▶ listen again if telerouter listens
```

- On when: the setting *Speech on this phone* (default on), Android 13+ (`EXTRA_AUDIO_SOURCE`),
  `SpeechRecognizer.isOnDeviceRecognitionAvailable`, and `checkLanguagePack` found telerouter's language installed
  (`Store.speechPack`). Without the pack the recogniser took ~20 s to fail (API 37 emulator, error 13), worse than
  Whisper; so it is checked at start, after each conversation and when telerouter's language changes (`config.language`),
  and Android is asked to download it (`triggerModelDownload`) meanwhile.
- `hello{speech:false, stt:"device"}`: telerouter skips Whisper/Piper for this phone. Only the on-device recogniser
  (`createOnDeviceSpeechRecognizer`) is used, never the network one, so the audio stays on the phone.
- The recogniser listens to the shared `Mic` through a pipe, so it hears what was said while it started and doesn't
  fight the wake word for the microphone. `Conversation` decides when the person is done (no server VAD): once the
  live words stop changing for 1 s it asks for the result (`Session.finish()` = `stopListening`, then the pipe's end
  if needed); nothing understood within 7 s = nothing said. On piped audio the recogniser's own endpointing waited
  far too long (0.3.0), and a word-based check isn't fooled by background noise the way an audio level check is.
  The recogniser often never sends its final result on piped audio (0.3.1 sat on "Listening…" for 30 s): 0.8 s after
  asking, the last live words are what was said (0.3.2).
- At the wake word the phone tells telerouter at once (its `hello` on a new connection, `wake` on an open one), so a
  speaker that the same "Hey Jarvis" woke stands down; the words follow once recognised.
- Which device answers one "Hey Jarvis" is telerouter's choice (its Voice settings, 0.26; default: the phone). When
  another device wins, telerouter sends `{"type":"stand_down","by"}`: `Conversation.standDown` stops the recogniser
  and closes the sheet (0.3.3), unless the phone is reading an answer or in a call.
- Fallbacks keep the old path: the recogniser fails, or telerouter's config lacks `"utterance"` (older server) ⇒ the
  kept audio goes out as `talk{cue:false}` + audio (Whisper), and the rest of the conversation uses Whisper.
- telerouter waits for the phone when it listens again (follow-up, an agent's question): the phone listens once it has
  finished reading, and sends `utterance{""}` when nothing was said. Words sent while telerouter is still busy wait
  for a `cancel` and its `idle`. telerouter echoes the words as a user transcript; the phone shows them once.
- "Hey Jarvis" while the phone reads stops the voice and listens at once.

### Both ways

- The mic is sent only while telerouter listens, or during a call. When telerouter is idle after an answer,
  the app hangs up after 8 s; a tap on the mic within that time asks again on the same connection.
- The assistant gesture/button goes through the system: `AssistService` → `AssistSession.onShow` →
  `Assistant.begin` + `AssistActivity`. `ACTION_ASSIST` / `VOICE_COMMAND`, the tile and the dashboard's *Talk*
  open `AssistActivity` directly. A new conversation is ENDED for a moment before it starts: the sheet closes only
  on an end after it was active.
- The wake word runs only while the app is the digital assistant, the phone is added and the switch is on: the
  VoiceInteractionService starts a `microphone` foreground service (allowed for the active assistant).
  The model keeps running during a conversation. Its detections count while the sheet waits after an answer or
  an error (ask again on the same connection), and while Jarvis speaks (interrupt: `cancel`, then `talk` once the
  server is idle). They are dropped while it connects, listens, thinks or is in a call (in a call, telerouter's
  wake word hangs up). Like ESPHome, the engine ignores the first 3 s after it starts or after a detection
  (100 slices).
- Errors that need the app (the proxy wants a login; telerouter refused the token, which also drops it so the
  phone is added again at the next sign-in) show *Open telerouter* in the sheet.

## The watch (Wear OS, 0.4.0 / wear 0.2.0)

A watch has no browser, so it can't pass the sign-in proxy (Authentik forward auth) in front of telerouter. The
owner chose that the phone hands its sign-in over (rather than exempting `/ws/client` in the proxy):

```
phone "This phone → Watch → Set up"                                   watch (same package name + signing key)
  CapabilityClient "telerouter_watch" ── finds the watch app
  admin session (WebView cookies): POST /api/clients/enroll + /api/client/enroll {platform:"wearos"} ─▶ trc_ token
  Data Layer request /telerouter/setup {base, token, client_id, name, proxy cookies} ─────────────▶ WatchWearService
                                                                     WatchStore: token + cookies sealed (Keystore) ◀┘ "ok"
tap / tile / Home key double press ─▶ MainActivity ─▶ WatchAssistant ─▶ Conversation (shared with the phone)
   Connection wss://<address>/ws/client  X-Telerouter-Token + proxy cookies (HostCookies), hello{platform:"wearos"}
   proxy redirect/401 ─▶ Data Layer request /telerouter/sign-in {client_id} ─▶ PhoneWearService (only for the
       watch it set up): Api.renewSignIn() with the WebView's cookies ─▶ {ok, fresh proxy cookies} ─▶ retry once
   talk{cue:false} · mic audio ─▶ Whisper ─▶ Jarvis ─▶ Piper audio ─▶ Player (USAGE_ASSISTANT: speaker or earbuds)
```

- Only the proxy's cookies leave the phone: `Handover.proxyCookies` drops telerouter's own `__Host-telerouter*`
  (admin session, SSO binding); `HostCookies` on the watch keeps cookies only for telerouter's host and refuses them too.
- *Set up again* deletes the old watch device first; *Remove* and the phone's *Sign out* delete it in telerouter and
  send `/telerouter/forget`. telerouter refusing the token (device removed in the web UI) makes the watch forget it.
- Speech: no on-device recogniser on the watch: telerouter's Whisper and Piper. The screen stays on during a
  conversation; swiping the app away ends it.

### "Hey Jarvis" on the watch (wear 0.2.0, off by default)

```
switch "Hey Jarvis" (open app) ─▶ startForegroundService(WakeService, type microphone, ongoing notification)
SCREEN_ON  ─▶ WakeWord.start(): Mic (16 kHz) ─▶ microWakeWord (same model and engine as the phone, on the CPU)
SCREEN_OFF ─▶ WakeWord.rest(): microphone closed, engine warmed up with 3.2 s of silence (a fresh one is deaf for 3 s)
detected   ─▶ buzz ─▶ WatchAssistant.begin() (same Mic: no words lost) ─▶ MainActivity (EXTRA_WAKE) if "Appear on top" is allowed, else a notification
conversation listening/thinking/speaking ─▶ WakeWord.paused (a second "Hey Jarvis" in IDLE asks again)
```

- Why only with the screen on: the watch's wake word chip (Exynos W1000 "VTS" DSP, sound trigger HAL 2.3) can't be
  used by an app (privileged permissions; its 3 model slots are Bixby's, Google's and a sound detector's), and even
  Bixby's and Google's wake words are off with the screen off (`support_screen_status` in
  `/vendor/etc/sound_trigger_info.xml`). Running the model on the CPU around the clock would cost too much battery;
  during the seconds the screen is on it is cheap, and Samsung's process freezer leaves a foreground service alone.
- Android only gives a microphone foreground service mic access if it was started while the app was visible, so the
  open app starts it (`onResume`) and it never restarts itself (`START_NOT_STICKY`); after a reboot a notification
  asks to open the app once. Its notification's *Turn off* clears the setting.
- `SYSTEM_ALERT_WINDOW` is optional and only used for Android's right to open the app from the background; nothing
  is drawn over other apps.
- Measured on a Galaxy Watch7 (Wear OS 6): about 0.1 of one CPU core while the screen is on, next to nothing with it off.
- Privacy: as on the phone, audio stays on the watch until the detector fires; the notification shows while it is on.

## Protocol

telerouter's speaker protocol (see telerouter's ARCHITECTURE.md §3.1 and §3.4), plus extensions the phone uses
(0.3: `hello.stt = "device"`, `utterance{text}`, `transcript.say`, `config.language/features`, above):
`hello.transcript = true` (the server sends what it heard and what it answers), `hello.speech = false` (text only),
`talk` with `cue: false` (the phone played its own start sound, and the server listens at once without losing the
buffered audio), the token in `X-Telerouter-Token`, and `config.client_id` (which device this is). The server's
`flush` at the start of a phone's turn is ignored until telerouter has sent audio, so it doesn't cut the chime.

`assistant{open}` (0.2.2): the socket only exists while the assistant sheet is in use, so the app sends
`open: true` right after `hello` and `open: false` just before it closes the socket itself. telerouter keeps that
on the device, which is how an agent that is still working on an answer knows the person closed the sheet and
phones them (`list_speakers.assistant_open`) instead of talking into a gone speaker. A close for any other
reason (network, server restart) sends nothing, so the server can tell the two apart.

### Live activity and approvals (phone 0.5.0)

The phone advertises `agent_events: true` in the speaker hello. The watch omits it. Each `activity` replaces
the label and text for its id, and `done: true` clears that id. An `approval` supplies a question, token,
id and lifetime in seconds. Missing kind means a call. The phone also accepts agent requests.
`Conversation` holds the socket open across idle states until activity ends and requests expire or receive
`approval_done`. A tap sends one `approval_answer` with the matching id, token and yes/no value. Tokens
stay in memory outside UI state. Prompt identity and elapsed time guard against replacement and stale taps.
The secure sheet hides activity and approval details behind keyguard and checks lock state again at the tap.

### Calls from the phone's SIM (phone 0.6.0, telerouter 0.42)

```
"This phone → Phone calls": Android's contact picker (ACTION_PICK, one number, no contacts permission) ─▶ name it ─▶ Store.callContacts
config.features has "phone_calls" ─▶ phone_contacts [{id, name, number_type}] ─▶ telerouter (names only, kept in memory there)
agent's call_from_phone + the owner's yes ─▶ place_call {id, contact} ─▶ Conversation.placeCall ─▶ PhoneCalls (Dialer)
   ─▶ TelecomManager.placeCall (Android's phone app, works over the lock screen) ─▶ call_result {id, ok, error} ─▶ the sheet closes
```

The list is sent on every connection, before the first words, and only when telerouter offers the feature: older ones
close the connection on a text frame that long. Once the phone dials, the conversation ends without a `cancel`, so the
microphone is free for the call and the agent's turn finishes silently. The watch does not have this.

## Security

- **Phone calls**: telerouter sends a contact id, never a number. The phone dials only numbers from its own list, only
  plain numbers (no `*`/`#` network codes), only during an open conversation, and one per conversation. Numbers never leave the phone;
  the list is app-private, not backed up, and dropped when the app changes to another telerouter address.
- One address with a publicly trusted certificate: system CAs only (`network_security_config`: no user CAs, no
  cleartext; debug builds alone also trust user CAs, for emulator tests). Hostname checks stay on.
- The sign-in happens on the proxy's and telerouter's own pages in the WebView; the app never sees passwords.
  It only reads the resulting cookies (CookieManager) to check the session, add the device and open the voice
  connection, and it follows the proxy's redirects only https→https.
- The device token (`trc_…`) is created with the admin session, sealed with an AES-256-GCM key in the Android
  Keystore, and sent in `X-Telerouter-Token`. Backups and device transfer exclude the app's data. *Sign out*
  deletes the device in telerouter (token revoked), logs the session out and clears the WebView's cookies and storage.
- WebView: no JavaScript bridge, no file/content access, no mixed content, certificate errors cancelled, other
  sites opened by a tap go to the browser, `telerouter-app://` links only from telerouter's origin.
- "Turn the screen on" shows the sheet over the lock screen without unlocking; the dashboard needs the phone
  unlocked.
- Audio: nothing leaves the phone until the wake word, a button or a tap starts a conversation. During one,
  only the listening parts (and calls) are sent. With speech on the phone only the recognised words are sent
  (audio only in calls and for the Whisper fallback), and recognition is on-device only.
- No analytics. The only third-party SDK is Google's `play-services-wearable` (Data Layer) for the watch hand-over.
  Logs never contain tokens or transcripts.

### Threat model: the watch hand-over

| Threat | Mitigation |
|---|---|
| Another app or device receives the watch's token/cookies | Data Layer messages reach only the paired watch, and only an app with this package name **and signing key**; traffic between them is encrypted by Google Play services (Bluetooth, or Google's cloud relay when the watch is on its own network) |
| The watch (lost/stolen) is used to administer telerouter | The watch never gets telerouter's admin session, only its own device token (speaker rights) and the proxy's cookie. Remove it in telerouter (or on the phone) to revoke the token |
| A forged request asks the phone for fresh proxy cookies | `PhoneWearService` answers only for the device id of the watch it set up, and only with proxy cookies |
| Secrets at rest on the watch | Token and cookies sealed with an AES-256-GCM key in the watch's Android Keystore; no backups (`allowBackup=false`) |
| Malformed hand-over data | `Handover.parse*`: size cap (16 KiB), https origin only, `trc_` token shape, cookie name/size checks |
| Debug hand-over shortcut | `DebugSetup` exists only in debug builds and needs `android.permission.DUMP` (adb shell) |
