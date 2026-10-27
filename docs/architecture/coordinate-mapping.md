# Lexpira — Coordinate Mapping (Phase 2)

## Spaces

| Space | Unit | Origin | Used for |
|---|---|---|---|
| ScreenSpace | physical px | screen | MotionEvent delivery |
| ViewportSpace | view px | ink overlay top-left | authoring, hit-testing radius |
| PdfPageSpace | PDF points | page top-left | **persistent stroke storage** |
| StrokeLocalSpace | points | stroke anchor | future stroke-relative ops |

The engine's page coordinate convention (androidx.pdf `PdfPoint`/`PdfRect`, 0-indexed
page, origin top-left, units = PDF points) is adopted verbatim as PdfPageSpace.

## Transform chain

```text
screen → viewport        (view hierarchy offsets; overlay is full-size, so identity)
viewport → page          (PdfView.viewToPdfPoint — engine-authoritative)
page → PDF               (identity in PdfPageSpace)
PDF → page               (identity)
page → viewport          (PdfView.pdfToViewPoint)
viewport → screen        (view hierarchy offsets)
```

Implementation: `PdfViewInkBridge` (core:pdf) implements `InkCoordinateBridge` over
`PdfReaderView`'s engine mapping — the same mapping used by text selection and
hover-to-word, so ink, selection and hover always agree.

Per-page rendering uses an affine derived from two engine anchor points
(`InkAffineTransform.fromAnchors`, exact for the engine's per-page scale+translate
layout):

```text
page→viewport(page) = fromAnchors(pdfToView(page,0,0)↔(0,0), pdfToView(page,100,100)↔(100,100))
```

## Why strokes never drift

- Each sample is converted viewport→page **exactly once**, at input time, through the
  engine mapping. Stored coordinates are never round-tripped.
- Rendering converts page→viewport per frame with a fresh affine; zoom/pan/rotation/
  split-screen/DeX/density changes only change the render transform, not stored data.
- Zoom invariance is structural: stored coordinates are zoom-independent (test-covered
  at the affine level).
- Page rotation: the engine's mapping is queried live, so if the engine rotates layout,
  both anchors and strokes follow. (The engine exposes no documented page-rotation API
  yet — noted as UNKNOWN in Phase 1 research; app-side rotation is display-rotation,
  already covered by live mapping.)

## Multi-page

Strokes are page-scoped (`pageIndex`). Lasso selection is deliberately single-page;
cross-page moves require explicit per-page actions (documented limitation, prevents
accidentally moving ink between pages).

## Erase radius

Eraser hit-testing uses a **constant screen radius** (26 px default) converted to page
points per frame (`radiusPoints = radiusPx / transform.scaleX`), so erasing feels the
same at every zoom level while tests stay deterministic in page space.

## Deterministic geometry tests

`LinearPageGeometryMapper` (Phase 1), `InkAffineTransform` (round-trip, inverse,
degenerate anchors), `InkPageRect` ops and lasso geometry are covered by JVM tests;
on-device verification checks a drawn stroke's stored PDF coordinates against the
expected word position at multiple zoom levels (see spen-device-test-plan.md).