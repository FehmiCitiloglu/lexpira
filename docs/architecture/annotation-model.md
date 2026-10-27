# Lexpira — Annotation Model (Phase 2)

## Design rule

Annotations are **editable vector data, never flattened bitmaps**. The durable source
of truth is the raw stylus sample list; rendered meshes are always regenerable.

## Storage (Room schema v2)

Migration `1 → 2` adds two tables (existing Phase 1 data untouched — verified by a
migration test that seeds a real v1 database and opens it through Room's schema
validation):

### `ink_strokes`
| Column | Meaning |
|---|---|
| `strokeId` | Stable UUID (survives moves/transforms/style changes) |
| `documentId`, `documentRevision` | Owner document + revision anchor |
| `pageIndex` | PDF page index |
| `brushPresetId`, `colorArgb`, `baseThickness`, `opacity`, `pressureSensitivity` | Style |
| `coordinateSpaceVersion` | Coordinate contract version (currently 1 = PdfPageSpace) |
| `samplesBlob` | Binary sample list ("LXIS" v1: x, y, elapsedMs, flags with explicit null-ness of pressure/tilt/orientation, tool type) |
| `brushFamilyBlob` | Optional serialized androidx.ink brush family (cache; rebuildable) |
| `boundsLeft/Top/Right/Bottom` | Stroke bounds in PDF points (hit-testing, invalidation) |
| `zOrder` | Monotonic per document session |
| `createdAt`, `updatedAt` | Timestamps (cache/undo identity) |

### `ink_brush_presets`
User brush presets (kind, color, thickness, opacity, pressure/tilt sensitivity, tip
shape parameters). Built-in presets ship in code (`BuiltInBrushPresets`) and are not
rows.

## Versioning & forward compatibility

- `coordinateSpaceVersion` is stored per stroke. Current: **1** = PDF page points,
  origin top-left (the engine's `PdfPoint` convention). Future transforms (e.g.
  rotation-aware anchors) bump the version and add a converter; readers must refuse
  unknown versions instead of misplacing ink (checked in the `InkStroke` constructor).
- `documentRevision` ties ink to the document content hash recorded at import
  (Phase 1 `DocumentAnchor` model). Future text anchoring reuses the same anchors table
  — ink strokes reference pages, semantic anchors attach to text.
- Future annotation types (TEXT_HIGHLIGHT, TEXT_COMMENT, MARGIN_NOTE, SHAPE, IMAGE,
  VOCABULARY_REFERENCE) extend this schema additively; the type column lands with the
  first non-ink annotation. Ink rows keep type `INK` semantics implicitly.

## Crash safety

- Writes are batched per stroke/command (`@Transaction` saveBatch), never per event.
- History is session-scoped; **completed document content** is persisted immediately
  after each command, so closing/reopening (or process death) loses at most the stroke
  currently being drawn — identical to Samsung Notes-class behavior.
- Corrupted rows are dropped on read (`toDomainOrNull`), never crash the reader; the
  remaining rows load normally. (Repair/merge tooling is future work.)
- Storage-full errors surface as `AppError.Storage` from the repository layer.

## Undo/redo model

Commands: AddStroke, EraseStroke, MoveStrokes, TransformStrokes, ChangeStrokeStyle,
DeleteSelection, DuplicateSelection. Each knows `apply`/`revert` and the ids it touches;
`InkHistoryManager` keeps bounded stacks (100 entries), clears redo on divergent edits,
and syncs persistence per affected id (save existing / delete missing).

## Export representations (see pdf-export-strategy.md)

1. Native sidecar (this model) — full fidelity, always maintained.
2. Vector PDF copy — `PathPdfObject` per stroke (editable in other editors; single
   width/color per path).
3. Appearance PDF copy — rendered `StampAnnotation` + `ImagePdfObject` per stroke
   (visual fidelity incl. pressure shading).