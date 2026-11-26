# Lexpira / Tomevo — Privacy Review

**Date:** 2026-11-26
**In-App Policy Source:** `app/src/main/assets/legal/privacy.txt`
**Published Policy URL:** `https://fehmicitiloglu.github.io/tomevo-privacy-policy/`

---

## 1. Data-Flow Verification Matrix

| Feature / Subsystem | Default State | Network Activity | Data Transmitted (If Explicitly Enabled) | Verified Guardrail |
|---|---|---|---|---|
| **Core Reading, Ink, Annotations, Research Notebook, FSRS-6** | Enabled (offline) | **None** | None — 100% app-private Room DB + `filesDir` | Verified offline operation; zero telemetry/ad/analytics SDKs |
| **Google ML Kit (OCR, Language ID, Translate)** | **OFF** | Model download & Google ML Kit SDK diagnostics only after opt-in | Input text/images processed on-device; SDK diagnostics disclosed in `privacy.txt` | `MlKitInitProvider` stripped from manifest; separate opt-in consent dialog enforced across `TranslationViewModel`, `HoverTranslationOrchestrator`, `RegionOcrSheet`, and `SettingsScreen` |
| **ML Kit GenAI Summarization (AICore / Gemini Nano)** | **OFF** | Optional model download after runtime check + confirmation | Selected English passage (401–12,000 chars) processed on-device; zero cloud fallback | `LocalSummaryService.checkAvailability()` + explicit consent |
| **External / BYOK AI Providers (EVREN, OpenAI, Anthropic, Gemini, Ollama/LM Studio, Custom)** | **OFF (`"disabled"`)** | Only on explicit user action | Bounded selection/context (respecting `contextLengthChars` and `sendSelectedTextOnly`), cropped image (`<= 1 MiB` with mandatory `VisionConsentDialog`), or retrieved RAG chunks with explicit confirmation. **Whole PDFs are never silently uploaded.** | `AiFallbackPolicy` defaults to `DISABLED`; `LOCAL_ONLY` blocks cloud fallback; `rememberConsent` defaults to `false`; deleting a PDF clears `ai_response_cache` for that document |
| **Remote Bibliography Lookup (Crossref / arXiv / OpenAlex)** | User-triggered only | Only on explicit button tap | **DOI / arXiv ID only** (verified by `RemoteMetadataResolverTest` — never sends PDF text) | Preview & explicit save confirmation dialog |
| **Optional Web Lexical Lookup (Wiktionary / Free Dictionary / Wikipedia)** | **OFF** | Only when opted in or explicitly tapped | Headword/term only over HTTPS | Disclosed in `privacy.txt` & `AiSettingsScreen` |
| **In-App AI Content Flagging (Phase 10)** | Available on all AI outputs | **None by default** | Stores redacted metadata locally (`surface`, `providerId`, `modelId`, `category`, redacted note). Optional sharing opens Android Sharesheet only on explicit tap. **Never attaches private PDF content or API keys.** | `AiContentFlagStoreTest`, `AccessibilityAndAiReportUiTest` |
| **Backup (`.tomevo-backup`) & BYOS Sync (SAF / WebDAV)** | User-configured only | SAF = local/user folder; WebDAV = user HTTPS server only | Encrypted ZIP or JSONL deltas; **API keys and Keystore secrets strictly excluded** | `UnifiedWorkspaceBackupTest`, `ByosSyncConflictTest` |

---

## 2. Privacy Policy Parity Check

- Verified `app/src/main/assets/legal/privacy.txt` accurately reflects:
  1. Zero account system, advertising, app-owned analytics, or crash-reporting service.
  2. Default-off Google ML Kit tools with exact disclosure of SDK diagnostics and Google Translate attribution.
  3. Multi-provider BYOK AI (EVREN, OpenAI, Gemini, Anthropic, OpenRouter, Groq, DeepSeek, Mistral, Ollama/LM Studio, custom endpoints) with explicit consent and zero whole-document upload.
  4. Optional HTTPS web lexical lookup (`HttpWebLexicalLookupClient`).
  5. In-app AI output flagging privacy guarantee (added in Phase 10).
  6. Document deletion purging local `ai_response_cache`, FTS4 indexes, and thumbnails.
- **Owner Action Before Public Launch:** Sync the updated paragraph on in-app AI output flagging from `app/src/main/assets/legal/privacy.txt` to the hosted page `https://fehmicitiloglu.github.io/tomevo-privacy-policy/` before Play Console submission.
