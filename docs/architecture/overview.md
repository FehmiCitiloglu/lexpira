# Lexpira — Architecture Overview (Phase 1)

Status: implemented and building (see `docs/testing/phase-1-results.md` for evidence).
Target device class: Samsung Galaxy Tab S10 Ultra (landscape-first tablet UI); minSdk 28.

## Principles

- Kotlin only, Jetpack Compose + Material 3 for chrome, native Android Views where the
  PDF engine demands them (`androidx.pdf.view.PdfView` hosted via `AndroidView`).
- Modular Clean Architecture: UI (feature) → domain (core) → data (core) with strict
  one-way dependencies.
- Offline-first: importing and reading a PDF requires no network and no account.
- AI is optional and layered on top: the AI subsystem never owns the reader lifecycle.
- No ads, no analytics SDKs; one permission (`INTERNET`) used only for the optional
  EVREN provider.

## Module map

```text
app                     Hilt root, MainActivity, NavHost, Sharesheet import
core:common             AppResult/AppError taxonomy, dispatchers, TimeProvider,
                        UserPreferencesStore (DataStore), SafeLogger (redaction)
core:designsystem       Material 3 theme (independent from reader appearance)
core:database           Room: documents, reading positions, anchors, AI usage + cache
core:document           DocumentEngine abstraction, anchors, library repository,
                        ReadingAppearance presets + ReadingThemeProcessor contract
core:pdf                AndroidX PDF engine: session, text selection/word hit-test,
                        search, luminance-aware theme processor, PdfReaderView host
core:input              Stylus capabilities/events, gesture arbitration state machine,
                        coordinate mapping, hover-to-word pipeline
core:security           Android Keystore cipher + CredentialStore (BYOK keys)
core:ai:api             Provider contracts: capabilities with evidence, models,
                        inference, health, terms, credentials, registry
core:ai:domain          ExplainWordService, request hashing, response cache + usage,
                        capability router, provider registry
core:ai:provider-evren  EVREN gateway adapter (OkHttp, documented error contract)
feature:library         Library screen (recent docs, progress, search, sort, import)
feature:reader          Reader screen (viewport, appearance, search, hover, explain)
feature:settings        Settings + stylus diagnostics
feature:ai-settings     AI provider configuration, terms consent, privacy, usage
```

Dependency rule: `feature:* → core:* → core:common`. The AI modules depend on the
document layer only through ids and text — never through the reader lifecycle.

## Key flows

### Import (SAF / Sharesheet)
`DocumentRepository.importFromUri` copies bytes byte-for-byte into app storage
(default) or references the original with a persisted SAF read permission. Metadata is
read through `DocumentMetadataReader` (engine-backed); password-protected files import
with `pageCount = 0` and prompt for a password at open time. A SHA-256 content hash is
stored as the document revision anchor.

### Reading
`DocumentEngine` (AndroidX PDF, sandboxed `PdfRenderer`) opens a `DocumentSession`.
`PdfReaderView` hosts `androidx.pdf.view.PdfView`; viewport changes flow into
`MutablePageNavigationController` and into debounced reading-position persistence
(page index + page-relative offset + zoom — never screen pixels).

### Appearance
`ReadingAppearance` presets (Original/Ivory/Sepia/Ice Blue/Slate Dark/OLED Dark) are
applied at render time. Two implementations exist:
- live viewer: luminance-based duotone `ColorMatrix` layer filter on `PdfView`
  (whole-layer; documented limitation for image regions),
- authoritative engine: `LuminanceAwareThemeProcessor` per-pixel recoloring with
  image-region preservation, applied wherever we own the bitmap pipeline.
Source PDF bytes are never modified and the filter is never written into exports.

### Hover-to-word (S Pen spike)
`PdfReaderView.dispatchHoverEvent` → `AndroidStylusInputSource.decode` →
`StylusGestureController` (dwell + debounce + palm rejection + cancel) →
`HoverWordPipeline` (cancels obsolete lookups) → `PdfView.viewToPdfPoint` →
`PdfDocument.getSelectionBounds(point, point)` (engine word semantics) →
sentence extraction → compact local popup. No network call, and no popup when
geometry cannot determine a word.

### AI explanation (explicit action)
Text selection → contextual card "Explain" → optional consent preview showing the exact
payload → `ExplainWordService` (consent + offline checks, cache-first) →
`AIProvider.complete` (EVREN) → validated plain-text answer in a dismissible card.
Nothing is ever written back into the PDF.

## Persistence

- Room (`core:database`, schema JSON exported under `core/database/schemas`):
  documents, reading positions, `DocumentAnchor` (forward-compatible annotation
  anchor: page index + PDF page coordinates + text prefix/suffix + revision +
  anchor version), AI usage metadata, AI response cache with provenance
  (provider, model, requestHash, contextHash, createdAt, response, responseLanguage).
- DataStore: non-secret preferences only.
- Android Keystore AES-GCM: API keys; blobs only on disk (see
  `docs/security/credential-management.md`).

## Threading & lifecycle

Coroutines/Flow everywhere; `DispatcherProvider` for tests. Document sessions are
closed idempotently in `onCleared`/`unbind`; hover lookups and AI requests are
cancellable and cancelled on dismissal.