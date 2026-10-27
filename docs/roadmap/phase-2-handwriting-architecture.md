# Phase 2 — Handwriting Architecture (Integration Handoff)

This document defines the architecture Phase 2 (S Pen handwriting/annotation) must
build on. It is the required Phase 1 handoff artifact.

## What Phase 1 already provides

1. **Input layer** (`core:input`): `StylusEvent` decoding incl. pressure, tilt,
   orientation, distance, buttons, eraser tool and historical batch points;
   `StylusGestureController` with pen/finger arbitration and cancellation semantics;
   `StylusCoordinateMapper` mapping view coordinates to stable PDF page coordinates
   (`ViewportTransform` + `PageGeometryMapper`).
2. **Anchoring**: `DocumentAnchor` (Room) already stores
   `documentId, anchorVersion, pageIndex, pageX/pageY (PDF points), selectedText,
   textPrefix, textSuffix, documentRevision` — the same anchor model handwriting
   strokes will attach to.
3. **Engine abstraction**: `DocumentEngine/DocumentSession` isolate AndroidX PDF;
   `PdfReaderView` already intercepts hover and touch without stealing gestures.
4. **Rendering**: `ReadingThemeProcessor` operates on page pixels; stroke overlays will
   be drawn above the rendered page (source PDF bytes stay unmodified).

## Phase 2 scope decisions

- Use **Jetpack Ink** (`androidx.ink`: ink-authoring, ink-brush, ink-geometry,
  ink-strokes) for stroke geometry/styling, and `androidx.pdf:pdf-ink`
  (`EditablePdfViewerFragment`, `AnnotationsView`, `EditsDraft`/`MutableEditsDraft`,
  `applyEdits` → `PdfWriteHandle`) if in-PDF ink annotation export is required.
  Note: `EditablePdfViewerFragment` is `@RequiresExtension(31, 18)` and
  `@ExperimentalPdfApi` — device coverage must be verified on the Tab S10 Ultra before
  committing to it.
- Strokes are stored app-side first (Room `stroke` table referencing
  `DocumentAnchor`), exported into PDF only on explicit user action ("Write into PDF
  copy") via `PdfWriteHandle` — never silently into the original.
- Gesture arbitration: drawing mode claims stylus input (`StylusGestureController`
  already rejects finger input during pen activity); page scrolling must yield to the
  pen when the pen is down inside a stroke region. Add an explicit
  `DrawingModeController` (Read / Annotate modes from the Phase 1 UX plan).

## Proposed additions (no empty modules — created when they carry code)

```text
core:ink          stroke model, InkStrokeRepository, rendering (BrushStyler),
                  export pipeline (PDF copy via PdfWriteHandle)
feature:annotate  drawing canvas overlay, tool palette (pen/eraser/colors),
                  undo/redo, stroke list per page
database migration v2: strokes table (anchorId FK, points BLOB in PDF coords,
                  tool, color, width, createdAt, documentRevision)
```

## Data model sketch

```kotlin
data class InkStroke(
    val strokeId: Long,
    val documentId: DocumentId,
    val anchor: DocumentAnchor,          // page + PDF coordinates + revision
    val tool: InkTool,                   // PEN, HIGHLIGHTER, ERASER
    val colorArgb: Int,
    val widthPoints: Float,
    val points: List<InkPoint>,          // x, y (PDF points), pressure, timeOffset
    val createdAt: Long,
)
```

Points are stored in PDF page coordinates (as `StylusCoordinateMapper` produces), so
strokes survive zoom, rotation and window changes.

## Testing plan for Phase 2

- JVM: stroke serialization, coordinate persistence across transforms, gesture
  arbitration (pen vs scroll), eraser hit-testing.
- Hardware (must run on a real Tab S10 Ultra; currently UNVERIFIED — no device
  attached): pressure curve rendering latency, palm rejection while writing,
  hover→stroke start time, eraser button behavior, S Pen detachment events.

## Open risks

- AndroidX PDF editing APIs are experimental and version-churn heavy; keep behind
  `DocumentEngine` seams.
- Ink rendering performance with long documents (memory of stroke lists per visible
  page only; lazy-load off-screen strokes).
- Export fidelity (transparency, blending) must be validated against Foxit-class
  expectations before release.