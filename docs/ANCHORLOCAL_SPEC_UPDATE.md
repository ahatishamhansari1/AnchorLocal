# AnchorLocal Spec & Prompt Update — Voice Stack (v2)

> Living engineering update to the original PDF blueprint and execution prompt (kept in Git since the original chat-attached PDF cannot be edited in place).

## Why This Update Was Made

Following an audit of `k2-fsa/sherpa-onnx` `v2.0.4` Android AAR bindings and live release assets against our zero-custom-C++ and 6–8 GB RAM constraints:

| Component | Decision | Verified Size / Runtime RAM | Reason |
| --- | --- | --- | --- |
| **STT (Best Quality — 8–12+ GB RAM)** | **NVIDIA Parakeet TDT 0.6B INT8** (`nemo_transducer`, `v2`/`v3`) | `460–465 MB` archive / `~1.0–1.3 GB` RAM | Natively supported in `sherpa-onnx-2.0.4.aar` via `OfflineTransducerModelConfig`. SOTA ~6% WER with punctuation. |
| **STT (Best Balanced — 6–8 GB RAM)** | **NVIDIA Canary 180M Flash INT8** (`OfflineCanaryModelConfig`) | `146 MB` archive / `~250–350 MB` RAM | Natively supported in `sherpa-onnx-2.0.4.aar`. Multilingual EN/ES/DE/FR, punctuation/caps, fits easily beside a 1.5B Chat LLM. |
| **STT (Ultra-Light Fallback — 4–6 GB RAM)** | **Moonshine Tiny EN INT8** / **Whisper Tiny EN** | `29 MB` / `115 MB` archive | Lowest RAM footprint when running alongside heavier chat models. |
| **VAD** | **Silero VAD INT8** (207 KB) or **TEN VAD** | `0.2 MB` / tiny | Both have native JNI wrappers in `sherpa-onnx-2.0.4.aar`. NVIDIA MarbleNet VAD has **no** native wrapper in `sherpa-onnx-2.0.4.aar` (would require custom C++/JNI, violating Rule 2). |
| **Speaker Diarization** | **Deferred to Phase 3 (Vault voice memos)** | Nemotron-3 INT8: `64 MB` | `sherpa-onnx-nemotron-3-diarization-int8-2026-12-21` exists on GitHub Releases, but `sherpa-onnx-2.0.4.aar` only exposes Pyannote segmentation JNI bindings today. Single-user Push-to-Talk does not need diarization; revisit when AAR adds Nemotron-3 bindings. |
| **TTS** | **Kokoro-82M INT8** | `101 MB` archive | Natural streaming sentence-chunked playback via Jetpack Media3 `ExoPlayer`. |

## Updated Execution Prompt Text (Phase 2 & Phase 3)

- **Phase 2 (Updated):** Offline Push-to-Talk voice (`sherpa-onnx` 16 kHz `AudioRecord` + Silero VAD INT8 / TEN VAD + auto-priority STT preferring **NVIDIA Parakeet TDT 0.6B INT8** → **NVIDIA Canary 180M Flash INT8** → Moonshine Tiny EN → Whisper Tiny EN + Voice Mode short-reply prompt + sentence-chunked Kokoro-82M streaming TTS via Media3). Zero custom C++/JNI.
- **Phase 3 (Note):** Room SQLite Vault (`documents`, `chunks` + FTS5, `entities`, `entity_links` with cascading delete) + `WorkManager` PdfBox/ML Kit OCR ingestion + `ModelManager` embedder swap + Hybrid Retrieval (FTS5 + Kotlin cosine + 1-hop graph + RRF + abstention guard) + expandable "Sources & Graph" X-Ray Drawer. *(Optional voice-memo diarization via NVIDIA Nemotron-3 Diarization INT8 once `sherpa-onnx` Android AAR ships native JNI bindings.)*
