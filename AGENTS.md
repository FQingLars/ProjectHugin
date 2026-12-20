# AGENTS.md

Project Hugin — a voice-first Android agent harness (Hugin) with an embedded, Android-independent memory engine (Munin) and remote MCP servers.

Status: early implementation. The Gradle build (wrapper 9.9.3, AGP 9.5.3, Kotlin 2.2.10) has `:app` (Android, compileSdk 37.1, minSdk 34, built-in Kotlin, Compose with kotlinx.serialization; main screen with active session and persisted multi-turn text history, settings screen with preset LLM providers and model catalog dropdown + installable MCP plugins + triggers/audio devices, Quick Settings tile, continuous multi-turn voice session service wiring T-One STT + RMS `EndpointDetector` + `LlmRouter` + `McpClient` (all enabled MCP plugins) + Supertonic TTS + `AgentOrchestrator` with queued AudioTrack playback, text-only session history, local `AndroidSystemTools` (mksh shell, system.control, intents) and `HuginAccessibilityService` for gestures/UI control, voice interaction service for headset assistant trigger, session phase state machine, pure-Kotlin agent core in `agent/` (including SSE `LlmRouter` and JSON-RPC `mcp/McpClient`), SQLite Munin runtime in `runtime/HuginRuntime`, ONNX Runtime T-One STT and Supertonic TTS engines plus Piper VITS Russian TTS via local `app/libs/sherpa-onnx-static.aar` in `stt/` and `tts/`) and `:munin` (pure Kotlin/JVM; models, ports, in-memory and SQLite adapters behind `SqlDatabase`, hybrid retriever, ContextAssembler, MCP tool catalog with JUnit 5 tests). No CI yet.

## Architecture

- **Hugin (Android app)**: default assistant via `VoiceInteractionService` / `VoiceInteractionSessionService`; hardware trigger from headphone assistant button. Local STT (T-One, ONNX Runtime / JNI), local TTS (Supertonic 3), OpenAI-compatible LLM router with SSE streaming, MCP client (local in-process tools + remote servers over SSE / Streamable HTTP), Nothing OS–style UI (voice overlay + dashboard).
- **Munin (standalone library)**: L1 persona store (key-value/JSON profile), L2 episodic + vector memory (SQLite + sqlite-vec), L3 working session context with TTL, ContextAssembler, and MCP tools `munin.remember`, `munin.recall`, `munin.update_profile`, `munin.forget`. Must have zero dependencies on Android UI or Bluetooth layers.
- **Remote MCP servers**: Python FastMCP backends (e.g. arXiv `fetch_and_rank`, `download_pdf`), reachable over SSE / Streamable HTTP.

## Layout

- `munin/` — standalone memory library and tests (Kotlin/JVM, no Android dependencies)
- `app/` — Android application (Hugin)
- `mcp/` — remote MCP server backends (`mcp/arxiv/` — FastMCP arXiv server)
- `docs/` — protocol notes and design decisions, not created yet

## Build environment

- Requires JDK 21 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk`); the system default Java 27 is not used by the build.
- Android SDK lives at `~/Android/Sdk` (`compileSdk 37.1`, `build-tools 37.0.0`, `platform-tools`); `local.properties` points to it and is gitignored.

## Build & test commands

- Munin tests: `./gradlew :munin:test`
- Hugin debug APK: `./gradlew :app:assembleDebug`
- Everything: `./gradlew build`
- arXiv MCP tests: `uv run --directory mcp/arxiv pytest`
- Native engine models (not in git, ~580 MB): `scripts/push_models.sh` pushes T-One/Supertonic/Piper into the debug app's `filesDir/models/` (downloads the Piper voice on demand; override `PIPER_VOICE`/`PIPER_ROOT`); instrumented tests skip when models are absent.

Run Gradle with `JAVA_HOME=/usr/lib/jvm/java-21-openjdk`.

CI builds on JDK 21 with Android SDK `platforms;android-37.1` and `build-tools;37.0.0` via `.github/workflows/ci.yml`. Releases are published by `.github/workflows/release.yml` on `v*` tags; release signing reads `HUGIN_RELEASE_STORE_FILE`, `HUGIN_RELEASE_STORE_PASSWORD`, `HUGIN_RELEASE_KEY_ALIAS`, `HUGIN_RELEASE_KEY_PASSWORD` from environment (GitHub secrets).

## Development rules

1. SOLID — sound OOP design
2. DRY — no duplication
3. KISS — keep it simple
4. YAGNI — do not build what is not needed yet
5. SRP — one responsibility per unit
6. Open/Closed — extend without breaking existing code
7. Dependency Inversion — minimize hard coupling
8. Composition — assemble the system from flexible components
9. Separation of Concerns
10. Fail Fast — surface problems as early as possible
11. Measure First — optimize only what matters
12. TDD — write tests for general and edge cases first, then implement
13. TBC — agree on the protocol/contracts before implementation; commit after each successfully completed session

## Design constraints

- Privacy & offline-first voice: audio never leaves the device; STT and TTS run 100% locally.
- Low latency: streaming everywhere (300 ms audio chunks → streaming LLM tokens → sentence-level TTS playback).
- Modularity: strict JSON-RPC / MCP compliance for all tool servers; Munin reusable outside Hugin.
- Regional resilience: cloud LLM and external MCP endpoints must work from Belarus; avoid geo-blocked consumer endpoints (prefer Qwen / OpenCode / self-hosted).

## Conventions for agents

- Before implementing a subsystem, state and agree on its interfaces/protocol (rule 13).
- Keep secrets and API keys out of the repository; pass them via config/environment.
- Do not add Android dependencies to Munin.
