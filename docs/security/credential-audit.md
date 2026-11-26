# Lexpira / Tomevo — Credential & Secret Management Audit

**Date:** 2026-11-26
**Scope:** `:core:security`, `:core:ai:*`, `:core:learning/sync`, `:core:learning/interoperability/workspace`, `:app`, and repository VCS tree.

---

## 1. Storage Architecture Verification

| Control | Implementation | Verification |
|---|---|---|
| **Encryption at Rest** | `AndroidKeystoreCipher` uses `AndroidKeyStore` AES-256-GCM (`KEY_ALGORITHM_AES`, `BLOCK_MODE_GCM`, `ENCRYPTION_PADDING_NONE`, 128-bit auth tag, randomized 12-byte IV, hardware StrongBox/TEE when available). Blob format: `[version=1][12-byte IV][ciphertext+tag]`. | Inspected `AndroidKeystoreCipher.kt` & `KeystoreCredentialStore.kt` |
| **Fail-Closed Policy** | When `cipher.isAvailable()` is `false`, `KeystoreCredentialStore.saveApiKey` and `readApiKey` return `AppResult.Err(AppError.Security(...))` — **zero plaintext fallback**. | Verified in `KeystoreCredentialStore.kt` & `:core:security` unit tests (5/5 PASS) |
| **Provider Key Isolation** | Each provider connection stores its key under distinct DataStore preference key `"api_key_$providerId"` (including WebDAV credentials under a dedicated sync credential slot). Credentials are never reused across providers. | Verified across `OpenAiCompatibleProvider`, `EvrenProvider`, `WebDavSyncTransport` |
| **Transport Header Hygiene** | Google Gemini uses `x-goog-api-key` HTTP header (never `?key=` query parameter); Anthropic uses `x-api-key`; OpenAI/EVREN use `Authorization: Bearer ...`; `followRedirects(false)` & `followSslRedirects(false)` prevent credential forwarding across redirects. | Verified in `OpenAiCompatibleHttpClient.kt` & `EvrenHttpClient.kt` |
| **Backup & Sync Exclusion** | `UnifiedWorkspaceBackupService` exports only non-secret `ai_config.json` (provider definitions, task routes, preferences); `KeystoreCredentialStore` is never serialized into `.tomevo-backup`, JSON exports, or BYOS `sync_changelog` deltas. Android Auto Backup is disabled (`allowBackup="false"` + explicit exclusions). | Verified by `UnifiedWorkspaceBackupTest` & `ByosSyncConflictTest` |
| **Log & Report Scrubbing** | `SafeLogger.redact()` strips API keys (`sk-*`, `sk-ant-*`, `sk-proj-*`, `AIza*`), bearer tokens, `x-goog-api-key`, `password=`, Basic Auth URLs, and ≥32-char tokens. `AiContentFlagStore` applies `SafeLogger.redact()` to optional notes before saving or sharing. | Verified by `SafeLoggerTest` & `AiContentFlagStoreTest` |
| **VCS / Signing Key Hygiene** | Release signing is read strictly from environment variables (`LEXPIRA_UPLOAD_KEYSTORE`, `LEXPIRA_UPLOAD_STORE_PASSWORD`, `LEXPIRA_UPLOAD_KEY_ALIAS`, `LEXPIRA_UPLOAD_KEY_PASSWORD`) in `app/build.gradle.kts`. Partial env config fails the build. Zero `.jks`, `.keystore`, `.p12`, or hardcoded production API keys in repository. | Audited `app/build.gradle.kts` & repo files |

---

## 2. Keystore Transferability Behavior

- Android Keystore keys are hardware/device-bound and **cannot** be exported or transferred across devices.
- When restoring a `.tomevo-backup` archive on a new tablet, `UnifiedWorkspaceBackupService` restores provider profiles and task routes cleanly and surfaces a clear reconfiguration prompt so the user re-enters API keys / WebDAV passwords into the new device's Keystore.
