# Lexpira / Tomevo — Security Hardening Audit

**Date:** 2026-11-26
**Target Build:** `com.tomevo.app` (`targetSdk = 36`, `compileSdk = 37`, `minSdk = 28`)

---

## 1. AndroidManifest & Attack Surface Review

| Surface | Observed Configuration | Risk Assessment & Controls |
|---|---|---|
| **Permissions** | Only `INTERNET` and `POST_NOTIFICATIONS` (runtime opt-in on API 33+). Zero storage, camera, location, contacts, or `SYSTEM_ALERT_WINDOW` permissions. | **PASS — Least privilege.** Core offline functionality works with network disabled. |
| **Exported Components** | Only `.MainActivity` is `android:exported="true"`. `FileProvider` (`${applicationId}.shared-pdfs`) is `exported="false"` with `grantUriPermissions="true"` scoped to `shared_pdf_paths.xml`. `MlKitInitProvider` is removed via `tools:node="remove"` so ML Kit cannot auto-initialize prior to user consent. | **PASS.** |
| **Intent & Deep Link Handling** | `MainActivity` handles `ACTION_VIEW` (`application/pdf`, `tomevo://doc/{id}#page={p}`), `ACTION_SEND` (`application/pdf`), and `EXTRA_NAVIGATE_ROUTE`. | **HARDENED in Phase 10:** `IntentRouteValidator` strictly allowlists static/parameterized routes, rejects control chars & path traversal (`..`), clamps page indices (`1..100,000`), and blocks `file://` URIs pointing inside `/data/data/`, `/data/user/`, `/proc/`, or `applicationInfo.dataDir`. Verified by `IntentRouteValidatorTest`. |
| **Backup & Transfer** | `android:allowBackup="false"`, `backup_rules.xml`, and `data_extraction_rules.xml` explicitly exclude all domains (`root`, `file`, `database`, `sharedpref`, `external`, `device_*`) across cloud backup, device transfer, and cross-platform iOS transfer. | **PASS.** Prevents Android Auto Backup from leaking Keystore ciphertext, private PDFs, or notes. |
| **Network Security Config** | `network_security_config.xml` sets `<base-config cleartextTrafficPermitted="false" />`, permitting cleartext strictly for loopback (`localhost`, `127.0.0.1`, `10.0.2.2`). Remote endpoints require `https://` in `AiProviderPresets.validateBaseUrl` and `WebDavSyncTransport`. | **PASS.** Note: LAN RFC1918 HTTP (`192.168.x.x`) requires HTTPS reverse proxy/tunnel on Android 9+ unless Cleartext is explicitly enabled; app diagnostics clearly guide users toward HTTPS tunnels rather than weakening global cleartext policy. |
| **WebView & Embedded Scripts** | Zero `WebView` usage anywhere in the codebase (Markdown, LaTeX, Knowledge Graph, and PDF rendering are 100% native Compose/Canvas/AndroidX PDF). | **PASS.** Eliminates WebView XSS/file-access attack surface completely. |

---

## 2. Untrusted PDF Defenses

- **Sandboxed Rendering:** `AndroidxPdfEngine` opens PDFs via `SandboxedPdfLoader` (isolated AndroidX PDF document service process).
- **Bounded Catalog Parser (`PdfCatalogParser`):** Enforces hard ceilings on trailer scan (`8 KiB`), `/Prev` chain hops (`16`), FlateDecode decompression (`8 MiB` — zip-bomb protection), XMP metadata (`256 KiB`), outline nodes (`4,096`), outline depth (`16`), page tree depth (`64`), name-tree nodes (`4,096`), stream reads (`16 MiB`), and non-seekable URI fallback (`48 MiB`).
- **PDF Editing (`PdfBoxSignatureInspector` & `PdfBoxFormEditor`):**
  - Embedded PDF JavaScript actions (`/JS`, `/JavaScript`) are detected, surfaced via a warning banner, and **never executed**.
  - XFA dynamic forms are detected and rejected cleanly rather than partially corrupted.
  - Owner permissions (`EDITING_NOT_ALLOWED`) and cryptographic signatures (`PdfSignatureInspector`) are respected; original PDF files are never overwritten in place.
  - Staged temporary files live under app-private cache/session folders and are cleaned in `finally` blocks.

---

## 3. Prompt Injection & AI Execution Isolation

- `PromptInjectionGuard` wraps all document/OCR/note excerpts in `<SOURCE_DATA>` fences, escapes breakout tags, strips Unicode bidi control characters (`U+202A..U+202E`, `U+2066..U+2069`), sanitizes Markdown links/HTML/tracking beacons, and validates JSON schemas strictly.
- Document text is treated strictly as untrusted data: AI outputs **cannot** invoke tools, execute code, modify AI provider settings, or silently alter PDF files.
- Cross-host HTTP redirects are disabled (`followRedirects(false)`, `followSslRedirects(false)`) in both `OpenAiCompatibleHttpClient` and `EvrenHttpClient` so `Authorization` / `x-goog-api-key` headers can never leak across hosts.

---

## 4. Logging & Release Build Hygiene

- **Single Logging Facade (`SafeLogger`):** Production code contains zero direct `android.util.Log` or `println` calls outside `SafeLogger.kt`.
- **Hardened in Phase 10:** `SafeLogger.debugLoggingEnabled` defaults to `false` and is enabled only when `(applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0` in `LexpiraApplication.onCreate()`. Release warning/error logs emit only the redacted message plus throwable class name (suppressing raw exception detail strings that could contain URLs or response fragments).
- **Redaction Coverage:** Strips `api_key`, `authorization`, `bearer`, `x-api-key`, `x-goog-api-key`, `password`, `passphrase`, `secret`, `token`, `cookie`, `sk-*` / `sk-ant-*` / `sk-proj-*`, `AIza*`, Basic Auth URL credentials, and ≥32-char opaque tokens. Verified by `SafeLoggerTest`.
- **R8 & ProGuard:** `isMinifyEnabled = true`, `isShrinkResources = true` on `release` and `smoke`; zero blanket `-keep class **` rules; mapping preserved at `app/build/outputs/mapping/release/mapping.txt`.
