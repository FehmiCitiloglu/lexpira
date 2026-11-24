# On-Device AI & Multilingual OCR Capabilities Audit

Date: 2026-11-24

---

## 1. Verified On-Device Capabilities in Repository

| Feature | API / Artifact | Consent Gate | Offline Support | Status & Notes |
|---|---|---|---|---|
| **Language Identification** | `com.google.mlkit:language-id:17.0.6` | `LanguagePreferences.mlKitEnabled` (`GoogleToolsRuntime`) | Yes (bundled model) | Verified |
| **On-Device Translation** | `com.google.mlkit:translate:17.0.3` | `LanguagePreferences.mlKitEnabled` | Yes (per-language downloadable model) | Verified |
| **On-Device Latin OCR** | `com.google.mlkit:text-recognition:16.0.1` | `LanguagePreferences.mlKitEnabled` | Yes (bundled Latin model) | Verified; wired to `PdfDocumentOcrCoordinator` and now also to `PdfView.setOcrProvider(...)` via `ConsentGatedPdfOcrProvider` |
| **Optional Non-Latin OCR Scripts** | ML Kit script recognizers (`CHINESE`, `DEVANAGARI`, `JAPANESE`, `KOREAN`) via runtime class availability check | `LanguagePreferences.mlKitEnabled` + user script preference | Only when corresponding ML Kit artifact is installed/present | `OcrScript` enum (`LATIN`, `CHINESE`, `DEVANAGARI`, `JAPANESE`, `KOREAN`) added to `MlKitLanguageTools`; gracefully reports `UNAVAILABLE` and falls back or informs user rather than bloating APK or adding unverified native `.so` binaries |
| **AICore GenAI Summarization** | `com.google.mlkit:genai-summarization:1.0.0-beta1` | `LanguagePreferences.mlKitEnabled` + explicit `SummaryUi.Preview` | Device-dependent (AICore-supported Pixel/Galaxy flagship devices) | Upgraded in Phase 8: runs `checkFeatureStatus()` (`AVAILABLE | DOWNLOADABLE | DOWNLOADING | UNAVAILABLE`) before user triggers summary and exposes `Flow<LocalSummaryProgress>` with real download percentage (`bytesDownloaded / totalBytesToDownload`) |
| **Offline Lexical Search & Related Notes** | Room SQLite FTS4 (`pdf_page_fts`, `research_chunks_fts`, `research_fts`) + Pure-Kotlin BM25/TF-IDF cosine engine | Always allowed (100% local, zero network) | Yes (zero external dependencies) | Default search & related-notes engine; works with `NoAiProvider` active |
| **Offline Dictionary Packs** | SQLite dictionary packs (`PackValidator` + `DictionaryPackManagerImpl`) | 100% local | Yes | Generalized `PackCapability` & `PackValidator` beyond EN/TR to support all `SupportedLanguages`; removed broken orphaned `app/src/main/assets/dictionary/oewn-en-2025.json` |

---

## 2. Explicit Boundaries
- **No proprietary private Samsung / Galaxy AI APIs** are called.
- **No fabricated on-device LLM claims:** On-device local LLM inference runs either via AICore GenAI Summarization (where supported by hardware) or user-configured local inference servers (Ollama / LM Studio on loopback or explicit LAN).
- **Physical Galaxy Tab S10 Ultra AICore / ML Kit runtime measurements** remain `UNVERIFIED` until executed on physical hardware.
