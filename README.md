# PocketAgent — Freefall-Style Android Voice & Screen Assistant (Gemini Free Tier)

PocketAgent is a native **Kotlin + Jetpack Compose** Android app that brings Freefall-style voice control and screen automation to Android phones — powered by the **Google Gemini Free Tier** (`aistudio.google.com`) and Android's free built-in Speech-to-Text (`SpeechRecognizer`) + Text-to-Speech (`TextToSpeech`).

## Features
- **Zero-cost setup:** Uses Gemini Free Tier (`gemini-3.5-flash-lite` default, plus `gemini-helium`, `gemini-3.8-flash`, `gemini-3.6-flash`, or custom model IDs) and free on-device/built-in Android voice I/O.
- **Three Freefall-inspired operation modes:**
  - **Dry-Run:** Plans and explains what it *would* do without touching your screen.
  - **Guide:** Draws a non-touch-blocking highlight box over the target UI control so you tap it yourself.
  - **Drive:** Automatically taps, types, scrolls, navigates (`back`, `home`, `recents`, `notifications`), and opens installed apps by name.
- **Floating Orb Overlay:** Draggable orb that stays accessible over any app. Tap to listen, tap again to stop a running task immediately.
- **Safety guardrails:**
  - Pauses for explicit **Approve / Cancel** before sensitive actions (`send`, `pay`, `buy`, `delete`, `uninstall`, `transfer`, password fields).
  - Hard-pauses on common payment apps (Google Pay, PhonePe, Paytm, BHIM, PayPal).
- **Optional Vision Mode (Android 11+):** Uses `AccessibilityService.takeScreenshot()` (compressed 640px JPEG) — off by default to save free-tier quota and protect privacy.
- **Pluggable AI interface (`LlmProvider`):** Easy to extend with OpenRouter, Ollama, OpenAI, or Claude later.

## Project Structure
```text
pocket-agent/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/wrapper/gradle-wrapper.properties
└── app/src/main/
    ├── AndroidManifest.xml
    ├── res/ (themes, strings, adaptive icons, accessibility XML)
    └── java/com/pocketagent/app/
        ├── PocketAgentApp.kt
        ├── MainActivity.kt
        ├── data/ (AgentModels.kt, AppSettings.kt)
        ├── ai/ (LlmProvider.kt, GeminiClient.kt)
        ├── agent/ (AgentState.kt, AgentOrchestrator.kt)
        ├── accessibility/ (PocketAccessibilityService.kt)
        ├── voice/ (VoiceController.kt)
        ├── overlay/ (FloatingAssistantService.kt)
        └── ui/ (Theme.kt, MainScreen.kt)
```

## How to Build the APK

### Option 1: Android Studio (Recommended for students)
1. Install **Android Studio** (includes JDK 17/21 and Android SDK 35 automatically).
2. Open the folder `pocket-agent`.
3. Let Gradle sync finish (Gradle 8.9 is already configured).
4. Connect your Android phone with **USB Debugging** enabled and press **Run**, **or** go to **Build → Build Bundle(s) / APK(s) → Build APK(s)** to get `app-debug.apk`.

### Option 2: Command Line (without Android Studio)
You need **JDK 17** and Android SDK packages (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`). Then from `pocket-agent/` run:
```bash
gradle assembleDebug
```
The APK will be generated at `app/build/outputs/apk/debug/app-debug.apk`.

Install via ADB:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## First-Time Phone Setup
1. Open [aistudio.google.com](https://aistudio.google.com) → **Get API key** → **Create API key** (free).
2. Open **PocketAgent → Settings**, paste your key, and tap **Test Connection**.
3. On **Home**, complete the 4-item Setup Checklist:
   - Gemini API key
   - Microphone access
   - Floating orb overlay permission
   - Accessibility Service (**Android 13–15 sideload tip:** if greyed out, go to **Settings → Apps → PocketAgent → ⋮ menu → Allow restricted settings**, then enable Accessibility).
4. Keep mode on **Dry-Run** for your first few commands, then test **Guide** and **Drive**.

## Free Tier & Privacy Notes
- Prompts (UI text labels and optional screenshots) go directly from your phone to Google's Gemini API — there is no middleman server.
- On the Gemini **free tier**, Google may use API prompts to improve its models. Avoid running Drive mode on banking, OTP, or password screens.
- Your API key is stored only in private app storage with backups disabled (`allowBackup="false"`).

## Troubleshooting
- **HTTP 429 rate limit:** Built-in retry handles quick spikes; wait a few seconds or keep screenshots turned off to use fewer tokens.
- **Model not found (404):** Switch preset in Settings (e.g., `gemini-3.5-flash-lite` or `gemini-helium`) or enter the latest active model ID from AI Studio.
- **No voice recognition available:** Ensure the Google app / Speech Recognition & Synthesis service is enabled on your phone (you can still type commands in the command bar).
