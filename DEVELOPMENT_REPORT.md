# DEVELOPMENT_REPORT — JARVIS AI (all 12 phases written, NOT yet compiled or device-tested)
Creator: Ryan Futurix · Kotlin + Jetpack Compose · Godot target 4.7 · versionName 0.9.0-rc1

## HONEST STATUS
- Every phase's code is now written, but **no line has ever been compiled, unit-tested, or run on a device**. The authoring sandboxes had
  no Android SDK, no Kotlin compiler and no network. Only a bracket-balance check and a lexer pass were run over the Kotlin files.
- **No APK exists.** Phase 12 delivers the means to build one (GitHub Actions workflow, `BUILD.md`, signing + ProGuard config), not the APK itself.
- Treat everything below as "implemented, unverified". The first job of whoever continues is: build, fix compile errors, run tests, test on a phone.

## What exists (by phase)
- **P1-2** Foundation, navigation drawer (7 destinations), dark/light/system theme (now a setting), Room DB (conversations + messages), streaming chat.
  Added this round: rename, archive/unarchive, pin, delete, search over titles AND messages, JSON export/import (system file picker), Markdown share,
  regenerate, edit-and-resend, text-file attachments (images refused with a clear message), summarize, copy buttons, history trimming to the provider's context size.
- **P3** Models: any API key (OpenAI-compatible / Anthropic / Gemini; keys in EncryptedSharedPreferences, now lazy + self-healing if the Keystore key is lost),
  GGUF import with header inspection, **resumable HTTP download** (pause/resume via Range, progress, storage check, GGUF validation),
  compatibility warnings (RAM vs file size, context vs trained context), inference settings (context, threads, temperature, max tokens),
  **llama.cpp NDK engine**: `app/src/main/cpp/{CMakeLists.txt,llama_jni.cpp}`, `models/Llama.kt` (single shared loaded model, fresh context per answer,
  UTF-8-safe streaming, cancellation, unload on low memory). Built only if `scripts/fetch_llama_cpp.sh` was run.
- **P4** Agent: plan > tool JSON > approval > execute > observe, retry limits, pause/resume/cancel, emergency stop. New: **tasks persist to disk**
  (interrupted ones restored as FAILED), delete/clear, project context injected, approvals auto-DENY after 2 min and raise a notification.
- **P5** Tools: sandboxed file tools (+ `replace_in_file`, `search_text`, `list_backups`, `diff_backup`, `restore_backup`), `open_app`, clipboard, share sheet,
  per-tool switches (permission dashboard in Settings), SAF folder **import/export** (copy a folder in, let the agent edit, copy it back).
- **P6** Projects with instructions, per-project memory and independent file workspace.
- **P7** Godot 4.7 tools: new project, inspect, static validation. `godot_run` is Unsupported on purpose (cannot run Godot on Android).
- **P8** Floating assistant: overlay bubble, compact window, voice in/out (EN/AR), foreground service. New: Agent checkbox (starts a real agent task),
  Stop in the notification cancels the service AND all agent tasks.
- **P9** WhatsApp: `whatsapp_prepare` (prefilled message; user presses Send). Notification reply suggestions now land in an **approval queue**;
  "Approve & send" uses the notification's own Reply action (RemoteInput) and only works if WhatsApp exposes one. No accessibility automation, no auto-send.
- **P10** Memory UI (search/add/delete/export/clear, secrets refused), automation log persisted to a file, rules (notification-triggered only).
- **P11** Hardening done in code: approval timeout, backups per path (no name collisions), startup-lazy encrypted prefs, OOM handling in the local provider,
  trim-memory unloading, size/binary checks on attachments and imports. NOT done: profiling, real-device compatibility matrix.
- **P12** Release plumbing: `.github/workflows/build.yml`, `BUILD.md`, optional signing via `keystore.properties`, `proguard-rules.pro` (R8 disabled by default).

## Files
New: `chat/ContextTrimmer`, `data/ConversationExport`, `memory/MemoryStore`, `models/{Llama,ModelDownloader}`, `agent/TaskHistory`, `tools/{EditTools,SafSync}`,
`ui/screens/MemorySection`, `cpp/*`, `scripts/fetch_llama_cpp.sh`, `proguard-rules.pro`, `.github/workflows/build.yml`, `BUILD.md`, `Phase11Test.kt`.
Rewritten/modified: `JarvisApp`, `Db`, `Contracts`, `Providers`, `ModelManager`, `AgentEngine`, `Automation`, `PermissionManager`, `Tools`, `FloatingService`,
`MainActivity`, `ChatViewModel`, `ChatScreens`, `ModelsScreen`, `AgentScreens`, `AssistantSettings`, `ProjectsScreen`, `app/build.gradle.kts`.

## Dependencies
Compose BOM 2024.09, Material3, Navigation 2.8, Lifecycle 2.8.6, Room 2.6.1 (KSP), security-crypto 1.1.0-alpha06, documentfile 1.0.1, coroutines 1.8.1; AGP 8.5.2, Kotlin 2.0.20, Gradle 8.9, minSdk 26, targetSdk 34, arm64-v8a only.

## Tests (written, NEVER RUN)
GGUF parser, sandbox traversal, agent loop, projects, Godot, shell runner, rule codec, conversation export, context trimming, memory store, line diff, backups,
task history, download resume (local HTTP server), model compatibility. Nothing exists for UI, floating window, voice, SAF, notification reply or the native engine
(these need a device / instrumented tests).

## Known risks / bugs to expect
1. Compile errors anywhere (never built). Most likely spots: Compose API signatures, Room query validation, Kotlin type inference in `FnTool` lambdas.
2. (MITIGATED, still unverified by a build) `fetch_llama_cpp.sh` now checks the tag with `git ls-remote`, falls back to the newest `bNNNN` tag, and greps llama.h for the symbols the JNI needs (exit 2 on mismatch). CI reports whether the APK has the local engine, and uploads native-build.log.
   Original note: `llama_jni.cpp` targets the llama.cpp API with `llama_model_load_from_file`/`llama_init_from_model`/`llama_vocab`. `scripts/fetch_llama_cpp.sh` defaults to tag
   `b5200`, which was NOT verified to exist or to match; if the build fails, adapt the JNI calls to the fetched headers. CPU-only, generic armv8-a (slow, safe).
3. Android 14+ foreground-service/overlay behaviour, SpeechRecognizer availability, and Termux RUN_COMMAND are untested.
4. `usesCleartextTraffic=true` is on so LAN servers (LM Studio, llama.cpp server) work; remove it if you only use HTTPS APIs.
5. Downloads stop if the app is killed (resume works from the `.part` file). Gated Hugging Face models are not supported.
6. Images/audio input, TTS streaming, scheduled automations, accessibility-based UI control, Godot execution: not implemented.
7. Agent has no rollback UI beyond the `diff_backup` / `restore_backup` tools; conversation summaries are manual.

## Decisions
No embedded Linux (Android 10+ W^X), Termux bridge instead · sandbox = app-private workspace + explicit SAF copy · replies are never sent without a click ·
unanswered approvals are denied · one model in memory, one context per answer (low RAM) · R8 off until device-tested.

## Round 13 changes (config only, still never compiled)
- R8 is a switch (`-Pminify=true`); CI builds a minified release as a non-blocking artifact. Default stays OFF until device-tested.
- Still NOT implemented: image/audio input, scheduled automations, Accessibility control, Godot run, background downloads. Deliberately deferred: new features on never-compiled code multiply unknowns (NEXT_PHASE_PROMPT: Step 1 first).

## Round 14 (written, NEVER compiled)
- Background downloads: `models/DownloadService` (foreground, dataSync) is started by `ModelDownloader` via an optional callback; stops itself on DONE/PAUSED/FAILED. If Android kills the app anyway, resume from .part still works. Needs FOREGROUND_SERVICE_DATA_SYNC (added).
- Scheduled automation: `automation/Schedule.kt` (daily agent tasks, inexact AlarmManager alarms, BootReceiver reschedules) + `ScheduleSection` UI in Agent screen + `ScheduleTest`. Tool approvals still required. Android may delay alarms; Doze/battery-optimisation behaviour untested.
- STILL not built: image/audio input, Accessibility control, Godot execution.

## Round 15 (written, NEVER compiled)
- Phone control: `control/JarvisAccessibilityService` + `ControlTools` (screen_read/tap/type/scroll/key/wait), all approval-gated; `CONTROL_PLAYBOOK` added to agent context (WhatsApp/Snapchat/Instagram/Discord/Gmail flows are agent behaviour, NOT hard-coded). Passwords never read/typed. Untested: Android 14 gesture behaviour, apps that block accessibility (banking, some Snapchat screens), node-tree quality per app.
- Image input: API providers (OpenAI-compatible/Anthropic/Gemini) via `Media` + `PendingMedia`; images downscaled to 1280px JPEG; sent with the next message only, not persisted. Audio: Gemini only (inlineData), <8 MB. Local GGUF: still text-only (needs mmproj/llava code in llama_jni.cpp).
- `godot_open` launches the Godot Android editor app; Godot still cannot run inside JARVIS and the workspace is app-private (export via SAF first).


## Round 16 (this session) — Task Verification Engine + Permission states (STILL NOT COMPILED: no Gradle/Kotlin/network in this sandbox)
- `core/Contracts.kt`: `ToolResult.Attempted` and `ToolResult.Blocked` added; `VerifyStatus` enum + `ToolResult.status()` (COMPLETED/ATTEMPTED/FAILED/BLOCKED/UNSUPPORTED).
- `core/Verify.kt` (new, pure): `textShown`, `screenChanged` = evidence checks.
- `control/ControlTools.kt`: `screen_type` now re-reads the screen and returns COMPLETED only if the text is visible, otherwise ATTEMPTED;
  `screen_tap` returns COMPLETED only if the screen changed, otherwise ATTEMPTED.
- `agent/AgentEngine.kt`: user denial/timeout is now BLOCKED (was FAILED); ATTEMPTED does not count as a failure.
- `security/PermissionState.kt` (new): GRANTED/DENIED/REVOKED/NOT_REQUESTED/REQUIRES_SYSTEM_SETTINGS for Accessibility, Overlay, Camera, Mic, Notifications; live OS check each call, so revocation is detected.
- `test/VerifyTest.kt` (new): 8 unit tests. NOT RUN.
- Not done yet: camera capture, mute control, initial permissions setup screen, wiring PermissionStateManager into UI, cross-app task state engine, GitHub/Claude app flows, file library, vault.
