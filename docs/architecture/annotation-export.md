# Annotation Export (Phase 3)

Three export formats with deliberately different fidelity. Implementation:
`core/annotation/export` (Markdown, JSON, citations), `core/pdf/TextMarkPdfExportService`
+ `core/pdf/AnnotationExportService` (PDF), UI in `feature/research` + the reader.

## 1. Markdown research export (`MarkdownExporter`)

- Deterministic: byte-identical output for identical data (stable ordering; no
  "now" timestamps inside content), LF endings.
- Structure: H1 → summary counts → per-document H2 with per-note H3 (type, category,
  tags, `Source: [title, p. N]`, blockquoted immutable quote, note body, nested
  comment-thread bullets) → Collections → Relationships.
- Escaping policy: markdown-sensitive characters escaped only at LINE START so
  academic text stays readable (documented trade-off in the exporter KDoc).
- Intentionally omits: page images, ink strokes, file-system locations.

## 2. JSON backup (`JsonBackupService`)

- Versioned envelope `ResearchBackup(version=1, exportedAt, data: ResearchExportBundle)`.
- Safety (tested): size cap enforced BEFORE parsing (default 32 MiB, injectable),
  unknown keys tolerated, FUTURE versions rejected explicitly, no paths/URIs/
  credentials in the DTO shape (asserted by a test), restore validates referential
  integrity first (comment parents + cycles, tag/collection membership, relations —
  dangling relation endpoints are COUNTED and reported, never silently dropped).
- `RestoreReport(valid, errors, danglingRelations)` surfaces what would be restored.

## 3. PDF export

### Text marks (`TextMarkPdfExportService`)

| Lexpira type | PDF target | Fidelity |
|---|---|---|
| TEXT_HIGHLIGHT | `HighlightAnnotation` (one quad set per line, stored color) | Exact geometry |
| TEXT_UNDERLINE | `HighlightAnnotation` thinned to the bottom strip of each line quad | **Approximation** (opt-in) |
| TEXT_STRIKETHROUGH | `HighlightAnnotation` thinned to the center strip | **Approximation** (opt-in) |

Underline/strikeout approximations are OFF by default: when disabled those marks are
skipped and COUNTED in the export report rather than misrepresented.

### Ink (`AnnotationExportService`, Phase 2 — unchanged)

Vector path objects or appearance stamps; no pressure-preserving editable PDF Ink
annotations exist in the public API (see `pdf-export-strategy.md`).

### Not exported to PDF (hard limitation, verified)

Comment threads, margin notes and research notes have NO representable target in
AndroidX PDF 1.0.0-beta01 (no Text/FreeText/Ink annotation model, no reply model —
verified via javap, `pdf-annotation-compatibility.md`). They export via Markdown/JSON
only. We do NOT fabricate annotation dictionaries.

## 4. Safety invariants (all formats)

1. The source PDF is NEVER modified: exports write to a user-chosen SAF destination;
   source==destination is refused outright; writes are atomic (engine write handle).
2. Exports use STORED annotation colors — never temporary dark-mode display variants
   (reading themes transform rendering only; stored metadata is untouched).
3. No credentials or AI keys can appear in any export (DTO shapes + tests).

## 5. Validation status (honest)

- Markdown/JSON: round-trip tested on JVM (determinism, integrity rules, size caps).
- PDF: mapping logic unit-tested; the ENGINE write path requires the sandboxed PDF
  process (device/emulator). **No device is attached in this environment, so
  third-party reader interop is UNVERIFIED** — the report repeats this. Structural
  read-back through the engine (`getAnnotationsForPage`) is the planned on-device
  validation step, listed in `docs/testing/spen-device-test-plan.md`.