# PDF engine evaluation for Lexpira

Status: research snapshot, 2026-10-27. All claims below were verified against primary sources
(AndroidX release notes / API reference, upstream repos, vendor sites) on this date. Anything not
verified is explicitly marked **UNKNOWN** — do not treat it as a fact.

## Scope

Lexpira is a premium academic PDF reader (Kotlin + Jetpack Compose, possibly closed-source
commercial). The engine must support: high-quality rendering, text selection with geometry
(for highlight/annotation overlays), search, page transforms (zoom/scroll/coordinate mapping),
annotation support, and it must be legally safe for a closed-source commercial product.

This document evaluates:

- The AndroidX PDF library family (`androidx.pdf:*`) and its artifacts/APIs
- Alternative engines: PdfiumAndroid, MuPDF, Nutrient (PSPDFKit), Android platform `PdfRenderer`
- Licensing of each candidate
- A recommendation and the abstraction layer Lexpira should build regardless of the choice

## Candidates

| Candidate | What it is | Business model |
|---|---|---|
| AndroidX PDF (`androidx.pdf`) | Jetpack library: document model + viewer (View/Fragment/Compose), sandboxed parsing service, ink annotations, ML Kit OCR | Free, Apache-2.0 |
| Android platform `PdfRenderer` | Framework rasterizer + (since Android V) text/form/link APIs, no UI | Free, part of Android (AOSP) |
| PdfiumAndroid (barteksc) | JNI binding to PDFium with bitmap rendering; used by AndroidPdfViewer | Free, Apache-2.0 (wrapper) |
| MuPDF (Artifex) | Full PDF/EPUB/XPS engine + viewer app | **AGPL-3.0** or paid commercial license |
| Nutrient / PSPDFKit Android SDK | Commercial, full-featured document SDK | Proprietary, per-app-ID subscription |

## AndroidX PDF deep-dive

Sources: [release notes](https://developer.android.com/jetpack/androidx/releases/pdf),
[package reference](https://developer.android.com/reference/androidx/pdf/package-summary),
[PDF viewer guide](https://developer.android.com/develop/ui/views/layout/pdf/pdf-viewer),
[`PdfView`](https://developer.android.com/reference/androidx/pdf/view/PdfView),
[`PdfViewerFragment`](https://developer.android.com/reference/androidx/pdf/viewer/fragment/PdfViewerFragment),
[`PdfDocument`](https://developer.android.com/reference/androidx/pdf/PdfDocument),
androidx repo `build.gradle` files (linked per artifact below).

### Artifacts and versions

All artifacts are released in lockstep. Current release: **1.0.0-beta01 (2026-08-26)**. There is
no stable release. Dependency repository: Google Maven.

| Artifact | Purpose | Latest version | minSdk (per upstream build.gradle) |
|---|---|---|---|
| `androidx.pdf:pdf-viewer` | `PdfView` (View-based renderer UI) + `OcrProvider` interface | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-viewer-fragment` | `PdfViewerFragment` (drop-in viewer with search UI, toolbox, FAB) | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-core` | Document model: `PdfDocument`, `EditablePdfDocument`, `PdfLoader`, `PdfPoint`/`PdfRect`, content models (split out in alpha19, 2026-07-01) | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-document-service` | `SandboxedPdfLoader` / `PdfDocument` implementations "sandboxing the underlying android `PdfRenderer` class" (AIDL, stable AIDL v3) | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-ink` | Ink/highlight annotation support via `androidx.ink` (`ink-authoring`, `ink-brush`, `ink-geometry`, `ink-strokes` 1.0.0); ships `EditablePdfViewerFragment` | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-ocr-play-services` | `MlKitOcrProvider` — ML Kit Text Recognition implementation of `OcrProvider` (depends on Play Services ML Kit text recognition) | 1.0.0-beta01 | 28 |
| `androidx.pdf:pdf-compose` | `PdfViewer` composable + `PdfViewerState` ("Present PDF content using Jetpack Compose"; Kotlin-consumers-only artifact) | 1.0.0-beta01 | 28 |

Per-artifact notes:

- The whole family is documented as "Added in 1.0.0-beta01" in the current API reference, because
  public APIs were promoted to Beta in that release (except `@ExperimentalPdfApi` ones).
- `pdf-compose` compiles against **compileSdk 37**; the release notes state a minimum **AGP 9.2.0**
  is required when using the Compose artifact (b/413674743).
- `EditablePdfViewerFragment` is annotated `@RequiresExtension(extension = 31, version = 18)`
  (per the API reference), i.e. the editing surface is gated beyond the base minSdk. Exact
  device-coverage implications: **UNKNOWN** (not tested).
- Feature gating on older devices: the sandboxed service implementation methods carry
  `@RequiresExtension(Build.VERSION_CODES.S, version = 13)`; alpha18 (2026-04-22) notes say
  read/render was "backported to support android devices down to minSdk = 28 and sdk-extension < 13
  extends compatibility to an additional 2 billion active Android devices".

### Rendering

- **Backend**: framework `android.graphics.pdf.PdfRenderer` — verified: `pdf-document-service`
  is described as "sandboxing the underlying android PdfRenderer class", and the official guide
  says "The Jetpack library uses framework APIs to parse and load PDF documents."
- **Architecture** (from `PdfViewerFragment` docs): two passes — layout (page dimensions, progressive
  from first pages outward) and render (bitmaps only for visible pages; bitmaps of scrolled-past
  pages are released). Each page renders in its own View.
- **Custom rendering**: `PdfDocument.getPageBitmapSource(pageNumber)` →
  `BitmapSource.getBitmap(scaledPageSizePx, tileRegion)` — asynchronous, supports a **tile region**
  (partial-page rendering at zoom). `RenderParams` controls what content is drawn.
- **Rendering constraints**:
  - Framework `PdfRenderer.Page.render()` requires an ARGB_8888 destination bitmap, allows a clip
    rect + transform matrix, and the docs explicitly say a client "can render the page in stripes"
    when the bitmap would be too large. The framework `PdfRenderer` also allows only **one page open
    at a time** and its constructor is long-running (worker thread). (All verified on the
    `PdfRenderer` reference pages.)
  - A concrete maximum bitmap size / tile size cap enforced by androidx.pdf: **UNKNOWN** (no
    documented numeric limit found).
  - Rendering overhead of the sandboxed (IPC) service: **UNKNOWN** (no benchmarks found).

### Text selection and geometry

- `PdfView`: `getCurrentSelection()`, `clearCurrentSelection()`, `OnSelectionChangedListener`,
  `addSelectionMenuItemPreparer` (custom selection menu items — "Smart Menu Items" since alpha11),
  `setImageSelectionEnabled`. Cross-page selection by dragging handles past page boundaries
  (alpha10). Selection state serialization bugfix for large selections in beta01.
- `PdfDocument.getSelectionBounds(pageNumber, start, stop)` → `PageSelection` (SelectionBoundary-
  based variant added alpha18). `PageSelection` carries start/stop `SelectionBoundary` plus the
  selected `PdfPageTextContent` segments. Boundaries are defined either by text index or by a point;
  "if the start and stop boundary are both at the same point, selects the word at that point"
  (framework `selectContent` doc, mirrored by the androidx model classes in `androidx.pdf.content`).
- **Geometry APIs** (package `androidx.pdf.content`): `PdfPageTextContent(List<RectF> bounds,
  String text)` — a continuous text run with a list of `RectF` boxes in PDF coordinates;
  `PdfPageImageContent`; `PageMatchBounds` (bounds of one search match);
  `PdfPageGotoLinkContent`, `PdfPageLinkContent`, `ExternalLink`; `SelectionBoundary`.
- `PdfPoint` / `PdfRect`: PDF coordinates, 0-indexed page, origin top-left, units = PDF points.
- **Character-level geometry API** (per-glyph boxes): **UNKNOWN / not found** — only run-level
  `RectF` lists and selection boundaries are documented. Word granularity is implied by
  word-at-point selection semantics, but no explicit per-word bounds API was verified.
- `androidx.pdf.annotation.TextBoundsProvider` — "a provider interface that abstracts the
  retrieval of text boundary information" (used by the annotation layer).

### Search

- `PdfDocument.searchDocument(query, pageRange)` → `SparseArray<List<PageMatchBounds>>`
  (async, per-page match bounds).
- `PdfViewerFragment` ships a complete find-in-file UI: `isTextSearchActive`, match count,
  next/previous navigation (also exposed via `PdfStylingOptions`/toolbox). Beta01 optimized search
  with page-by-page streaming results and input debouncing.
- Search in scanned/image-only PDFs works only when an `OcrProvider` is set (see OCR).

### Page transforms / navigation

- `PdfView`: `zoom` (0.5–25x, clamped; pinch, quick-scale, double-tap), `scrollToPage(page)`,
  `scrollToPosition(PdfPoint)`, `scrollBy/scrollTo`, `pagesPerRow` (1 or 2 — "open book" mode),
  `verticalAlignment` (top/center), horizontal/vertical page spacing, min/max zoom,
  `getFirstVisiblePage`, `getVisiblePagesCount`, `OnViewportChangedListener`,
  `OnGestureStateChangedListener` (idle/interacting/settling — useful for autoscroll/immersive).
- Coordinate mapping both ways: `PdfView.pdfToViewPoint(PdfPoint)` and
  `viewToPdfPoint(x, y)` (null if no content laid out there). Compose side:
  `pdfPointToVisibleOffset` (non-nullable since beta01; `Offset.Unspecified` before layout).
- **Page rotation API** (arbitrary per-page rotation of rendered content): **UNKNOWN / not
  documented** in the pages reviewed.
- `PdfViewerFragment` extras: fast scroller with customizable thumb/indicator drawables, immersive
  mode callback (`onRequestImmersiveMode`), `Theme.AppCompat`-based theming requirement (see Risks).

### Annotations and editing (mostly `@ExperimentalPdfApi`)

- Read: `PdfDocument.getAnnotationsForPage(pageNum)` → `List<KeyedPdfAnnotation>`;
  `Highlight(area: PdfRect, color)` overlay type.
- Write (experimental): `EditablePdfDocument`, `EditsDraft` / `MutableEditsDraft`,
  `applyEdits` + `OnEditAppliedListener`, `PdfWriteHandle` (writes modified PDF to a
  `ParcelFileDescriptor`), `PdfEditApplyException`. Made public in alpha19 (2026-07).
- UI (experimental): `EditablePdfViewerFragment` (pdf-ink) — view mode / edit mode
  (`isEditModeEnabled`), draft edits, `applyDraftEdits()` → `onApplyEditsSuccess(PdfWriteHandle)`;
  ink strokes and highlight annotations via `androidx.ink`; form filling. `AnnotationsView`
  (experimental) draws annotations over `PdfView` with modes `Highlight` / `Select`
  (erase, drag, scale), gesture-claim coordination, `PdfViewportState`.
- Forms: `getFormWidgetInfos(pageNum, types)` (checkbox/radio/textfield/combobox/listbox/
  pushbutton/signature), `getFormType()` (AcroForm, XFA full/foreground), `FormEditInfo`,
  `PdfView.isFormFillingEnabled`, Android autofill support.
- What annotation *types* beyond ink/highlight/form are supported (free text, stamp, underline,
  strikethrough, sound…): **UNKNOWN / not verified**.

### OCR

- `OcrProvider` interface (`@ExperimentalPdfApi`, in `pdf-viewer`): `suspend recognizeText(bitmap)`
  returning structured results; set via `PdfView.setOcrProvider(...)` or
  `PdfViewerFragment.onInitOcrProvider()` (renamed from `onCreateOcrProvider` in beta01).
  When set, enables text selection and search inside image/scanned content. Caller owns the
  provider and must `close()` it.
- `MlKitOcrProvider` (in `pdf-ocr-play-services`) is the default implementation, backed by
  ML Kit Text Recognition via Play Services (`playServicesMlkitTextRecognition` dependency —
  verified in the artifact's build.gradle).
- On-device behavior without Google Play Services: **UNKNOWN** (not tested).

### Passwords and links

- `PdfPasswordException` for required/incorrect passwords; `PdfLoader.openDocument(uri, password)`.
  `PdfViewerFragment` handles a password dialog UI. Android V framework `PdfRenderer` adds a
  `LoadParams` constructor supporting password-protected PDFs; pre-V handling in androidx:
  **UNKNOWN** (not verified).
- Links: `getPageLinks()` (GoTo + external), `PdfView.LinkClickListener`,
  `PdfViewerFragment.onLinkClicked(ExternalLink)` override for custom handling (alpha10).

## Licensing

| Candidate | License | Closed-source commercial use |
|---|---|---|
| AndroidX PDF (all `androidx.pdf:*`) | Apache-2.0 (AndroidX standard; source headers and Maven metadata verified) | Yes — no copyleft obligations |
| Android platform `PdfRenderer` | Part of the Android framework/AOSP (Apache-2.0) | Yes — it is a platform API |
| PdfiumAndroid (barteksc) | Apache-2.0 wrapper; bundles PDFium from AOSP (PDFium license file: Apache-2.0 with BSD-3-Clause style components) | Yes |
| MuPDF (Artifex) | **AGPL-3.0** (verified: `ArtifexSoftware/mupdf-android-viewer` repo, "License: AGPL-3.0") | **No, not safely** — AGPL requires releasing your app's source under AGPL terms to users interacting over a network, unless you buy Artifex's commercial license (commercial offering: not verified in this research) |
| Nutrient (PSPDFKit) | Proprietary commercial subscription, per app ID (verified: nutrient.io licensing/pricing pages; license must match the runtime app ID; component-based pricing) | Yes, but paid — pricing requires a sales quote; 30-day trial renders with a watermark |

## Comparison table

| Dimension | AndroidX PDF | Platform PdfRenderer | PdfiumAndroid | MuPDF | Nutrient (PSPDFKit) |
|---|---|---|---|---|---|
| License | Apache-2.0 | Platform (Apache-2.0) | Apache-2.0 | **AGPL-3.0** | Proprietary, paid |
| Rendering quality/feature set | Good, PdfRenderer-backed | Good but raster-only on < V | PDFium raster | Full engine | Full engine, mature |
| Built-in viewer UI | Yes (View, Fragment, Compose) | None | None (AndroidPdfViewer is separate) | Viewer lib + app | Yes, highly customizable |
| Text selection + geometry | Yes (run boxes, selection boundaries) | Yes on API 35+ (`PdfRendererPreV` for 30–34) | Wrapper geometry APIs: UNKNOWN | Yes (details not verified) | Yes (details not verified) |
| Search | Yes (bounds + UI + OCR-aware) | `searchText` on 35+ / PreV 30–34 | UNKNOWN | Yes (details not verified) | Yes (details not verified) |
| Annotations / editing | Ink/highlight + forms, experimental | Form edit + `write()` on 35+ | UNKNOWN | Full (AGPL) | Full (paid) |
| OCR | Yes via ML Kit artifact | No | No | No (not verified) | Yes (paid add-on: not verified) |
| Maintenance / risk | Very active (beta, churn) | Platform-maintained | Stale — last release 1.9.0 (2018) | Active (Artifex) | Active vendor |
| Min API | 28 | 21 (V APIs need 35 or PreV 30–34) | 14 | UNKNOWN (not verified) | UNKNOWN (not verified) |
| Cost | Free | Free | Free | Free if AGPL OK, else license | Subscription |

## Recommendation

**Primary engine: AndroidX PDF (`androidx.pdf`), 1.0.0-beta01, behind an abstraction layer.**

Justification for Lexpira specifically:

1. **License**: Apache-2.0 is the only zero-cost option that is unambiguously safe for a
   closed-source commercial app. MuPDF's AGPL is a legal landmine for a premium closed product —
   disqualifying unless Lexpira plans to open-source the app or budget for an Artifex commercial
   license. Nutrient is safe but adds recurring per-app cost and vendor dependency on day one.
2. **Product fit**: it covers every core reader requirement with first-class Android APIs —
   rendering with tiled bitmap access, text selection with geometry (needed for academic
   highlighting/notes), search with match bounds, two-way PDF↔view coordinate mapping
   (needed for overlay UIs), Compose support, ink annotations and form filling, OCR for scanned
   papers.
3. **Architecture**: parsing runs sandboxed (`SandboxedPdfLoader` wraps `PdfRenderer` in a separate
   service), which matches Android's own security guidance for untrusted documents.
4. **Kotlin/Compose alignment**: `pdf-compose` (`PdfViewer`, `PdfViewerState`) is built for exactly
   Lexpira's stack.

Trade-offs accepted: pre-1.0 API churn (`@ExperimentalPdfApi` opt-ins; breaking moves in every
alpha), minSdk 28 floor, Compose artifact requires AGP ≥ 9.2.0, and several premium features
(documented per-word/character geometry, page rotation, non-ink annotation types) are unverified
or absent. The abstraction layer below exists precisely so we can swap to Nutrient later if
roadmap needs (e.g. digital signatures, redaction, XFA) outpace AndroidX — that is the plausible
commercial fallback, not MuPDF.

Do not adopt PdfiumAndroid: its wrapper is stale (last artifact 1.9.0, 2018) and would make us the
maintainer of a JNI PDF stack.

## Abstraction requirements

Engine-agnostic interfaces the app layer should depend on. Designed so an androidx.pdf
implementation maps naturally today and a Nutrient/custom implementation can be dropped in later.

```kotlin
/** Opens documents and owns engine-level resources. One instance per app/process. */
interface DocumentEngine {
    suspend fun open(uri: Uri, password: String? = null): DocumentSession
    /** Optional OCR hook; null if the engine/feature is unavailable. */
    fun createOcrProvider(): AutoCloseable? = null
}

/** One opened document. Closeable; all page access goes through it. */
interface DocumentSession : AutoCloseable {
    val uri: Uri
    val pageCount: Int
    suspend fun pageInfo(page: Int): PageInfo                 // size in PDF points, rotation
    suspend fun pageContent(page: Int): PageContent           // text runs + image boxes
    suspend fun pageLinks(page: Int): PageLinks
    suspend fun search(query: String, pages: IntRange): Map<Int, List<MatchBounds>>
}

/**
 * Maps between PDF coordinates (points, origin top-left, 0-indexed page —
 * androidx.pdf.PdfPoint/PdfRect semantics) and screen/Compose coordinates.
 * Single source of truth for highlight/selection overlay placement.
 */
interface PageGeometryMapper {
    fun pdfToView(page: Int, point: PdfPoint): Offset?   // androidx: PdfView.pdfToViewPoint / pdfPointToVisibleOffset
    fun viewToPdf(page: Int, x: Float, y: Float): PdfPoint?
    fun pageTransform(page: Int): PageTransform          // zoom, scroll, spacing, alignment
}

/** Selection with geometry — the contract highlights/notes depend on. */
interface TextSelectionProvider {
    val selection: StateFlow<DocumentSelection?>         // androidx: PdfView.getCurrentSelection + OnSelectionChangedListener
    fun boundsFor(page: Int, start: SelBoundary, stop: SelBoundary): PageSelection? // androidx: PdfDocument.getSelectionBounds
    fun clear()
}

/** Page navigation and paging modes, independent of the widget tree. */
interface PageNavigationController {
    val firstVisiblePage: StateFlow<Int>
    fun scrollToPage(page: Int, smooth: Boolean = true)   // androidx: PdfView.scrollToPage
    fun scrollToPosition(point: PdfPoint)                 // androidx: PdfView.scrollToPosition
    var pagesPerRow: Int                                  // 1 or 2 ("open book") in androidx
    var zoom: Float                                       // androidx clamps 0.5..25
}

/**
 * Theme/readability processing (night mode, paper tint, contrast, font reflow…).
 * NOTE: androidx.pdf exposes no verified recolor/tint API — this interface is where
 * Lexpira's own processing (e.g. bitmap post-processing or CSS-like themes later) plugs in.
 */
interface ReadingThemeProcessor {
    fun process(render: RenderRequest): RenderRequest     // theme params carried to rendering
    val theme: StateFlow<ReadingTheme>
}
```

Mapping notes:

- `DocumentEngine`/`DocumentSession` ↔ `PdfLoader`/`SandboxedPdfLoader` + `PdfDocument`
  (`getPageContent`, `searchDocument`, `getPageLinks`, `getPageBitmapSource`).
- `PageGeometryMapper` ↔ `PdfView.pdfToViewPoint` / `viewToPdfPoint`, Compose
  `pdfPointToVisibleOffset`, `PdfViewportState`.
- `TextSelectionProvider` ↔ `getCurrentSelection`, `getSelectionBounds`,
  `PageSelection`/`SelectionBoundary`/`PdfPageTextContent` (run-level `RectF` boxes).
- `PageNavigationController` ↔ `scrollToPage`, `scrollToPosition`, `pagesPerRow`, `zoom`.
- `ReadingThemeProcessor` has no androidx counterpart (UNKNOWN) — it is a Lexpira-owned seam.

## Risks

1. **Pre-1.0 API churn.** Every recent release broke or moved something: `PdfPoint`/`PdfRect`
   package move (alpha10), `pdf-core` split (alpha19), `onCreateOcrProvider` → `onInitOcrProvider`
   (beta01), `isLinearized` removed in favor of `linearizationStatus`, parameterless
   `onLoadDocumentSuccess` removed. Mitigation: pin versions, wrap behind the interfaces above,
   never leak androidx types into app domain models.
2. **Experimental opt-ins.** Editing (`EditablePdfDocument`, `EditablePdfViewerFragment`,
   `AnnotationsView`, `PdfViewer`/`PdfViewerState` Compose, `OcrProvider`) carry `@ExperimentalPdfApi`
   and can change or be removed without the Beta compatibility guarantees.
3. **Platform gating.** minSdk 28 floor; sandboxed full-feature set wants
   `@RequiresExtension(S, 13)`; editing wants `@RequiresExtension(31, 18)`. Behavior on API 28–30
   and extension-less devices is partially UNKNOWN — needs a device-matrix test early.
4. **Compose toolchain coupling.** `pdf-compose` compiles against compileSdk 37 → AGP ≥ 9.2.0
   required; also depends on Compose 1.7.8-era artifacts. Toolchain upgrades may be forced by
   library updates.
5. **Fragment theming constraint.** `PdfViewerFragment` requires `Theme.AppCompat` (or a child
   theme) for its host activity/fragment — awkward in a pure-Compose app. Prefer `pdf-compose`'s
   `PdfViewer` or host `PdfView` directly via `AndroidView`.
6. **Unverified capability gaps** (see table below): per-character/word geometry, page rotation,
   non-ink annotation types, bitmap size ceilings, sandbox IPC cost. If any of these turn out
   blocking (e.g. we need glyph-accurate highlight snapping), revisit Nutrient pricing.
7. **OCR dependency.** Default OCR path is ML Kit via Google Play Services; no-Play-Services
   devices (some Chinese OEMs, Kindle) may lack scanned-PDF text selection unless we ship a custom
   `OcrProvider`.
8. **Licensing watch-outs for alternatives** (why they were rejected): MuPDF AGPL contaminates a
   closed-source app; Nutrient requires per-app-ID subscription with sales-quoted pricing;
   PdfiumAndroid is unmaintained (2018) with effectively no upstream security response.

## Evidence-based capability findings

Verified = confirmed in a cited primary source on 2026-10-27. Otherwise marked UNKNOWN.

| # | Capability / claim | Status | Evidence |
|---|---|---|---|
| 1 | All `androidx.pdf:*` artifacts at **1.0.0-beta01** (2026-08-26), no stable | Verified | [Release notes](https://developer.android.com/jetpack/androidx/releases/pdf) |
| 2 | Artifacts: pdf-viewer, pdf-viewer-fragment, pdf-core, pdf-document-service, pdf-ink, pdf-ocr-play-services, pdf-compose | Verified | Release notes + [Maven group](https://mvnrepository.com/artifact/androidx.pdf) + upstream build.gradle files |
| 3 | minSdk = 28 for every artifact | Verified | `build.gradle` of pdf-viewer, pdf-viewer-fragment, pdf-core, pdf-document-service, pdf-ink, pdf-ocr-play-services, pdf-compose (androidx/androidx repo) |
| 4 | Rendering is framework-`PdfRenderer`-based, sandboxed | Verified | pdf-document-service build.gradle description; [PDF viewer guide](https://developer.android.com/develop/ui/views/layout/pdf/pdf-viewer) |
| 5 | Visible-page-only bitmap rendering with progressive layout | Verified | [PdfViewerFragment reference](https://developer.android.com/reference/androidx/pdf/viewer/fragment/PdfViewerFragment) |
| 6 | Tiled/partial page rendering (`BitmapSource.getBitmap(scaledPageSizePx, tileRegion)`) | Verified | [PdfDocument.BitmapSource reference](https://developer.android.com/reference/androidx/pdf/PdfDocument.BitmapSource) |
| 7 | Numeric bitmap/tile size limits in androidx.pdf | **UNKNOWN** | Not documented in reviewed pages; framework docs only say "render in stripes" for large bitmaps |
| 8 | Text selection: current selection API, change listener, cross-page selection, custom menu items, image selection toggle | Verified | [PdfView reference](https://developer.android.com/reference/androidx/pdf/view/PdfView); release notes alpha10/alpha11 |
| 9 | Selection/search geometry: `PdfPageTextContent(List<RectF>, String)`, `PageMatchBounds`, `PageSelection`, `SelectionBoundary` (index- or point-based, word-at-point) | Verified | [androidx.pdf.content package](https://developer.android.com/reference/androidx/pdf/content/package-summary), PdfPageTextContent reference, framework `selectContent` docs |
| 10 | Per-character or explicit per-word bounding box API | **UNKNOWN** | Not found in reviewed references; only run-level `RectF` lists verified |
| 11 | Document search with per-page match bounds + streaming search UI | Verified | `PdfDocument.searchDocument`; beta01 release notes; PdfViewerFragment `isTextSearchActive` |
| 12 | Two-way PDF↔view coordinate mapping | Verified | `PdfView.pdfToViewPoint`/`viewToPdfPoint`; `pdfPointToVisibleOffset` (beta01 notes) |
| 13 | Zoom 0.5–25x, scroll/fling, scrollToPage/scrollToPosition, pagesPerRow 1–2, alignment, spacing, fast scroller | Verified | [PdfView reference](https://developer.android.com/reference/androidx/pdf/view/PdfView) |
| 14 | Per-page rotation transform API | **UNKNOWN** | Not documented in reviewed pages |
| 15 | Annotations read (`KeyedPdfAnnotation`) + experimental editing (`EditablePdfDocument`, drafts, `PdfWriteHandle`) + ink/highlight via pdf-ink | Verified | `PdfDocument` reference; `EditablePdfViewerFragment` reference; alpha19 release notes; [pdf-ink Maven](https://mvnrepository.com/artifact/androidx.pdf/pdf-ink) |
| 16 | Support for non-ink annotation types (free text, stamp, underline, …) | **UNKNOWN** | Not verified in reviewed pages |
| 17 | Forms: widget info (all common types), AcroForm + XFA type detection, form filling UI, autofill | Verified | `PdfDocument` constants/methods; `PdfView` form APIs; EditablePdfViewerFragment docs |
| 18 | OCR: `OcrProvider` interface + `MlKitOcrProvider` (ML Kit via Play Services) enables search/selection in scanned PDFs | Verified | Release notes beta01; [MlKitOcrProvider reference](https://developer.android.com/reference/androidx/pdf/ocr/playservices/MlKitOcrProvider); pdf-ocr-play-services build.gradle |
| 19 | OCR behavior on devices without Google Play Services | **UNKNOWN** | Not tested/verified |
| 20 | Password-protected PDFs (`PdfPasswordException`, `openDocument(uri, password)`; framework `LoadParams` on V) | Verified | `PdfDocument`/`PdfLoader` references; PDF viewer guide |
| 21 | Editing gated by `@RequiresExtension(31, 18)`; sandboxed selection APIs `@RequiresExtension(S, 13)` | Verified | EditablePdfViewerFragment reference; SandboxedPdfDocument source |
| 22 | `pdf-compose` requires AGP ≥ 9.2.0 (compileSdk 37) | Verified | beta01/alpha17 release notes (b/413674743) |
| 23 | `PdfViewerFragment` requires Theme.AppCompat-based host theme | Verified | PdfViewerFragment reference |
| 24 | AndroidX PDF is Apache-2.0 | Verified | Source file headers (AndroidX repo), [Maven metadata](https://mvnrepository.com/artifact/androidx.pdf/pdf-ink) |
| 25 | MuPDF is AGPL-3.0 | Verified | [ArtifexSoftware/mupdf-android-viewer](https://github.com/ArtifexSoftware/mupdf-android-viewer) (GitHub license label + README) |
| 26 | PdfiumAndroid wrapper is Apache-2.0 over AOSP PDFium; last release 1.9.0 (2018), minSdk 14 | Verified | [barteksc/PdfiumAndroid LICENSE](https://github.com/barteksc/PdfiumAndroid/blob/master/LICENSE), README, [Maven](https://mvnrepository.com/artifact/com.github.barteksc/pdfium-android/1.9.0) |
| 27 | PdfiumAndroid text-extraction/geometry API surface | **UNKNOWN** | Not verified |
| 28 | Nutrient (PSPDFKit) is proprietary, per-app-ID subscription, component-based pricing, trial adds watermark | Verified | [nutrient.io licensing FAQ](https://www.nutrient.io/guides/android/faq/licensing.md), [pricing](https://www.nutrient.io/sdk/pricing) |
| 29 | Nutrient capability/pricing details (e.g. OCR add-on, exact feature list vs AndroidX) | **UNKNOWN** | Requires sales quote; feature matrix not fully reviewed |
| 30 | Platform `PdfRenderer`: API 21 base; V (35) adds password loading, form edit, text/image/link contents, `searchText`, `selectContent`, `write()`; `PdfRendererPreV` covers 30–34; one page open at a time; ARGB bitmaps | Verified | [PDF viewer guide](https://developer.android.com/develop/ui/views/layout/pdf/pdf-viewer), `PdfRenderer`/`PdfRenderer.Page` references |
| 31 | MuPDF / Nutrient min API levels and MuPDF annotation-editing surface | **UNKNOWN** | Not verified |
| 32 | Real-world rendering performance / memory ceilings of androidx.pdf (IPC overhead of sandboxed service) | **UNKNOWN** | No benchmarks found; needs a spike on target devices |