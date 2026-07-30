# Interview Hammer — Architecture

Interview Hammer is an **interview practice** app. Users rehearse answering questions out loud,
see a live transcript, get AI-generated model answers, and review sessions afterwards. Design
decisions below are made in service of that: practice, review, improvement.

## Decision log

### ADR-001 — Rewrite rather than refactor
The previous app (`practice-android/`, package `com.example.practiceapp`) was a working prototype
with no ViewModels, no DI, no persistence layer, and a 20 KB `ChatScreen.kt`. Every module in the
plan would have had to fight that structure. Rewritten at the repository root instead.

`practice-android/` is now dead code that no build touches. It is retained only until deleted
manually and should not be edited.

### ADR-002 — `com.interviewhammer.app` as applicationId
`com.example.*` is permanently rejected by Google Play. Changed before anything depends on it.
Note this makes the new APK a *different app* to Android, so the previous build must be
uninstalled from test devices rather than updated in place.

### ADR-003 — Single Gradle module, layered packages
Clean architecture is enforced by package boundaries, not by Gradle modules:

```
com.interviewhammer.app
├── core/
│   ├── common/         Result and error types, shared utilities
│   └── designsystem/   Theme, typography, shapes, spacing
├── data/               DTOs, DAOs, repository implementations
├── domain/             Models, repository interfaces, use cases
├── feature/            One package per screen: UI + ViewModel
├── di/                 Hilt modules
└── navigation/         Route constants and the nav graph
```

CI is the only build feedback loop available on this project, so 15 module build scripts is a lot
of failure surface for no benefit at the current size. Extraction into `:core:*` / `:feature:*`
remains possible later; the package layout is already shaped for it.

### ADR-004 — OkHttp, not Retrofit
The master spec lists Retrofit. AI provider responses are consumed as server-sent event streams so
that answers render token by token, and Retrofit contributes nothing over a raw OkHttp
`Call` + `BufferedSource` for that. Retrofit's value is declarative typed REST, which this app
barely does. Dropped rather than carried unused.

### ADR-005 — No dynamic colour
Material 3 dynamic colour is deliberately off. The app should look like Interview Hammer on every
device rather than adopting the user's wallpaper. Palette is dark-first with a light counterpart.

### ADR-006 — Vector-only launcher icon
The launcher icon is an adaptive icon built from a vector foreground and a colour background, so
the project carries no rasterised assets at any density. `minSdk` is 26, so `mipmap-anydpi-v26`
covers every supported device.

## Open decisions

### Voice engine and speaker detection (blocks modules 6 and 7)
Android's `SpeechRecognizer` does not expose the raw audio stream, and a second consumer cannot
open the microphone concurrently. Streaming transcription *and* Speaker 1 / Speaker 2 labelling
therefore cannot both be built on it. Three options:

1. **On-device** — `AudioRecord` → VAD → on-device STT (Vosk or whisper.cpp) plus speaker
   embeddings (ECAPA/TDNN via TFLite) clustered to exactly two speakers. No cloud, no per-minute
   cost, works offline. Highest effort; latency on mid-range hardware is the risk.
2. **Cloud streaming STT with diarization** — Deepgram, AssemblyAI, or Google STT v2. Lowest
   effort, best accuracy, low latency. Paid per minute, and audio leaves the device.
3. **Keep `SpeechRecognizer`** and label turns heuristically by silence gaps. Cheapest; speaker
   labels will be wrong often enough to be noise.

Undecided.

## Standing constraints

- **Speaker labels are positional only.** Speaker 1 and Speaker 2. The app must never attempt to
  identify who a real person is, or infer identity from voice.
- **Continuous microphone capture of a two-person conversation requires explicit consent** —
  an in-app consent step and a persistent recording indicator, both for Play policy and because
  recording another party without telling them is unlawful in many jurisdictions.
- **No ads on chat, transcript, interview, or listening surfaces.** Home, settings, history and
  setup only.
- **API keys are user-supplied and stored in `EncryptedSharedPreferences`.** Never committed,
  never hardcoded, never logged.
