# AnchorLocal

**100% offline, voice-first Android AI assistant** with curated GGUF model management, offline STT/TTS, on-device PDF/OCR Hybrid GraphRAG, radical transparency, and safe cross-app Android Intent actions.

- **Architecture:** Single `:app` Gradle module (Kotlin DSL, Jetpack Compose, Material 3, Room, OkHttp, Media3, AGP 8.13.2 with `useLegacyPackaging = false` for 16 KB page alignment).
- **Pre-built libraries only:** Zero custom C++/JNI/CMake code (`com.llamatik:library-android:1.10.1`, `sherpa-onnx-2.0.4.aar`, Apache-2.0).
- **Voice Spec Update:** See [docs/ANCHORLOCAL_SPEC_UPDATE.md](docs/ANCHORLOCAL_SPEC_UPDATE.md) for the verified NVIDIA Parakeet TDT / Canary 180M Flash / VAD / Diarization matrix.
- **License:** Apache-2.0.

## Package Layout

```text
app/src/main/java/com/anchorlocal/
├── data/      # MemoryInfoProvider, RamFitScorer, PreferencesStore (Room Vault in Phase 3)
├── llm/       # ModelCatalog, ModelStorage, Sha256Verifier, ModelDownloader, StrictOfflinePolicy, ModelManager, LlamatikEngine
├── voice/     # AudioRecord (16 kHz), Silero/TEN VAD, auto-priority STT (Parakeet TDT > Canary 180M > Moonshine > Whisper), Kokoro-82M Media3 TTS
├── rag/       # Reserved for Phase 3 (PdfBox-Android + ML Kit OCR + Hybrid GraphRAG)
├── actions/   # Reserved for Phase 4 (PolicyGate + 5 Intent tools + audit_logs)
├── lan/       # Reserved for Phase 6 (optional OpenAI-compatible LAN offload)
└── ui/        # Jetpack Compose Material 3 (LiveStatusBar, ChatScreen, ModelHubScreen)
```

## Build & Unit Tests

> Note: `app/libs/sherpa-onnx-2.0.4.aar` is gitignored (56 MB). Download it from:
> `https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar`

```bash
./gradlew assembleDebug testDebugUnitTest
```

## Phase Status

- **Phase 1 (Done):** Single `:app` shell, curated `assets/models.json` GGUF downloader (resumable HTTP `Range` + SHA-256 + GGUF header check), local `.gguf` SAF picker, `ModelManager` singleton, `Llamatik` streaming chat, Live Status Bar, Strict Offline Mode toggle.
- **Phase 2 (Done, updated):** Offline Push-to-Talk voice (`sherpa-onnx` `2.0.4` + Silero VAD INT8 / TEN VAD + auto-priority **NVIDIA Parakeet TDT INT8 / Canary 180M Flash INT8** / Moonshine / Whisper STT + Voice Mode short-reply prompt + sentence-chunked Kokoro-82M streaming TTS via Media3).
- **Phase 3 (Next):** Room SQLite Vault (FTS5 + entities + entity_links) + WorkManager PdfBox/ML Kit OCR + Hybrid RRF GraphRAG + Sources & Graph X-Ray Drawer.
- **Phase 4:** 5 safe Android Intent tools + `PolicyGate` + Confirmation Card + append-only `audit_logs`.
- **Phase 5:** Dev-phase benchmark & hardening suite -> lock defaults in `AppConfig.kt` + `docs/BENCHMARK_LOG.md`.
- **Phase 6:** Optional LAN laptop GPU offload + hands-free VAD barge-in with `AcousticEchoCanceler`.
