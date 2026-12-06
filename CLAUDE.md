# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Nodel ("a node for your noodle"; called Brain2 until December 2026) is a private second brain for Android (Kotlin, Jetpack Compose), the author's entry for the **Relate by Neo4j Hackathon 2026**. One Gradle module, `:app`. The old name stays in code on purpose: the application ID `app.brain2` (changing it would make Android treat it as a new app and lose the phone's data), class names (`Brain2Database`, `Brain2Theme`…), log tags (`Brain2Memory`…), settings keys and file names (`brain2.db`). User-visible text says Nodel; the rules accept "Hey Nodel" and "Hey Brain2".

## Build, test, run

Gradle needs JDK 21 (e.g. Homebrew's `openjdk@21`):

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :app:installDebug                 # build and install on the USB phone
./gradlew :app:assembleRelease              # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest            # JVM unit tests (app/src/test)
./gradlew :app:testDebugUnitTest --tests 'app.brain2.agent.RouterRulesTest'            # one class
./gradlew :app:testDebugUnitTest --tests 'app.brain2.agent.RouterRulesTest.someMethod' # one test
./gradlew :app:connectedDebugAndroidTest    # on-phone tests (app/src/androidTest, e.g. SourceEvidenceTest)
```

There is no lint or formatter task configured; `kotlin.code.style=official`.

- **arm64-v8a only**, minSdk 31, and the models need a real Snapdragon phone (LFM3 runs on the NPU through llama.cpp). There is no emulator path. Tested on a realme GT 7 Pro (Snapdragon 8 Elite, ColorOS) over USB (`adb`).
- **Before the first build, run `scripts/fetch-llama-android.sh`**: it puts llama.cpp's Snapdragon Android build (release b13024, stripped, 37 MB) into `app/src/main/jniLibs/arm64-v8a/`, which is not in git. The NPU loads its half of llama.cpp (`libggml-htp-vNN.so`) from the extracted native-library folder, so `jniLibs.useLegacyPackaging = true` must stay.
- **The engine.** Each model runs as llama.cpp's server inside an app process of its own (`core/ai/engine`): a foreground service declared with `android:process` (`:llm` for LFM3, `:d1` for d1, `:embed` for LFM2.5-Embedding, `:omni` for LFM3-Omni (the text in photos and PDF pages, voice) and `:vl` for LFM3-VL (meal photos), which each start when needed and stop after 90 s idle; both share `core/ai/MediaModel`), where `app/src/main/cpp/server_bridge.cpp` calls the server library in-process, because a separate program may not load the NPU's vendor library. Nodel reaches it on 127.0.0.1 with a key made at each start; stopping it ends its process. The engine ends itself when Nodel's main process is gone. Its log: `adb shell run-as app.brain2 cat files/engine-llm.log` (`engine-d1.log`, `engine-embed.log`, `engine-omni.log`, `engine-vl.log`). Running three language-sized models at once heated the phone to a battery temperature of 52 °C: keep it to two (the embedder is small). `Brain2Application` starts the app only in the main process.
- The models are downloaded by the app, never in the APK: at onboarding LFM3-1.7B and d1-2B (GGUF Q8_0, 1.8 GB each, `LiquidAI/LFM3-1.7B-GGUF`, `LiquidAI/d1-2B-GGUF`) and LFM3-Omni-2B (4-bit Q4_0 plus its Q8_0 image and audio part, 1.5 GB, `LiquidAI/LFM3-Omni-2B-GGUF`) together, and LFM2.5-Embedding (380 MB); LFM3-VL-2B (2 GB with its image part, `LiquidAI/LFM3-VL-2B-GGUF`) is optional. Each also has a download row in You → The AI on this phone (`core/ai/ModelInstaller`, resumable). All five are under the LFM Open License v1.0. On the reference phone every Liquid model is already in LFM Lab's folder (`/sdcard/Android/data/dev.lfmlab/files/models/`): copy one into Nodel with `adb shell "cat <lab file> | run-as app.brain2 sh -c 'cat > files/models/<name>'"` instead of downloading it.
- No Google model reads text or speech: LFM3-Omni reads photos and PDF pages (`pipeline/OcrWorker`; without it they wait, unread, and learning doesn't wait for them) and writes down voice notes and speech to Ask (`capture/Transcriber`, `chat/VoiceInput`: it records until a pause, then transcribes). ML Kit's bundled image labeller still tells a meal photo from anything else (`capture/PhotoModel`).
- **Live mode** (`live/`): `LiveSession` listens (a voice detector that follows the room's noise), LFM3-Omni writes the turn down, Ask's own `ChatViewModel` answers it (so it appears in Ask too), `LiveReplies` turns the finished turn into a short spoken line, and LFM3-Omni speaks it through llama.cpp's `/tts` (24 kHz PCM, streamed; first sound about 0.1 s). With the camera on (CameraX), a question about what it sees goes to LFM3-Omni with the preview's picture. `ChatWithVisor` puts a small `ChatVisor` in the middle of Ask's header (Nodel's face: it replaces the title, and its eyes show what Nodel is doing); tapping it grows it in place into the wide Live visor, which floats over the conversation (see-through glass) with Back floating over it. `ChatVisor` draws `art/nodel/visor.svg` (PR #3) from its own path data, scaled evenly by the width with any extra height taken at the lens's straight middle (`Fit`), so corners and hinges never stretch; white eyes behind the glass follow the mood (`VisorMood`), a finger, typing and the voice. `--es spike speak` checks the speech; `--es spike live` runs Live end to end from recorded requests in `files/live/` (bench/results/live). While Live is on (`LiveActivity`), memory learning waits: next to it on the NPU, Live's speech stuttered. A recording in which nobody speaks comes back as "(no speech)" and is dropped, so room noise isn't turned into a message.
- There is no Firebase. A `google-services.json` in `app/` is ignored.
- **relate-memory** (the memory library, the author's own: `github.com/pramodthe/relate-memory`) comes as a pinned Maven package (`io.github.pramodthe:relate-memory-android`, 0.2.0) from that repo's `maven` branch. To build against a local checkout, set in `local.properties`:
  - `relateMemory.dir=<repo>/kotlin` → composite build replacing the android module (run `kotlin/scripts/build-relate-android.sh` there once; needs NDK r30, rustup, cargo-ndk);
  - or `relateMemory.coreRepo=<folder>` + `relateMemory.coreVersion=<ver>` → swap only the pure-Kotlin core.
- Room schemas are exported to `app/schemas/` (two databases: `Brain2Database`, `LoopDatabase`).

### Driving the app over adb

Debug builds take extras on `MainActivity` (handled in `app/src/debug/java/app/brain2/DebugHooks.kt`; the release source set has an empty `DebugHooks`). Results go to logcat, tags `Brain2`, `Brain2Debug`, `Brain2Memory`, `Brain2Llm`.

```bash
adb shell am start -n app.brain2/.MainActivity --es ask "'Who is Priya?'"   # ask the assistant
adb shell am start -n app.brain2/.MainActivity --es screen ledger           # open a screen
adb shell am start -n app.brain2/.MainActivity --es spike hello             # load the phone's model and ask it one word
adb shell am start -n app.brain2/.MainActivity --es spike cancel            # cancel a long generation and log how many tokens the engine wrote
adb shell am start -n app.brain2/.MainActivity --es spike b14               # phone-actions benchmark: pipeline, LFM3 alone, d1 + LFM3 (spike/ folder; also b14-d1, b16 documents, router, vision for meal photos, voice for voice notes: push clips to files/voice/ as name.wav + name.txt)
adb shell am start -n app.brain2/.MainActivity --ez memory_dump true        # memory's sources and how many parts wait to be learned
adb shell am start -n app.brain2/.MainActivity --ez demo_fill true          # load Maya's synthetic demo data
```

If Nodel is already open, `am start` may only bring it to the front without delivering the extras: `adb shell am force-stop app.brain2` first. The full list of hooks (memory add/dump/forget, gold sets, graph export, check-in loop controls, wipe) is in the KDoc at the top of `DebugHooks.kt`. Benchmark summaries are committed under `bench/results/`; raw device output under `raw/` is ignored.

**Memory gold set.** `--es memory_gold nano` learns the 28-message gold set with the phone's model from relate-memory's `evals/extractors.py`: push it first as `gold.json` (a JSON list of `{"name", "messages"}`) to `/sdcard/Android/data/app.brain2/files/`, then pull `brain2_<how>_results.json` and score it with that script's `score()`. With LFM3 + d1 (`LfmExtraction`) it scores 0.79 facts F1 (0.80 on a held-out set), at 4.5 s per message; LFM3 alone scored 0.22, Qwen3.5-4B 0.52. Every extraction prompt and model answer of a gold run goes to `brain2_nano_trace.jsonl`. `bench/extraction/` has the held-out set, the variants tried and how to run them from a laptop (`summary.md`).

**Long runs on the phone.** Sustained model work heats the phone (about 44 °C while charging) and ColorOS then sends Nodel to the background, slows it or freezes it. Run benchmarks and backlogs with the phone unplugged and cool, Nodel on screen (`adb shell svc power stayon usb`, and `svc power stayon false` afterwards). Benchmarks that capture notes (B16 documents) also need the phone unlocked: sorting a capture runs only in the foreground drainer, so behind the lock screen nothing is sorted. B14, the router and vision benchmarks call the models directly and run locked.

## Architecture

One Android app, no server. State lives in two places on the phone: a **Room database** (notes, documents, to-dos, audit log, privacy ledger, health log, job queue) and a **context graph** (`memory.rl`, an embedded Relate graph file managed by relate-memory, queryable in Cypher). Nothing the user writes leaves the phone: every model runs on it, and the network is used only to download the models.

**Wiring.** `AppGraph.kt` builds everything (database, queue, models, memory); `MainActivity.kt` holds navigation and the launch extras. Code is packaged by feature under `app/src/main/java/app/brain2/`. `core/` must not import any feature package: `CoreImportsTest` reads the sources and fails the build if it does. Each feature keeps its prompts, answer schema and model calls in one `*Model.kt` file next to its code.

**Capture → memory.** Anything captured is saved first, then processed by a durable Room job queue (`pipeline/ProcessingQueue`) that survives process death and backs off when the model is busy: reading photos and PDFs (LFM3-Omni), chunking, embeddings (LFM2.5-Embedding). Every note and document is a **source** of the graph (`memory/sources/SourceSync`): added at once, then learned a part at a time, one LFM3 call per part (about 6 s for a short part); editing a note re-learns it, deleting it forgets only the facts it taught. Learning runs in the foreground drainer while Nodel is open, and in `SourceLearnWorker`, which goes foreground (with a notification) when started while the app is visible so it can finish the backlog in the background. `memory/LfmExtraction` learns a message: LFM3 lists the entities and preferences (a grammar allows only words of the message or names memory knows, and exact quotes), code lists every fact relate-memory's ontology allows between them, and d1 answers yes or no to each (and to whether each current fact ended); without d1 one LFM3 call extracts everything (much worse). `memory/ExtractionCleanup` then drops pronoun names, facts whose quote is negated, and facts about the user whose quote shows someone else acting; relate-memory keeps a fact only if its type is in the ontology and its evidence quote is found in the source's exact text. What may be stored is relate-memory's ontology (`docs/ontology.md`); the whole flow is in `docs/extraction-pipeline.md`.

**Ask.** `chat/ChatViewModel` sends each message through `agent/Router` (rules first, then d1 choosing among `RouterPrompts.helpers`; LFM3 without d1) to one agent:
- memory: a known person goes straight to the graph (a person card); otherwise the memory agent (`memory/MemoryAgent`: relate-memory's own `Agent`, LFM3, no tools) answers on the phone. It falls back to an on-phone hybrid search over note pieces (`retrieval/`) with `[n]` citations;
- device: `agent/device/` (rules → d1 chooses the action among `DevicePrompts.TOOLS` and any closed choice it has (`DevicePrompts.OPTIONS`: play or pause, on or off, which settings page), and LFM3 fills in the free fields with its grammar narrowed to that action → without d1, LFM3 alone; a validator, tiers and undo);
- tasks (notes, to-dos), health (`health/`, code + LFM3), general (`agent/general/`).
- `agent/loop/` is the background check-in loop: rule-based follow-ups for appointments in documents and prescription repeats.

**Privacy: nothing goes to a cloud.** There is no cloud model and no sealing: the cloud tier (Fireworks, Google ADK, the name-hiding `CloudPayload` and its leak checks) was removed in December 2026, when Nodel moved to LFM models on the phone only. The privacy ledger (`LedgerItem`, the "What left this phone" screen) stays, empty: a future network feature (e.g. a web search) must write each request to it word for word. The router reads the names memory knows (`memory/KnownNames`) to send questions about them to memory.

**Models.** Embeddings come from `core/ai/LfmEmbedder` (LFM2.5-Embedding-350M, 1,024 numbers, "document: "/"query: " prefixes, about 23 ms a note on the NPU); memory's file is tied to its embedder, so after a change of embedder `Brain2Memory` keeps the old file as `memory-before-<time>.rl` and starts a new one (notes are learned again). **Models.** All model calls go through `core/ai/AiClient`: Liquid's d1-2B decision model (`Decider`: yes/no and choice questions answered with probabilities in one pass, no text; `files/models/d1-2B-Q8_0.gguf`) and LFM3-1.7B on the phone (`LocalLlm`, over HTTP to the engine: NPU → CPU, an 8,192-token context, one call at a time, about 24 tokens/s, a time limit per call, and a cancelled call closes its connection so the engine stops generating; LFM3's leftover `</think>` is stripped) for everything. Typed answers are `@Serializable` classes with `core/ai`'s own `@Generable`/`@Guide` annotations; `Schema` turns them into a GBNF grammar (a `@Guide` starting "One of: a, b, c" becomes a closed choice) plus field instructions, so a model can only write JSON of that shape. Photos are sorted by ML Kit (OCR + image labels, `capture/PhotoModel`); documents are read from their OCR text by LFM3, with receipt totals and appointments taken by rules (`pipeline/DocReader`). A meal photo is read by LFM3-VL-2B (`core/ai/LocalVlm`, optional); without it the meal is estimated from the user's words. There is no web search: the general agent says it can't see live data.

**Export.** You → Export my memory (`memory/MemoryExport.kt`, debug hook `--es memory_export only|all`) writes a fresh `.rl` file with only the live graph, built node by node through Relate, because Relate keeps deleted data in a file's free space; "memories only" drops notes' full text and vectors (`NOTE_TEXT`). `docs/memory-on-laptop.md` has the tested laptop queries and the read-only MCP setup.

**UI.** Jetpack Compose with tokens in `core/ui/Theme`; generative cards are A2UI v0.9 surfaces (`genui/`). The Memory screen shows relate-memory's own graph viewer in a WebView with network loads blocked, restyled by `GraphSkin`.

Longer reading: `README.md` (very long; Architecture, The models, Setup, Project layout and Status sections) and `docs/`. The design specs in `spec/` (requirements, design, agent architecture, agent-v2, tasks, strategy) are private and git-ignored, kept only on the author's machine and written for the earlier version built on Google's models; so are `docs/devpost.md` and `docs/video-script.md`. Keep them out of commits.

## Working here

- Nodel is the hackathon entry; before committing or pushing, check which branch is checked out. `main` is the published app; work can happen on a feature branch (e.g. `upgrade`) and fast-forward `main`.
- Synthetic demo data only: the persona is Maya (`testdata/maya/`, `demo/`). Never put real personal data in code, tests or fixtures.
- Writing style in code comments, KDoc and docs is plain, short English that says what something does and why, with honest limits stated. Match it. In the README, say which results were measured on this build and which were measured earlier with Google's models.
