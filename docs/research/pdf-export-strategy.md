# Lexpira — PDF Export Strategy (Phase 2)

## Question

Can the Phase 1 engine (AndroidX PDF 1.0.0-beta01) export standard PDF annotations?
Researched via AAR inspection of `pdf-core`/`pdf-ink` (2026-10-27) — evidence in
`docs/research/phase-2-readiness.md`.

## Findings

- `SandboxedPdfDocument implements EditablePdfDocument` — the loaded document can be
  edited and written out via `createWriteHandle().writeTo(ParcelFileDescriptor)`.
- Public editing surface: `addPageObject(pageNum, PdfObject): String`,
  `MutableEditsDraft.insert(PdfAnnotation)` + `applyEdits`, annotation types
  `HighlightAnnotation` and `StampAnnotation` (+ content objects `PathPdfObject`,
  `ImagePdfObject`).
- **Ink-annotation reality**: pdf-ink's own stroke→PDF conversion
  (`Stroke.toStampAnnotation`) is **internal** API and produces a **stamp** (rendered
  appearance), not a vector Ink annotation. Public `PathPdfObject` is vector but
  carries ONE color + width per path (PDF path semantics — no per-point pressure).
- Therefore no public API produces a pressure-preserving editable PDF Ink annotation.

## Implemented export modes (all write a NEW file; source never overwritten)

| Mode | Mechanism | Preserves | Trade-off |
|---|---|---|---|
| **Native sidecar** (default, always on) | Room `ink_strokes` | Everything: samples, pressure, tilt, styles, editability | Lexpira-only |
| **Vector copy** | `PathPdfObject` per stroke via `addPageObject` | Vector editability in other editors; exact geometry | Single width/color per stroke (pressure shading approximated by geometry only) |
| **Appearance copy** | Per-stroke rendered bitmap → `ImagePdfObject` inside `StampAnnotation` (public APIs; same renderer as on-screen) | Visual appearance incl. pressure/tilt shading | Not vector-editable outside Lexpira |

"Editable PDF annotations" in the prompt's sense (pressure-preserving PDF Ink annots)
is **not achievable through public engine APIs** — reported as a limitation rather than
faked. If a future engine (or stable pdf-ink API) exposes real Ink annotation export,
the `AnnotationExportService` interface isolates the change.

## Safety rules enforced in code

- `output == source` Uri → refused (`AppError.Storage`).
- Export always targets an `ACTION_CREATE_DOCUMENT` destination chosen by the user.
- Failure is atomic: the write handle emits the file only after all edits apply; errors
  return typed errors and never destroy a previous export.
- Password-protected / lost-permission sources fail with typed errors, no partial file
  content written by us.
- Alignment: strokes are converted in PdfPageSpace (engine coordinates) — same space
  the engine writes annotations in; stamp bitmaps are placed at their PDF bounds.

## Verification

- Unit: path-object conversion (geometry/commands) and export guardrails.
- Device (manual plan): export both modes, reopen the output in a second PDF reader
  (e.g. Google Drive PDF viewer / Samsung Notes import) and compare alignment and page
  rotation against the source. Marked UNVERIFIED until executed — see
  `docs/testing/spen-device-test-plan.md`.