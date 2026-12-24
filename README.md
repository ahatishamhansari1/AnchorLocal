# AnchorLocal

**100% offline, voice-first Android AI assistant** with curated GGUF model management, offline STT/TTS, on-device PDF/OCR Hybrid GraphRAG, radical transparency, and safe cross-app Android Intent actions.

- **Architecture:** Single `:app` Gradle module (Kotlin DSL, Jetpack Compose, Material 3, Room, OkHttp, Media3, AGP 8.13.2 with `useLegacyPackaging = false` for 16 KB page alignment).
- **Pre-built libraries only:** Zero custom C++/JNI/CMake code (`com.llamatik:library-android:1.10.1`, Apache-2.0).
- **License:** Apache-2.0.

## Package Layout

```text
app/src/main/java/com/anchorlocal/
├── data/      # MemoryInfoProvider, RamFitScorer, PreferencesStore (Room Vault in Phase 3)
├── llm/       # ModelCatalog, ModelStorage, Sha256Verifier, ModelDownloader, StrictOfflinePolicy, ModelManager, LlamatikEngine
├── voice/     # Reserved for Phase 2 (sherpa-onnx STT/VAD/Kokoro-82M TTS via Media3)
├── rag/       # Reserved for Phase 3 (PdfBox-Android + ML Kit OCR + Hybrid GraphRAG)
├── actions/   # Reserved for Phase 4 (PolicyGate + 5 Intent tools + audit_logs)
├── lan/       # Reserved for Phase 6 (optional OpenAI-compatible LAN offload)
└── ui/        # Jetpack Compose Material 3 (LiveStatusBar, ChatScreen, ModelHubScreen)
```

## Build & Unit Tests

```bash
./gradlew assembleDebug testDebugUnitTest
```

## Phase Status

- **Phase 1 (Current):** Single `:app` shell, curated `assets/models.json` GGUF downloader (resumable HTTP `Range` + SHA-256 + GGUF header check), local `.gguf` SAF picker, `ModelManager` singleton (exclusive Chat/Embedding invariant + `onTrimMemory()`), `Llamatik` streaming chat, Live Status Bar (Model, Free RAM, TTFT, tok/s), and Strict Offline Mode interceptor toggle.
- **Phase 2:** Offline Push-to-Talk voice (`sherpa-onnx` + Silero VAD + Moonshine/Whisper STT + Kokoro-82M TTS via Media3).
- **Phase 3:** Room SQLite Vault (FTS5 + entities + entity_links) + WorkManager PdfBox/ML Kit OCR + Hybrid RRF GraphRAG + Sources & Graph X-Ray Drawer.
- **Phase 4:** 5 safe Android Intent tools + `PolicyGate` + Confirmation Card + append-only `audit_logs`.
- **Phase 5:** Dev-phase benchmark & hardening suite -> lock defaults in `AppConfig.kt` + `docs/BENCHMARK_LOG.md`.
- **Phase 6:** Optional LAN laptop GPU offload + hands-free Silero VAD barge-in with `AcousticEchoCanceler`.
