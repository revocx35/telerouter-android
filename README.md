# telerouter for Android

[telerouter](https://github.com/revocx35/telerouter) on your phone: the **whole dashboard** (every page and
setting of telerouter's web UI, laid out for a phone) and **Jarvis as your assistant** instead of Google
Assistant. Say **"Hey Jarvis"**, press the assistant button or swipe up from a bottom corner, and your own agent
(Claude Code running as "Jarvis" behind telerouter) answers, spoken and as text. Calls you ask for ("call my
dad") run through the phone too.

- **One address, one sign-in**: the app uses the address you open telerouter with in the browser, and you sign in
  there as usual: your reverse proxy's login (e.g. **Authentik** forward auth), then telerouter's login page or
  **Sign in with Authentik** (telerouter's single sign-on). The phone then adds itself as a telerouter speaker; no
  setup code. Voice uses the same address and sign-in; an expired proxy session is renewed in the background.
- **On-device wake word**: microWakeWord's "Hey Jarvis" model runs on the phone, the same engine and approach as
  Home Assistant's companion app, inside the default assistant's service, which Android keeps alive cheaply.
  Nothing is sent anywhere until the wake word fires; the phone connects only for the conversation.
- **Speech on the phone** (0.3, needs telerouter 0.16): Android's **on-device** speech recognition hears you
  (shown live as you speak) and the phone's text-to-speech voice reads the answers, so only the words travel to
  telerouter. Much faster than telerouter's Whisper and Piper, and far better with background noise. It needs
  Android 13+ and an on-device recogniser with telerouter's language installed (on most phones Google's *Speech
  Services*; the app asks Android to download the language). Until then, or if it fails, or with an older
  telerouter, Whisper hears the same audio as before. The network recogniser is never used.
- **Assistant settings** ("This phone"): speech on the phone or on telerouter; spoken answers or text only;
  turn the screen on for "Hey Jarvis" and show the conversation over the lock screen (it stays locked).
- **Live Jarvis overlay** (phone 0.5.0) shows what the agent is doing as it works. When a compatible server
  asks for permission, review the question and tap **Yes** or **No** before the countdown ends. On a locked
  phone, tap **Unlock to review** first. Unlocking, closing the sheet and letting the request expire send no answer.
- **Calls from your own SIM** (phone 0.6.0, needs telerouter 0.42): "Hey Jarvis, call dad" makes a normal call with the
  phone's own phone app. *This phone → Phone calls*: allow phone calls, then add the people Jarvis may call and what
  you call them. Jarvis sees only those names (numbers and the rest of your contacts stay on the phone), only while you talk
  from the phone, and asks for your yes first. "Call dad on WhatsApp" still goes through wa2sip.
- **On your watch** (Wear OS, e.g. Galaxy Watch7): open telerouter on the watch, its tile, or put it on the
  Home key's double press, and it listens at once; Jarvis answers as text and in telerouter's voice on the watch's
  speaker (or your earbuds). The watch can't sign in to a proxy like Authentik itself, so the **phone sets it up**:
  *This phone → Watch → Set up the watch* adds the watch to telerouter as a speaker of its own and hands it its
  token and the proxy's sign-in (never telerouter's admin session), and later renews that sign-in when the watch
  asks. *Remove* (or signing out on the phone) deletes the watch from telerouter. Optional **"Hey Jarvis" on the
  watch** (off by default): it listens only while the screen is on, like "Hi Bixby", so raise your wrist and say it.
  After a restart, open the app once to turn it back on. It opens the app by itself if you allow *Appear on top* for
  telerouter (`adb shell appops set io.github.revocx35.telerouter SYSTEM_ALERT_WINDOW allow`); otherwise by a notification.
- **No analytics, and no Google SDKs except one**: Google's Wear OS Data Layer (`play-services-wearable`), used only
  for the phone ↔ watch hand-over. Otherwise the app talks only to your telerouter (and your sign-in pages). Speech on the
  phone uses Android's own on-device services; the audio doesn't leave the phone. The device token is
  encrypted with the Android Keystore. User-installed CAs are never trusted.

## Set up

1. Install the APK from [Releases](../../releases) (Android 8.0+). Needs telerouter 0.10 or newer at an address
   with a **publicly trusted certificate** (e.g. telerouter behind a reverse proxy with Let's Encrypt). Turn on
   the proxy's WebSocket support for `/ws/client`.
2. Enter that address (e.g. `telerouter.example.com`) and sign in on the pages that follow.
3. The phone adds itself (named as in the phone's settings) and opens **This phone**: *Open default apps* →
   *Digital assistant app* → telerouter, then turn on **"Hey Jarvis"** if you want the wake word. Android shows a
   small "Listening" notification while it is on.

**Watch**: install the watch APK (release `wear-vX.Y.Z`) on the watch, e.g. with Wi-Fi debugging on the watch
(*Settings → Developer options → Wireless debugging*): `adb pair <ip>:<pair port>` with the shown code, then
`adb connect <ip>:<port>` and `adb install telerouter-wear-X.Y.Z.apk`. Open it once, then on the phone: *This phone
→ Watch → Set up the watch*. On a Galaxy Watch, *Settings → Advanced features → Customize keys → Double press* →
telerouter opens Jarvis from the Home key. The watch needs phone app 0.4.0 or newer, signed with the same key.

The dashboard's *Talk* button and *This phone* (in its menu) open the phone's own screens. *Sign out* removes the
phone from telerouter's speakers. Upgrading from 0.1.x: enter the address once; the phone stays the same speaker.

## Build and test

```bash
./gradlew :core:test :app:testDebugUnitTest :wear:testDebugUnitTest :app:lintDebug :wear:lintDebug \
  :app:assembleDebug :wear:assembleDebug                                          # JDK 21, SDK 37, NDK 27.2, CMake 3.22.1
./gradlew :app:testDebugUnitTest :wear:testDebugUnitTest -Proborazzi.test.record=true   # screenshots -> */build/screenshots/
./gradlew :app:connectedDebugAndroidTest                                          # wake word engine, on-device speech (device/emulator)
TR_IT_URL=https://host:8443 TR_IT_USER=admin TR_IT_PASSWORD=... TR_IT_WAV=speech.wav [TR_IT_CA=ca.pem] \
  ./gradlew :core:test --tests '*LiveServerTest*'                                  # against a real telerouter
```

The live test logs in with the password API, adds a device with that session as the app does, then does what the
phone does after "Hey Jarvis": `talk` followed directly by the speech, and expects the transcript, the answer as
text and as audio, and the speaker going back to idle. It removes the device again. It needs a 16 kHz mono WAV of
someone speaking; `TR_IT_CA` trusts telerouter's own CA for a direct (LAN) address.

Debug builds also trust user-installed CAs (`src/debug/res/xml/network_security_config.xml`), for testing on an
emulator against a local telerouter behind a test proxy; release builds never do.

## Licenses

MIT (see LICENSE). The wake word engine in `microwakeword/` and the "Hey Jarvis" model are from the
Home Assistant Companion for Android and microWakeWord, Apache-2.0: see `microwakeword/NOTICE` and
`microwakeword/LICENSE`.
