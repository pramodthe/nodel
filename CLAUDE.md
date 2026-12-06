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

- **arm64-v8a only**, minSdk 31, and the models need a real Snapdragon phone (Qwen runs on the NPU through Qualcomm GenieX). There is no emulator path. Tested on a realme GT 7 Pro (Snapdragon 8 Elite, ColorOS) over USB (`adb`).
- GenieX loads its plugins from the extracted native-library folder, so `jniLibs.useLegacyPackaging = true` must stay; without it Qwen fails to load ("plugin not found"). The debug APK is about 250 MB, mostly Qualcomm's NPU runtime.
- The phone's model (Qwen3.5-4B GGUF, 2.6 GB) is downloaded by the app at onboarding (or You → The AI on this phone, or the model lab's "Download Qwen"); it is never in the APK.
- There is no Firebase. A `google-services.json` in `app/` is ignored.
- **relate-memory** (the memory library, the author's own: `github.com/pramodthe/relate-memory`) comes as pinned Maven packages (`io.github.pramodthe:relate-memory-android` / `-adk`, 0.2.0) from that repo's `maven` branch. To build against a local checkout, set in `local.properties`:
  - `relateMemory.dir=<repo>/kotlin` → composite build replacing the android and adk modules (run `kotlin/scripts/build-relate-android.sh` there once; needs NDK r30, rustup, cargo-ndk);
  - or `relateMemory.coreRepo=<folder>` + `relateMemory.coreVersion=<ver>` → swap only the pure-Kotlin core.
- Room schemas are exported to `app/schemas/` (two databases: `Brain2Database`, `LoopDatabase`).

### Driving the app over adb

Debug builds take extras on `MainActivity` (handled in `app/src/debug/java/app/brain2/DebugHooks.kt`; the release source set has an empty `DebugHooks`). Results go to logcat, tags `Brain2`, `Brain2Debug`, `Brain2Memory`, `Brain2Llm`.

```bash
adb shell am start -n app.brain2/.MainActivity --es ask "'Who is Priya?'"   # ask the assistant
adb shell am start -n app.brain2/.MainActivity --es screen ledger           # open a screen
adb shell am start -n app.brain2/.MainActivity --es spike hello             # load Qwen and ask it (and the cloud, with a key) one word
adb shell am start -n app.brain2/.MainActivity --es spike b14               # phone-actions benchmark (spike/ folder; also b16)
adb shell am start -n app.brain2/.MainActivity --ez memory_dump true        # memory's sources and how many parts wait to be learned
adb shell am start -n app.brain2/.MainActivity --ez demo_fill true          # load Maya's synthetic demo data
```

If Nodel is already open, `am start` may only bring it to the front without delivering the extras: `adb shell am force-stop app.brain2` first. The full list of hooks (memory add/dump/forget, gold sets, graph export, check-in loop controls, wipe) is in the KDoc at the top of `DebugHooks.kt`. Benchmark summaries are committed under `bench/results/`; raw device output under `raw/` is ignored.

**Memory gold set.** `--es memory_gold nano` (the phone's model) or `cloud` learns the 28-message gold set from relate-memory's `evals/extractors.py`: push it first as `gold.json` (a JSON list of `{"name", "messages"}`) to `/sdcard/Android/data/app.brain2/files/`, then pull `brain2_<how>_results.json` and score it with that script's `score()`. Qwen scored 0.52 facts F1 (Gemini Nano 0.37, cloud Gemini 0.90).

**Long runs on the phone.** Sustained Qwen work heats the phone (about 44 °C while charging) and ColorOS then sends Nodel to the background, slows it or freezes it. Run benchmarks and backlogs with the phone unplugged and cool, Nodel on screen (`adb shell svc power stayon usb`, and `svc power stayon false` afterwards).

## Architecture

One Android app, no server. State lives in two places on the phone: a **Room database** (notes, documents, to-dos, audit log, privacy ledger, health log, job queue) and a **context graph** (`memory.rl`, an embedded Relate graph file managed by relate-memory, queryable in Cypher). Without a cloud key nothing leaves the phone; with one, only sealed model requests do.

**Wiring.** `AppGraph.kt` builds everything (database, queue, models, memory); `MainActivity.kt` holds navigation and the launch extras. Code is packaged by feature under `app/src/main/java/app/brain2/`. `core/` must not import any feature package: `CoreImportsTest` reads the sources and fails the build if it does. Each feature keeps its prompts, answer schema and model calls in one `*Model.kt` file next to its code.

**Capture → memory.** Anything captured is saved first, then processed by a durable Room job queue (`pipeline/ProcessingQueue`) that survives process death and backs off when the model is busy: OCR, chunking, EmbeddingGemma embeddings. Every note and document is a **source** of the graph (`memory/sources/SourceSync`): added at once, then learned a part at a time, one Qwen call per part (about 35 s); editing a note re-learns it, deleting it forgets only the facts it taught. Learning runs in the foreground drainer while Nodel is open, and in `SourceLearnWorker`, which goes foreground (with a notification) when started while the app is visible so it can finish the backlog in the background. A model proposes entities and facts; `memory/ExtractionCleanup` then drops pronoun names, facts whose quote is negated, and facts about the user whose quote shows someone else acting; relate-memory keeps a fact only if its type is in the ontology and its evidence quote is found in the source's exact text. What may be stored is relate-memory's ontology (`docs/ontology.md`); the whole flow is in `docs/extraction-pipeline.md`.

**Ask.** `chat/ChatViewModel` sends each message through `agent/Router` (rules first, then Qwen) to one agent:
- memory: a known person goes straight to the graph (a person card); otherwise the memory agent answers on the phone (Qwen, no tools) by default, or, with a key and cloud memory on, `memory/adk/AdkMemoryAgent` (a Google ADK for Kotlin `LlmAgent` over relate-memory's ADK memory service: preloaded recall + memory tools + `find_documents`, at most 3 tool rounds, last 6 turns). It falls back to an on-phone hybrid search over note pieces (`retrieval/`) with `[n]` citations;
- device: `agent/device/` (rules → FunctionGemma via LiteRT-LM if the model file is present → Qwen; a validator, tiers and undo);
- tasks (notes, to-dos), health (`health/`, code + Qwen), general (`agent/general/`).
- `agent/loop/` is the background check-in loop and "Think ahead" (cloud only).

**Privacy layer: the one way out.** Every cloud request carrying user text must go through `core/privacy`: cloud calls accept only a `CloudPayload`, whose constructor is private, and `CloudPayload.seal()` is the only way to make one. It replaces names with tokens (names come from the graph plus the names Qwen lists on the phone), drops health lines (`HealthGuard`), and runs leak checks that **block** the request on failure. The ADK agent's requests go through `PrivateModel`, which seals the same way. Every request is written word for word to the privacy ledger. Health notes are learned only by Qwen on the phone. Do not add a cloud call that bypasses these.

**Models.** All model calls go through `core/ai/AiClient`: Qwen3.5-4B on the phone (`LocalLlm`, GenieX, NPU → GPU → CPU, an 8,192-token context, one call at a time, about 14 tokens/s, a time limit per call, and the native stream stopped when a call is cancelled) for all raw text, and Fireworks (`Fireworks`, OpenAI-compatible, the user's own key saved in You) only for a sealed `CloudPayload` or a meal photo. Typed answers are `@Serializable` classes with `core/ai`'s own `@Generable`/`@Guide` annotations; `Schema` turns them into a GBNF grammar (a `@Guide` starting "One of: a, b, c" becomes a closed choice) plus field instructions, so a model can only write JSON of that shape. Qwen reads text only: photos are sorted by ML Kit (OCR + image labels, `capture/PhotoModel`), and a meal photo is estimated by the cloud model or from the user's words. The ADK agents use ADK's OpenAI client pointed at Fireworks (`PrivateModel.fireworks`). Web search and the evening look-ahead are off (`WEB_SEARCH_AVAILABLE`: no search tool without Gemini).

**Export.** You → Export my memory (`memory/MemoryExport.kt`, debug hook `--es memory_export only|all`) writes a fresh `.rl` file with only the live graph, built node by node through Relate, because Relate keeps deleted data in a file's free space; "memories only" drops notes' full text and vectors (`NOTE_TEXT`). `docs/memory-on-laptop.md` has the tested laptop queries and the read-only MCP setup.

**UI.** Jetpack Compose with tokens in `core/ui/Theme`; generative cards are A2UI v0.9 surfaces (`genui/`). The Memory screen shows relate-memory's own graph viewer in a WebView with network loads blocked, restyled by `GraphSkin`.

Longer reading: `README.md` (very long; Architecture, The models, Setup, Project layout and Status sections), `spec/requirements.md`, `spec/design.md`, `spec/agent-architecture.md`, `spec/agent-v2.md` (the context graph and the ADK agent; the specs predate the switch from Gemini to Qwen). `spec/tasks.md`, `spec/strategy.md`, `docs/devpost.md` and `docs/video-script.md` are private and git-ignored; keep them out of commits.

## Working here

- Nodel is the hackathon entry; before committing or pushing, check which branch is checked out. `main` is the published app; work can happen on a feature branch (e.g. `upgrade`) and fast-forward `main`.
- Synthetic demo data only: the persona is Maya (`testdata/maya/`, `demo/`). Never put real personal data in code, tests or fixtures.
- Writing style in code comments, KDoc and docs is plain, short English that says what something does and why, with honest limits stated. Match it. In the README, say which results were measured on this build and which were measured earlier with Gemini.
