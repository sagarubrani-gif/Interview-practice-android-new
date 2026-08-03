# Interview Practice — Architecture

Interview Practice is an app for rehearsing interviews. Users practise answering questions out
loud, see a live speaker-labelled transcript, get AI-generated model answers, and review sessions
afterwards. Design decisions below are made in service of that: practice, review, improvement.

## Decision log

### ADR-001 — Rewrite rather than refactor
The previous app (`practice-android/`, package `com.example.practiceapp`) was a working prototype
with no ViewModels, no DI, no persistence layer, and a 20 KB `ChatScreen.kt`. Every module in the
plan would have had to fight that structure. Rewritten at the repository root instead.

### ADR-002 — `com.interviewpractice.app` as applicationId
`com.example.*` is permanently rejected by Google Play. The package also has to match the one
registered in the Firebase console exactly, or auth fails at runtime with an unhelpful error.

### ADR-003 — Single Gradle module, layered packages
Clean architecture is enforced by package boundaries, not by Gradle modules:

```
com.interviewpractice.app
├── core/
│   ├── common/         Result and error types, shared utilities
│   ├── designsystem/   Theme, typography, shapes, spacing
│   └── ui/             Small Compose/platform helpers
├── data/               DTOs, DAOs, repository implementations
├── domain/             Models, repository interfaces, use cases
├── feature/            One package per screen: UI + ViewModel
├── di/                 Hilt modules
└── navigation/         Route constants and the nav graph
```

CI is the only build feedback loop on this project, so many module build scripts would be a lot of
failure surface for no benefit at the current size. Extraction into `:core:*` / `:feature:*`
remains possible later; the package layout is already shaped for it.

### ADR-004 — OkHttp, not Retrofit
The master spec lists Retrofit. AI provider responses are consumed as server-sent event streams so
that answers render token by token, and Retrofit contributes nothing over a raw OkHttp
`Call` + `BufferedSource` for that.

### ADR-005 — No dynamic colour
Material 3 dynamic colour is deliberately off. The app should look like Interview Practice on every
device rather than adopting the user's wallpaper. Palette is dark-first with a light counterpart.

### ADR-006 — Vector-only launcher icon
Adaptive icon built from a vector foreground and a colour background, so the project carries no
rasterised assets at any density.

### ADR-007 — Firebase Auth pinned, no BoM
`firebase-auth:24.2.0` (via Firebase BoM 34.17.0) ships Kotlin **2.3** metadata. A Kotlin compiler
cannot read metadata newer than its own version, so building it against Kotlin 2.0.21 fails with:

```
e: ... firebase-auth-24.2.0-api.jar ... Module was compiled with an incompatible version of
Kotlin. The binary version of its metadata is 2.3.0, expected version is 2.0.0.
```

The BoM is therefore not used at all. A BoM contributes Gradle *constraints*, which raise resolved
versions during conflict resolution — declaring an older version alongside it would have been
silently overridden. `firebase-auth` is pinned directly in the version catalog instead.

This is a stopgap. The real fix is ADR-008.

### ADR-008 — Toolchain upgrade (planned, not yet done)
The project is on Kotlin 2.0.21 / AGP 8.7.3 / Compose BoM 2024.10.01, all roughly two years old.
This will keep colliding with current AndroidX and Firebase releases. Upgrading is not a one-line
change because the pieces are mutually constrained:

| Component | Constraint |
|---|---|
| Hilt | 2.59.2 supports Kotlin metadata up to 2.3.0; does **not** support Kotlin 2.4 |
| Kotlin | 2.3.x is therefore the ceiling until Hilt catches up |
| KSP | Now version-independent; 2.3.x works with Kotlin 2.2+ |
| AGP | Kotlin 2.3.0 supports AGP 8.2.2 through 8.13.0 |
| Compose | BoM needs a matching bump; the compiler is bundled with Kotlin from 2.0 onward |

Deliberately deferred so that it lands as its own change rather than being tangled up with a
feature module — if a combined change breaks, the cause is ambiguous.

### ADR-009 — FBank feature extraction written in-app, not taken from a library

ECAPA-TDNN speaker embedding models do not consume raw audio. They consume **log mel-filterbank
features**: 80 channels, 25 ms frames, 10 ms hop, at 16 kHz. Something has to compute them.

The obvious candidate, `kotlin_speech_features`, was rejected after two problems surfaced:

1. Its published JitPack coordinate (`com.github.MerlynMind:...`) no longer matches its current
   GitHub org (`EmergenceAI`), and the coordinate matching the current URL does not resolve at all.
2. More importantly, it is a single-release community port whose exact framing conventions could
   not be verified against a second source.

Point 2 is the real reason. **A wrong feature pipeline does not fail a build.** It compiles, runs,
and produces plausible-looking embeddings that simply do not discriminate between speakers well.
With CI as this project's only feedback loop, a silent-correctness failure is far more expensive
than a loud one — it would surface only as "speaker matching feels unreliable", with no error
message and no way to isolate which stage was wrong.

So the pipeline is implemented directly in `FBankExtractor.kt` and was validated numerically
before being committed:

- **Against librosa** (a mature, independently written implementation): the mel filter matrices
  agree to a maximum absolute difference of **3e-8**, and filter peak positions match exactly.
- **Against physical ground truth** (which depends on no other implementation): pure tones at 200,
  440, 1000, 2000, 4000 and 6000 Hz each land in exactly the mel channel the mel scale predicts,
  6/6 with zero error, and peak channel rises monotonically with frequency.
- **Float32 precision**: worst-case log-energy error versus float64 is **2.8e-6**.
- Plus shape correctness across signal lengths, silence producing no NaN/inf, determinism, and
  distinct signals producing distinct features. 14 checks, all passing.

One bug was caught by this process that would otherwise have shipped silently: the first
implementation snapped mel filter edges onto integer FFT bin indices with `floor()`. That
quantises every filter's shape and cost ~4% correlation against librosa across the whole bank.
Interpolating the triangular weights against each bin's true centre frequency fixed it. That error
was invisible to inspection and would never have failed a build.

## Open decisions

### Speaker detection approach (modules 6 and 7)
Decided: **fully on-device**, with per-session voice enrolment.

Android's `SpeechRecognizer` does not expose the raw audio stream and a second consumer cannot open
the microphone concurrently, so it cannot support transcription and diarization simultaneously.
`AudioRecord` is used instead and the PCM buffer is fanned out to two consumers:

```
AudioRecord (16 kHz mono PCM)
  ├─→ Vosk STT                          → streaming transcript
  └─→ VAD → FBank → ECAPA-TDNN (ONNX)   → cosine match vs. enrolled A/B → Speaker 1 / Speaker 2
```

Both participants record a short enrolment sample at session start, which is far more accurate than
blind clustering. The current interviewer is selected explicitly in the UI, with a swap control for
when roles are traded, so only the interviewer's utterances are treated as questions.

**STT engine: Vosk** (`com.alphacephei:vosk-android`), chosen over whisper.cpp because a Maven
`.aar` is materially lower-risk than a native build step for a project with no local Android
environment to debug a broken build from. Model downloaded on first use, not bundled.

**Embedding model: ECAPA-TDNN via ONNX Runtime Mobile** — Wespeaker's `voxceleb_ECAPA512_LM.onnx`
(~25 MB), also downloaded at runtime. Features fed to it come from `FBankExtractor` (ADR-009).

**Still unverified:** end-to-end speaker matching accuracy with two real voices. The feature
pipeline is numerically validated and the model is a published, trained artifact, but whether
matching is reliable in practice — across real room acoustics, phone microphones, and two
particular speakers — can only be established by device testing.

## Standing constraints

- **Speaker labels are positional only.** Speaker 1 and Speaker 2. The app must never attempt to
  identify who a real person is, or infer identity from voice.
- **Continuous microphone capture of a two-person conversation requires explicit consent** — an
  in-app consent step and a persistent recording indicator, both for Play policy and because
  recording another party without telling them is unlawful in many jurisdictions.
- **No ads on chat, transcript, interview, or listening surfaces.** Home, settings, history and
  setup only.
- **AI provider API keys are user-supplied** and stored in `EncryptedSharedPreferences`. Never
  committed, never hardcoded, never logged.
- **`google-services.json` is committed deliberately.** It is client configuration that ships
  inside every APK, not a secret. Firebase security comes from Auth rules and Security Rules; the
  API key is restricted by package name and signing certificate in Google Cloud Console.
