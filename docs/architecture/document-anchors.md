# Lexpira — Document Text Anchors (Phase 3)

The anchoring subsystem is the durability foundation of every Phase 3 annotation: a
note must remain attached to the correct source passage across reopens, zoom levels,
theme changes, and minor document revisions. Code: `core:annotation/anchor` +
`core:annotation/model/AnchorModels.kt`; UI repair flow in `feature:annotate`.

## 1. What an anchor stores (never screen coordinates)

`DocumentTextAnchor` combines **multiple independent signals**:

| Signal | Field | Purpose |
|---|---|---|
| Document identity | `documentId` | scoping |
| Revision | `documentRevision` + document `contentHash` | detect changed files |
| Page range | `startPageIndex`/`endPageIndex` | page locality |
| Selected quote | `selectedText` | primary evidence |
| Exact hash | `exactTextHash` (SHA-256 of exact bytes) | fast exact verification |
| Normalized fingerprint | SHA-256 of normalized text | survives re-flow/OCR noise |
| Context | `prefixText`/`suffixText` (64 chars each) | disambiguation |
| Offsets | `startTextOffset`/`endTextOffset` | range revalidation |
| Geometry | `pageGeometry: List<PageGeometry>` (quads per page) | visual placement + evidence |
| Provenance | `extractionMethod`, `extractionVersion`, `anchorVersion` | future-proofing |

Offsets convention: `startTextOffset` indexes into the **start page's** extracted
text; `endTextOffset` into the **end page's** (identical for single-page anchors).
A multi-page selection is an ordered list of anchors under ONE semantic annotation.

Geometry quads are PDF page points (72 dpi, origin top-left) — the same space as
Phase 2 ink (`PdfViewInkBridge` converts exactly once at input time through the
engine's own mapping). One quad per visual line region: multiline highlights are
never approximated as a single rectangle.

## 2. Where selection data comes from (verified API)

- `androidx.pdf.selection.model.TextSelection(text, bounds: List<PdfRect>)` — the
  engine reports the selected string AND per-region page rects (verified via javap
  against the published 1.0.0-beta01 AAR).
- Page text runs with multi-rect bounds: `PdfPageTextContent(List<RectF>, String)`.
- If the selection string cannot be located in the page text (engine tokenization
  differences), the anchor falls back to quote-only anchoring (offsets relative to
  the quote itself); the resolver re-binds it by quote on next resolution.

## 3. Deterministic resolution ladder

`AnchorResolver.resolve(anchor, pages, fingerprint)` — one ladder, documented and
tested:

1. **Revision check** — mismatch downgrades confidence, never aborts.
2. **Exact range** — offsets valid and text at range equals `selectedText` → candidate.
3. **Geometry verification** — stored quads vs current item quads as evidence.
4. **Exact quote search** — ALL normalized occurrences across page snapshots
   (including consecutive-page spans for multi-segment anchors).
5. **Context disambiguation** — prefix match, suffix match, page proximity, geometry
   overlap; a strictly-best candidate wins.
6. Outcomes (`AnchorStatus`): `RESOLVED_EXACT`, `RESOLVED_CONTEXTUAL`, `GEOMETRY_ONLY`
   (text gone, geometry still meaningful), `AMBIGUOUS` (tied candidates — **never**
   silently reattached), `ORPHANED`.

Matching uses `TextNormalizer.normalizeForMatch`: NFKC, ligature folding
(fi/fl/ff/ffi/ffl), casefold, whitespace collapse, soft-hyphen strip, hyphenated
line-break joining. This makes OCR-noise, re-flowed whitespace, ligatures and
hyphenation non-fatal.

## 4. Re-anchoring (user repair)

- Orphaned/ambiguous anchors are surfaced explicitly in the note UI with the
  resolution evidence note (e.g. "quote occurs 3x").
- The repair action re-anchors to the CURRENT user selection through
  `MoveOrReanchorNoteCommand` → `AnnotationRepository.replaceAnchors` — **transactional**
  (anchors replaced + history entry recorded atomically).
- `anchor_history` keeps previous/replacement anchor pairs for audit and undo.

## 5. Test matrix (implemented in `core/annotation/src/test/.../anchor/`)

Repeated identical quotes · multi-column articles · PDF revisions (offsets stale,
quote moved) · changed OCR output · rotated/flipped page geometry · ligatures ·
hyphenated line breaks · cross-page selections · GEOMETRY_ONLY · ORPHANED ·
AMBIGUOUS tie handling · fingerprint stability · builder assembly/validation.

## 6. Documented limitations

1. Character offsets are relative to the engine's page-text extraction
   (`textContents.joinToString(" ")`); a future engine tokenization change degrades
   range validation to quote/context matching — the ladder is designed for that.
2. OCR-derived anchors (`extractionMethod = OCR_TEXT`) inherit OCR error modes;
   normalized matching absorbs whitespace/ligature noise but NOT wrong words. Such
   anchors resolve only when the OCR text still matches; otherwise they surface as
   orphaned for user repair. We never fabricate matches.
3. Rotated pages: quads come from the engine in its normalized page space; we trust
   engine semantics (same as ink) rather than re-deriving rotation ourselves.