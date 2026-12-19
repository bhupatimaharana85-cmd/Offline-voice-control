# Offline Voice Control (Android)

Hands-free phone control: custom wake word -> offline speech recognition -> on-device NLP -> action.
No network, no cloud, no accounts. The manifest has **no INTERNET permission**, so Android itself prevents
this app from sending anything off the phone. Verify: `aapt dump permissions app-debug.apk`.

## Build
1. Install Android Studio (Koala or newer). Open this folder; let Gradle sync.
2. Download an offline model from https://alphacephei.com/vosk/models
   (`vosk-model-small-en-us-0.15`, ~40 MB; an Indian-English `en-in` model is listed on the same page).
   Unzip it and copy its **contents** (am/, conf/, graph/, ivector/ ...) into `app/src/main/assets/model-en-us/`.
3. Run on a real phone (Android 9+). Microphone input does not work well on emulators.
4. In the app, do steps 1-4 (permissions, Accessibility, system settings, overlay), set your wake word, tap **Start listening**.
5. Disable battery optimisation for the app (Settings > Apps > Offline Voice Control > Battery > Unrestricted),
   otherwise some phone makers will kill the listener.

## Use
Say the wake word, pause until you hear a beep, then speak naturally:

- "open WhatsApp", "launch camera" (fuzzy matching against every installed app)
- "call Mom", "dial nine eight seven six ..."
- "turn on the flashlight" / "torch off"
- "volume up", "set volume to fifty", "mute", "brightness down", "maximum brightness"
- "turn on wifi", "turn off bluetooth", "open airplane mode", "open display settings"
- "go home", "go back", "recent apps", "notifications", "quick settings", "lock the phone", "take a screenshot"
- "tap Send", "press OK", "scroll down" (works inside any app via Accessibility)
- "set a timer for five minutes", "set alarm for seven thirty p m"
- "what time is it", "what's the battery"

## Honest limits
- **Wake word** is a restricted-grammar Vosk recogniser, not a trained keyword-spotter. Use real English words,
  2-3 words long ("hey assistant", "okay computer"). Very short or invented words ("Zed") will mis-trigger or never trigger.
- **Wi-Fi/Bluetooth/airplane**: Android 10+ blocks apps from toggling these directly. The app opens the settings screen
  and presses the switch via Accessibility (best effort; works on stock-like UIs, may need tuning on others).
- **Launching apps from the background** is restricted on Android 10+. We launch through the Accessibility service and
  ask for "Display over other apps" to maximise reliability; some OEM ROMs are stricter.
- **NLP** is rule-based + fuzzy matching (fast, tiny, fully offline). It handles natural phrasing but not open-ended chat.
  To go further, add a small on-device LLM (e.g. llama.cpp / MediaPipe LLM Inference) behind `IntentParser.parse`.
- Accessibility is a very powerful permission. Keep this build for personal use; Google Play policy review is strict for such apps.
- Continuous listening costs battery (roughly a few % per hour).
- Not compiled/tested by the author of this scaffold: expect to fix small build issues on first sync.

## Layout
- `VoiceService.kt`        foreground mic loop: wake-word stage -> command stage
- `IntentParser.kt`        normalisation, intent rules, slot extraction (numbers, names, times)
- `CommandExecutor.kt`     executes intents with Android APIs
- `PhoneAccessibilityService.kt`  Home/Back/Recents/Lock, tap by label, scroll, settings switches
- `Support.kt`             wake-word prefs, model copier, fuzzy matcher, spoken-number parser
