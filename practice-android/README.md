# Interview Practice (Native Android)

A real native Android app (Kotlin + Jetpack Compose, Material 3 / "Google-like" UI),
built via GitHub Actions so you never need to install Android Studio.

## What's included
- Native on-device speech recognition (`SpeechRecognizer`, `EXTRA_PREFER_OFFLINE`) —
  faster than a browser, no network round-trip for transcription, auto-restarts
  itself to stay continuously listening
- Claude → Gemini → OpenAI automatic fallback with per-provider cooldown
- Field tuning (Tech / Finance / Healthcare / General / Custom)
- Answer length control (short vs. long/STAR-structured)
- Paste a job description/resume as context; "Suggest questions" generates 8
  tailored practice questions from it
- Custom instructions per session
- Full session history stored locally (JSON file on-device) — reopen and
  continue any past session
- One-tap feedback on your side of the conversation
- API keys added/removed from an in-app Settings screen, encrypted at rest
  (`EncryptedSharedPreferences`) — no payments/billing code anywhere
- Material 3 theming throughout (top app bar, cards, chips, FAB — standard
  "Google" Android UI patterns)

## How to get the APK (no Android Studio needed)

1. Create a new **GitHub repository** (public or private, either works)
2. Upload this entire folder's contents into that repo (drag-and-drop on
   github.com works fine, or `git push` if you're comfortable with git)
3. Go to the **Actions** tab in your repo — a workflow called "Build APK"
   will run automatically. If it doesn't, click "Build APK" → "Run workflow"
4. Wait a few minutes for it to finish (green checkmark)
5. Click into the finished run → under **Artifacts**, download
   `interview-practice-debug-apk` — that's a zip containing your `.apk`
6. Unzip it, transfer the `.apk` to your phone (email, Google Drive, USB —
   any way you like), tap it to install
7. Android will warn about "unknown sources" the first time — this is
   normal for any app not from the Play Store; allow it for this file

## Important — please read

**I could not compile this myself.** My build environment has no Android
SDK and no network access to Google's Android repositories, so I could not
run a real Gradle build before handing this to you. I've done everything
I can without a compiler:
- Verified every file's braces/parentheses balance
- Verified every package declaration matches its folder
- Used typed request objects (not hand-built JSON strings) for all three
  API calls specifically to avoid string-escaping bugs
- Kept dependency versions to ones I'm confident are mutually compatible

But **your GitHub Actions run is the first real compile of this code.** If
it fails, that's expected to be possible for a project this size — copy the
error from the Actions log (the "Build debug APK" step) and send it to me.
Kotlin/Android compiler errors are precise about file and line number, so
I can generally fix it in one exchange.

## Using the app
1. Open it, allow microphone access when Android asks
2. Tap the gear icon → add your Claude/Gemini/OpenAI key(s)
   - Free Gemini key: aistudio.google.com/apikey (no billing needed)
3. Tap **+** → set up a practice session (field, length, optional JD/resume,
   custom instructions)
4. Tap the mic icon and talk — it transcribes and answers live
5. Everything saves automatically; go back anytime to resume a session

## If you want changes later
- **Reorder provider fallback:** edit `PROVIDER_ORDER` in
  `app/src/main/java/com/example/practiceapp/network/AiOrchestrator.kt`
- **Change cooldown duration:** `COOLDOWN_MS` in the same file
- **Change models:** `ANTHROPIC_MODEL` / `GEMINI_MODEL` / `OPENAI_MODEL`
  constants, same file
- **Colors/branding:** `app/src/main/java/com/example/practiceapp/ui/theme/Theme.kt`
