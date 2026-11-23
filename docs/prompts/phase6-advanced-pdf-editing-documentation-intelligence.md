# LEXPIRA — PHASE 6 MASTER IMPLEMENTATION PROMPT
## Advanced PDF Editing, Document Intelligence, OCR, Annotation Interoperability & Professional Document Workflows

### Mission

You are the lead autonomous Android engineering agent responsible for implementing **Phase 6 of Lexpira**.

Lexpira is a premium native Android application for academic PDF reading, research, language learning, and S Pen-driven document interaction.

Primary target device: **Samsung Galaxy Tab S10 Ultra**.

Development environment: Hermes agent using MiMo, with specialized subagents when supported.

Primary implementation language: Kotlin.

UI technology: Jetpack Compose + Material 3.

Native stylus technology: Android MotionEvent + Jetpack Ink.

Existing PDF infrastructure: Phase 1 PDF engine abstraction.

Existing AI provider: EVREN, using the established secure BYOK architecture.

## Project History

The previous phases established or planned:

- Phase 1: Native PDF Reader, reading themes, document persistence, EVREN provider.
- Phase 2: S Pen handwriting, ink rendering, editing, lasso, native annotation persistence.
- Phase 3: Academic highlights, paragraph comments, margin notes, Research Notebook.
- Phase 4: Contextual dictionary, S Pen hover translations, OCR-assisted lookup.
- Phase 5: Vocabulary Studio, FSRS reviews, pronunciation, and learning exports.

Do not assume these phases are complete without inspecting the actual repository.

### Phase 6 Mission

Turn Lexpira into a professional-grade PDF editing and document-processing application.

Users must be able to:

1. Edit and export their existing annotations.
2. Save interoperable PDF files.
3. Organize document pages.
4. Merge and split PDF documents.
5. Insert text boxes and supported objects.
6. Fill PDF forms.
7. Create searchable documents from scanned pages where a verified writer supports text-layer insertion.
8. Preserve document integrity.
9. Preserve research notes and vocabulary anchors.
10. Continue using S Pen, reading themes, dictionary, and offline learning.
11. Understand the difference between visual overlays and real PDF content editing.
12. Safely export and share documents with other PDF applications.

The objective is **real, verified PDF operations**, not decorative editing controls.

---

# 1. Non-Negotiable Engineering Rules

1. Inspect the existing repository before modifying source code.
2. Preserve functional Phase 1–5 features.
3. Use Kotlin and native Android development.
4. Preserve the existing UI design system.
5. Preserve DocumentEngine abstractions.
6. Do not unnecessarily replace the existing PDF renderer.
7. Introduce a separate PDF editing abstraction.
8. Never modify a source document silently.
9. Preserve an original or recoverable working copy during editing.
10. Prefer nondestructive editing.
11. Never equate drawing a white rectangle over text with modifying that text.
12. Never equate visual masking with secure redaction.
13. Never claim OCR searchability without a real searchable text layer in the exported PDF.
14. Never claim PDF interoperability based solely on writing a file.
15. Verify output with an independent PDF parser or renderer.
16. Do not assume annotation formats are interchangeable.
17. Do not assume digital signatures remain valid after editing.
18. Do not bypass document access restrictions or password protection.
19. Keep all editing functionality available offline wherever technically possible.
20. Do not require EVREN to edit a PDF.
21. Do not upload PDFs automatically.
22. Keep S Pen annotations editable inside Lexpira.
23. Preserve vocabulary captures and research notes.
24. Use stable document identities and page mappings.
25. Follow Android storage and permission best practices.
26. Use compatible libraries with documented licenses.
27. Do not use undocumented Samsung APIs.
28. Handle malformed and untrusted PDFs defensively.
29. Execute actual builds and tests.
30. Report unverified features honestly.
31. Do not generate fake benchmarks.
32. Do not implement dangerous or unreliable security functions merely to complete a checklist.
33. Defer advanced operations when they cannot be implemented correctly.
34. Produce a complete Phase 6 engineering report.

---

# 2. Initial Repository Audit

Inspect:

- Gradle configuration.
- Existing application modules.
- AndroidX PDF integration.
- Alternative PDF renderer integration, if present.
- DocumentEngine.
- DocumentSession.
- PageGeometryMapper.
- TextSelectionProvider.
- AnnotationRepository.
- InkRepository.
- DocumentAnchorResolver.
- Research Notebook.
- VocabularyCapture.
- Vocabulary Studio.
- Room database schema.
- EVREN integration.
- Reading appearance engine.
- Existing import/export workflows.
- Existing unit and instrumentation tests.

Read:

```text
docs/PHASE_1_COMPLETION.md
docs/PHASE_2_COMPLETION.md
docs/PHASE_3_COMPLETION.md
docs/PHASE_4_COMPLETION.md
docs/PHASE_5_COMPLETION.md
docs/architecture/
docs/research/
```

Run:

- Existing Gradle build.
- Existing unit tests.
- Available instrumentation tests.
- Relevant static checks.

Document the actual state of the project.

Create:

`docs/research/phase-6-readiness.md`

For each prerequisite, classify:

- Verified and functional.
- Partially implemented.
- Missing.
- Unsupported by existing PDF engine.
- Requires an additional engine.
- Requires physical device verification.

Do not assume previous prompts were successfully implemented.

---

# 3. Subagent Orchestration

Use Hermes subagents if supported.

## Agent A — PDF Engine Architect

Responsibilities:

- PDF format capabilities.
- Engine selection.
- Document editing abstractions.
- API compatibility.
- Licensing.
- Performance considerations.

## Agent B — Document Mutation Engine

Responsibilities:

- Page insertion.
- Page deletion.
- Page duplication.
- Page reordering.
- Page rotation.
- Document merge.
- Document split.
- PDF structure validation.

## Agent C — Annotation Interoperability

Responsibilities:

- PDF standard annotation mapping.
- Ink export.
- Text highlights.
- Comments.
- FreeText.
- Third-party annotation import.
- Round-trip preservation.

## Agent D — OCR and Searchable PDF

Responsibilities:

- OCR integration.
- Text bounding boxes.
- Document coordinate mapping.
- Searchable text-layer generation.
- OCR caching.
- Quality validation.

## Agent E — Forms and Text Editing

Responsibilities:

- AcroForm support.
- Text box insertion.
- Form appearance generation.
- Object selection.
- Existing-text editing feasibility.
- Font and layout handling.

## Agent F — Security and Document Integrity

Responsibilities:

- Safe save.
- Temporary files.
- Transactional workflows.
- Checksums.
- Signature detection.
- Encryption awareness.
- PDF safety.
- Data recovery.

## Agent G — Academic Data Migration

Responsibilities:

- Page identity.
- Annotation anchor remapping.
- Research note preservation.
- Vocabulary context preservation.
- Document revision models.
- Backup compatibility.

## Agent H — UI/UX and Tablet Editing Workspace

Responsibilities:

- Edit mode.
- Page organizer.
- Object handles.
- Toolbars.
- S Pen gestures.
- Export workflow.
- Document comparison interface.

## Agent I — QA and Compatibility

Responsibilities:

- Automated tests.
- Third-party PDF compatibility tests.
- Regression tests.
- Benchmarks.
- Real device tests.
- Acceptance reports.

The orchestrator must define interfaces before parallel implementation.

Avoid multiple agents editing the same files concurrently.

Validate integration after every significant module change.

---

# 4. PDF Engine Evaluation

This is a mandatory technical decision.

First inspect existing AndroidX PDF support.

Official documentation:

https://developer.android.com/jetpack/androidx/releases/pdf

Investigate:

- EditablePdfViewerFragment.
- PdfWriteHandle.
- Annotation APIs.
- Form filling.
- PDF document save operations.
- Text-selection APIs.
- Experimental API limitations.
- Android version compatibility.

Evaluate additional engines:

### Candidate A — PDFBox-Android

Repository:

https://github.com/TomRoush/PdfBox-Android

Evaluate:

- PDF object manipulation.
- AcroForm access.
- Annotation creation.
- Page insertion and deletion.
- Page content streams.
- Font embedding.
- OCR text-layer insertion feasibility.
- Memory consumption.
- Android compatibility.
- Maintenance status.

### Candidate B — qpdf

Repository:

https://github.com/qpdf/qpdf

Evaluate:

- Page merging.
- Splitting.
- Structural transformations.
- Encryption handling.
- PDF validation.
- Native integration requirements.
- 16 KB Android page-size compatibility.
- ABI requirements.

Do not assume qpdf provides rendering or high-level visual text editing.

### Candidate C — MuPDF

Repository:

https://github.com/ArtifexSoftware/mupdf

Investigate only as a potential alternative.

Evaluate:

- Technical capabilities.
- Android bindings.
- AGPL requirements.
- Commercial licensing.
- Distribution consequences.

Do not integrate MuPDF into a proprietary release without a deliberate, documented licensing decision.

### Evaluation Matrix

Compare:

1. Rendering.
2. Text extraction.
3. Annotation creation.
4. Annotation modification.
5. Form filling.
6. Text box creation.
7. Existing text modification.
8. Page operations.
9. Merge/split.
10. OCR text-layer insertion.
11. Image operations.
12. Encryption.
13. Digital signature preservation.
14. Incremental saves.
15. License.
16. Binary size.
17. Performance.
18. Android compatibility.
19. Maintenance.
20. Testability.

Create:

`docs/research/pdf-editing-engine-evaluation.md`

Select a verified solution.

Prefer a rendering engine and a separate mutation engine if that architecture is more reliable.

Do not force a single library to implement everything.

---

# 5. Core Editing Architecture

Introduce a separate document mutation layer.

Suggested interfaces:

```text
PdfEditEngine
PdfEditSession
PdfDocumentMutation
PdfPageMutation
PdfAnnotationCodec
PdfObjectEditor
PdfFormEditor
PdfOcrLayerWriter
PdfExportService
PdfValidationService
PdfSignatureInspector
PdfDocumentRevisionManager
```

The existing DocumentEngine remains responsible for reading and rendering.

The PdfEditEngine is responsible for document mutation.

Do not mix rendering caches with mutation state.

## Editing Session

Define:

```text
PdfEditSession
- sessionId
- sourceDocumentId
- sourceRevision
- workingRevision
- pendingOperations
- dirtyState
- operationHistory
- createdAt
- updatedAt
```

All operations must execute against an explicitly identified document revision.

Prevent concurrent conflicting edits.

Use structured concurrency and cancellation.

Protect against applying results generated from an obsolete document revision.

---

# 6. Document Revision Model

Implement document version awareness.

Suggested conceptual model:

```text
DocumentRevision
- id
- documentId
- parentRevisionId
- sourceFingerprint
- outputFingerprint
- createdAt
- operationSummary
- pageIdentityMap
- exportLocation
- revisionState
```

Support:

- Original source revision.
- Current editable revision.
- Saved working revision.
- Exported revision.

Do not use a filename as the unique document identity.

Use content fingerprints appropriately.

A modified PDF may change its byte-level fingerprint even if the visible content appears identical.

Define revision identity separately from stable project identity.

Preserve provenance.

Maintain a clear relationship between local annotations and exported revisions.

Do not automatically delete earlier working revisions when doing so would risk data loss.

---

# 7. Non-Destructive Editing

Make nondestructive editing the default.

Architecture:

```text
Original PDF
    ↓
Lexpira Editing Session
    ↓
Pending Operations
    ↓
Working Document Revision
    ↓
Verified Export
    ↓
New PDF File
```

Keep the original PDF unchanged unless the user explicitly authorizes an overwrite through a supported, safe workflow.

Required features:

- Unsaved changes indicator.
- Save working state.
- Save As.
- Export copy.
- Discard changes.
- Recover interrupted sessions.
- Clear save progress.
- Explicit save error reporting.

Use a staged write process.

Suggested sequence:

1. Apply document changes to an app-controlled temporary file.
2. Flush and close output.
3. Validate PDF structure.
4. Open with an independent PDF reader/parser.
5. Confirm required content and pages.
6. Publish through Android Storage Access Framework.
7. Report success only after the target write completes.
8. Preserve the previous valid document when errors occur.

Recognize that external SAF providers may not support atomic replacement or rollback.

Do not claim every cloud or document provider provides transactional writes.

Default to exporting a new document.

---

# 8. Document Operation Model

Represent changes as typed operations.

Suggested operations:

```text
AddPage
DeletePage
DuplicatePage
MovePage
RotatePage
InsertPagesFromDocument
MergeDocuments
SplitDocument
AddAnnotation
UpdateAnnotation
DeleteAnnotation
AddTextBox
UpdateTextBox
DeleteTextBox
UpdateFormField
InsertOcrTextLayer
```

Implement a command-based mutation pipeline.

Each operation must have:

- Stable operation ID.
- Target document revision.
- Target page identity where relevant.
- Validated input.
- Preconditions.
- Failure state.
- Undo strategy, where possible.
- Result revision.
- Metadata necessary for auditing.

Avoid directly applying destructive mutations on every UI gesture.

Use preview and commit stages where appropriate.

---

# 9. Page Organizer

Implement a complete page-management workspace.

Required operations:

- Page thumbnail overview.
- Multi-select.
- Reorder.
- Rotate left.
- Rotate right.
- Delete.
- Duplicate.
- Insert blank page.
- Insert image as page where supported.
- Import pages from another PDF.

Design for Samsung Galaxy Tab S10 Ultra.

The page organizer must support:

- S Pen interaction.
- Finger drag-and-drop.
- Keyboard interaction.
- Mouse input.
- Large document navigation.
- Multiple selected pages.
- Undo and redo.
- Confirmation for destructive operations.

Avoid loading full-resolution thumbnails for hundreds of pages.

Use lazy thumbnail generation and bounded caching.

The user must always know which page is being moved or deleted.

---

# 10. Stable Page Identity and Anchor Remapping

This requirement is critical.

Lexpira already contains:

- Paragraph comments.
- Research notes.
- Highlights.
- Handwritten strokes.
- Dictionary source references.
- Vocabulary captures.
- Learning cards linked to PDF pages.

These associations must not silently break when the user edits pages.

Introduce stable page identity independent of the current page index.

Suggested model:

```text
DocumentPageIdentity
- documentId
- revisionId
- stablePageId
- currentPageIndex
- sourcePageId
- sourceDocumentId
- pageFingerprint
```

When pages are reordered, update index mappings.

When pages are duplicated, generate new stable page identities and record provenance.

When pages are deleted, do not silently delete associated research notes or vocabulary data.

Instead:

- Warn about affected annotations.
- Preserve source quotes.
- Mark affected anchors unavailable or orphaned.
- Offer a recovery or reattachment workflow.

When pages are imported from another document, record source document and page provenance.

For splitting and merging, explicitly define which Lexpira annotations and learning references transfer to the destination.

Do not assume a page import automatically includes Lexpira-specific sidecar data.

Create deterministic tests for page mapping and re-anchoring.

---

# 11. PDF Merge and Split

Implement real PDF merging and splitting.

## Merge

Support:

- Select multiple PDF files.
- Preview file order.
- Reorder sources.
- Choose all pages or selected page ranges.
- Preview resulting page sequence.
- Export a merged PDF.

Consider:

- Different page sizes.
- Different orientations.
- Embedded fonts.
- Annotations.
- Bookmarks.
- Metadata.
- Password-protected PDFs.
- Signed documents.
- Form-field name collisions.
- Duplicate object references.

Do not silently discard document annotations.

Clearly report unsupported PDF features.

## Split

Support:

- Split by page range.
- Extract selected pages.
- Split every N pages.
- Export selected pages into a new PDF.

Maintain correct page order.

Do not claim cross-document research anchors remain navigable without implementing their mapping.

Provide a useful summary of what will be preserved or lost.

---

# 12. PDF Annotation Interoperability

Implement standard PDF annotation import/export where supported.

Target annotation types:

```text
Ink
Highlight
Underline
StrikeOut
Text
FreeText
Square
Circle
Line
```

Prioritize Ink, Highlight, Text, and FreeText.

Evaluate mapping of PDF annotation properties:

- Annotation subtype.
- Page reference.
- Rect.
- QuadPoints.
- InkList.
- Contents.
- Appearance stream.
- Color.
- Opacity.
- Author.
- Modification date.
- Stable annotation identifiers.
- Reply relationships when supported.

Do not assume all PDF editors preserve custom metadata.

Develop a codec between:

```text
Lexpira Annotation
          ↕
Standard PDF Annotation
```

The codec must be versioned.

Never silently flatten an editable annotation.

If conversion is lossy, show a warning and record the limitation.

---

# 13. Native S Pen Ink Export

Reuse Phase 2's ink system.

Preserve:

- Stroke geometry.
- Pressure-aware authoring.
- Brush presets.
- Eraser edits.
- Lasso edits.
- Color.
- Opacity.
- Page coordinates.

PDF standard Ink annotations may not represent every Lexpira-specific brush effect.

Implement two distinct export modes when supported:

### Editable PDF Ink

Export compatible vector ink annotations.

Preserve geometry and editable properties as far as the format allows.

### Flattened Ink

Render ink into page content.

Use only when explicitly selected.

Explain that flattened ink may no longer be editable as an annotation.

Keep Lexpira-native data intact.

Test:

- Pen strokes.
- Highlighter strokes.
- Multiple colors.
- Different thicknesses.
- Rotated pages.
- Zoom independence.
- Cross-reader appearance.

Do not infer compatibility from screenshots alone.

---

# 14. Import Existing PDF Annotations

Support importing annotations created in other PDF readers.

Examples:

- Adobe Acrobat.
- Foxit PDF Editor.
- Other standards-compliant PDF applications.

Extract supported annotations into the Lexpira annotation representation.

Preserve:

- Annotation type.
- Geometry.
- Color.
- Content.
- Creation/modification metadata when available.
- Author metadata when available.
- Stable identifiers where available.

Do not duplicate annotations on every document reopen.

Implement deterministic synchronization or provenance-aware deduplication.

Maintain a relationship between imported external annotations and Lexpira-native records.

If an annotation is unsupported, preserve it in the PDF where feasible rather than deleting it.

Do not remove unknown annotation types during an unrelated export.

---

# 15. Paragraph Comments and Research Notes

Reuse the Phase 3 Research Notebook and comment system.

Map appropriate comments to PDF annotations where possible.

Potential mappings:

- Text comments.
- Sticky notes.
- FreeText annotations.
- Replies, where supported.

However, Lexpira's rich comment threads and research relationships may not have an exact standard PDF equivalent.

Implement an explicit compatibility model:

```text
FULLY_PORTABLE
PARTIALLY_PORTABLE
LEXPIRA_ONLY
```

When exporting:

- Preserve portable information.
- Warn about nonportable structures.
- Offer a separate research-notebook export.
- Avoid deleting Lexpira-specific data.

The user must still be able to navigate from an academic note to the correct PDF source after local edits.

---

# 16. Text Box Editor

Implement real user-created PDF text boxes.

Capabilities:

- Insert text box.
- Move.
- Resize.
- Edit text.
- Change font size.
- Change color.
- Align text.
- Change background.
- Change border.
- Set opacity where supported.
- Delete.
- Duplicate.

Distinguish:

- Lexpira overlay text.
- Standard PDF FreeText annotation.
- Text written into PDF page content.

Use the safest implementation supported by the selected engine.

Prefer a standard PDF annotation or editable native overlay that can be exported accurately.

Provide visible editing handles.

Support S Pen precise positioning.

Support keyboard and Android handwriting input.

Avoid placing text outside page bounds unintentionally.

Document font substitution.

Use font embedding or verified font references when required.

Never rely on a font that exists only on the developer's machine.

---

# 17. Existing PDF Text Editing

This is a high-risk feature.

Treat genuine editing of existing PDF text as a separate capability.

Do not confuse:

- Adding text on top of a PDF.
- Hiding text with a rectangle.
- Inserting a FreeText annotation.
- Replacing characters in an existing PDF content stream.

A genuine PDF text editor may need to handle:

- Text operators.
- Embedded/subset fonts.
- Character encodings.
- ToUnicode maps.
- Glyph positioning.
- Text matrices.
- Kerning.
- Rotation.
- Vertical text.
- Multiple content streams.
- Clipping.
- Transparency.
- Font embedding.
- Line wrapping.
- Visual layout.
- Searchable text consistency.

Research feasible implementations.

Create:

`docs/research/native-pdf-text-editing-feasibility.md`

Implement genuine text editing only for a clearly defined, tested subset if the selected engine supports it safely.

For unsupported documents, provide:

- A disabled native text-editing action.
- A clear explanation.
- An alternative text-box workflow.

Never label a visual text overlay as a full replacement of embedded PDF text.

Never silently leave hidden original text beneath an apparent replacement.

Any supported replacement must preserve searchability and visually correct output.

Test with an independent text extractor and renderer.

---

# 18. Object and Image Editing

Evaluate selectable PDF objects.

Possible operations:

- Insert image.
- Position image.
- Resize image.
- Rotate image.
- Remove user-created image object.
- Add basic shapes.
- Reorder supported overlay objects.

Advanced editing of existing PDF image XObjects may be deferred.

Do not assume every visible figure is one selectable PDF object.

A complex chart may consist of:

- Paths.
- Text.
- Raster images.
- Transparency groups.
- Clipping regions.

Avoid promising a PowerPoint-like object editor for arbitrary PDFs.

Implement safe editing for verified supported object types.

Preserve image aspect ratios unless the user explicitly changes them.

Avoid unnecessary image recompression.

Respect EXIF orientation when importing images.

---

# 19. PDF Forms

Support AcroForm where the selected engine permits.

Investigate:

- Text fields.
- Checkboxes.
- Radio buttons.
- Choice fields.
- Multiline fields.
- Required fields.
- Read-only fields.
- Form appearance streams.
- Field naming.
- Field value validation.

User flow:

1. Open PDF.
2. Detect compatible form widgets.
3. Enter form mode.
4. Edit supported fields.
5. Review changes.
6. Save a new PDF.
7. Verify values remain accessible.

Support form flattening as an explicit export choice when implemented.

Do not flatten forms by default.

XFA and dynamic JavaScript-dependent forms should be classified separately.

Do not claim full XFA support unless verified.

Do not execute arbitrary embedded PDF JavaScript.

---

# 20. OCR Document Intelligence

Reuse Phase 4's OCR infrastructure.

Existing OCR should already support text extraction for scanned PDF pages.

Phase 6 extends OCR from lookup to document processing.

Implement:

- OCR on selected pages.
- OCR on all pages.
- OCR progress.
- Cancellation.
- Page-level results.
- OCR confidence/uncertainty metadata where available.
- OCR result correction.
- Searchable PDF export where supported.
- OCR cache invalidation.
- Document revision awareness.

Primary languages:

- English.
- Turkish.

Support additional ML Kit-recognizable languages through the same architecture.

Do not automatically process hundreds of pages without explicit action.

Use bounded background work.

Show progress and errors.

Allow partial results to be inspected.

---

# 21. Searchable PDF Text Layer

A searchable PDF export must contain actual extractable text.

Do not merely save OCR results in Room.

Do not simply paint recognized text visibly over the scanned image.

Implement or integrate a verified text-layer writer.

Requirements:

- Preserve source scan appearance.
- Place recognized text in accurate page coordinates.
- Use appropriate font encoding.
- Preserve text extraction ability.
- Support rotated pages.
- Support varying scan dimensions.
- Avoid duplicated searchable text where an embedded text layer already exists.
- Handle multiline text.
- Handle reading order.
- Preserve source document provenance.

Investigate text rendering modes or another standards-compliant invisible-text approach.

Verify:

1. Exported PDF opens.
2. Original page remains visible.
3. Text can be selected.
4. Text can be searched.
5. Text can be extracted with an independent tool.
6. Word positions reasonably align with the scan.
7. Existing text is not duplicated unnecessarily.

Do not claim selectable or searchable PDF support if only Lexpira's own OCR cache can be searched.

If a reliable writer is unavailable, retain OCR sidecar search functionality and explicitly defer searchable PDF export.

---

# 22. OCR and Academic Document Layout

Handle academic documents containing:

- Two-column articles.
- Footnotes.
- Equations.
- Tables.
- Diagrams.
- Captions.
- Headers.
- References.
- Scanned pages.
- Mixed digital/scanned content.

Do not assume text is always read left-to-right across the page width.

Preserve:

- Text blocks.
- Line geometry.
- Reading-order candidates.
- Source coordinates.
- Recognition provenance.

Allow OCR correction through a user interface.

A corrected OCR word should not modify the original scanned image.

When OCR results change, re-evaluate related DocumentAnchors.

Do not silently remap saved vocabulary to different text.

---

# 23. Academic Export and Document Production

Integrate with Phase 3 and Phase 5.

Support:

- Export annotated PDF.
- Export flattened PDF copy.
- Export research notes as Markdown.
- Export research notes as JSON.
- Export selected quotes with source references.
- Export vocabulary references associated with the document.
- Optional separate study data export.

Do not embed private learning history inside PDFs without user action.

Provide export options:

```text
Include annotations
Include handwritten notes
Include comments
Flatten annotations
Include research summary as separate file
Include document bookmarks
Preserve editable forms
```

Only show options actually supported by the export engine.

Provide a compatibility preview or export summary.

Do not automatically include sensitive annotations in a shared document.

---

# 24. PDF Reading Themes and Export

Phase 1 introduced:

- Original.
- Ivory.
- Sepia.
- Ice Blue.
- Slate Dark.
- OLED Dark.

Preserve them all.

The document appearance filter is normally a viewing preference, not a document edit.

Rules:

- Never automatically invert exported PDF colors.
- Never permanently recolor academic diagrams because the reader uses dark mode.
- Never replace PDF text with white glyphs merely to achieve dark mode.
- Keep temporary display transformations separate from page content.

If a user explicitly requests a color-transformed PDF export, treat it as a distinct feature with an honest explanation of potential image and color changes.

Do not implement destructive color transformation as part of ordinary Save.

---

# 25. Password Protection and Encryption

Implement safe handling for protected PDFs.

Investigate:

- Password-protected open.
- Permissions.
- Encryption compatibility.
- Supported editing restrictions.
- Safe output encryption.

Respect document access restrictions.

Do not bypass owner restrictions through unsupported hacks.

Provide clear states:

```text
UNPROTECTED
PASSWORD_REQUIRED
OPENED_WITH_PERMISSIONS
EDITING_NOT_ALLOWED
UNSUPPORTED_ENCRYPTION
```

Store document passwords only when explicitly authorized and using suitable secure storage.

Do not log credentials.

Do not export passwords in normal backups.

If encryption-on-export is supported by the selected PDF engine, validate output with an independent reader.

Otherwise defer that capability.

---

# 26. Digital Signatures and Document Authenticity

Detect digital signatures when supported by a verified PDF library.

Distinguish:

- Visual handwritten signature.
- Image-based signature.
- Cryptographic PDF digital signature.

Do not present a simple signature image as a cryptographic signature.

Editing a digitally signed PDF can invalidate signatures.

Implement:

- Signature detection.
- Signed-document warning.
- Read-only recommendation.
- Export-copy workflow.
- Explicit user confirmation before operations that may invalidate signature validity.

Do not claim that incremental updates necessarily preserve every signature.

Do not implement cryptographic signing without a verified signature library and complete validation workflow.

Preserve signature information when performing read-only operations.

---

# 27. Redaction and Sensitive Content

Treat true redaction as a security-critical feature.

Never use a black rectangle or filled annotation as a substitute for permanent redaction.

True redaction may require:

- Removing underlying text.
- Removing or modifying relevant image data.
- Removing hidden text.
- Handling overlapping objects.
- Removing associated metadata where appropriate.
- Preventing recoverable source content from remaining in the exported file.

Only implement a Redact function when a verified PDF engine provides reliable redaction semantics or a carefully validated implementation is available.

Test with:

- Independent text extraction.
- Object inspection.
- Image inspection.
- Search.
- Copy/paste.
- Metadata inspection where relevant.

If proper redaction cannot be implemented safely, **do not expose a feature labeled Secure Redaction**.

Defer it and document the limitation.

Never create false confidence about permanently removed sensitive information.

---

# 28. Native Android Storage and Safe Export

Use Android Storage Access Framework.

Support:

- Document import.
- Create document.
- Export to chosen provider.
- Shared storage providers.
- Cloud document providers where supported.
- Proper URI permissions.
- Permission revocation.
- Provider write failures.

Avoid broad storage permissions.

Important:

Android's ACTION_CREATE_DOCUMENT does not overwrite an existing file automatically.

Do not assume it provides atomic replacement semantics.

Use a verified app-controlled staging file where practical.

Handle:

- Insufficient storage.
- Write cancellation.
- App termination.
- Provider failure.
- Document not found.
- Permission loss.
- Partial output.
- Duplicate filenames.

Do not report Save completed before the output is fully written and validated.

Maintain the source document when an export fails.

---

# 29. Native PDF Editing UX

Create an adaptive professional document workspace.

Use four primary modes:

```text
READ
ANNOTATE
EDIT
PAGES
```

## Read Mode

- Normal PDF reading.
- S Pen hover dictionary.
- Existing reading themes.
- Search.
- Research notes.

No accidental editing.

## Annotate Mode

- S Pen pen.
- Highlighter.
- Eraser.
- Lasso.
- Comments.
- Text selection.
- Annotation editing.

Preserve Phase 2 behavior.

## Edit Mode

- Insert text box.
- Select supported objects.
- Move.
- Resize.
- Delete.
- Form editing.
- Relevant document editing actions.

Show unsupported actions as unavailable rather than pretending to implement them.

## Pages Mode

- Page thumbnails.
- Multi-select.
- Reorder.
- Rotate.
- Delete.
- Duplicate.
- Insert.
- Merge/split workflow.

Remember the user's last mode when appropriate.

Confirm when changing modes would discard an in-progress edit.

---

# 30. S Pen Object Interaction

Build precise editing interactions.

Supported behaviors:

- Stylus tap to select.
- Drag to move selected editable objects.
- Resize using handles.
- Lasso existing ink.
- Hover tooltips.
- Stylus button shortcuts where supported.
- Finger scrolling and pinch zoom.
- Pencil-like precise positioning.

Use a formal gesture state machine.

Possible states:

```text
READ_IDLE
TEXT_SELECTION
INK_DRAWING
OBJECT_SELECTED
OBJECT_DRAGGING
OBJECT_RESIZING
FORM_EDITING
PAGE_DRAGGING
SAVE_IN_PROGRESS
```

Do not allow conflicting states simultaneously.

Handle ACTION_CANCEL and palm rejection.

Use PDF page coordinates for persistent object positions.

Respect zoom and rotation.

Do not transmit pen event streams to EVREN.

---

# 31. EVREN and Document Intelligence

Preserve the existing EVREN provider.

Do not require AI for core PDF editing.

Useful optional workflows:

### OCR Correction

The user explicitly selects uncertain OCR text and requests an AI-assisted correction suggestion.

### Technical Figure Explanation

The user selects a figure or page region and requests an explanation using a verified multimodal model.

### Table Explanation

The user selects a supported table region and requests an explanation.

### Academic Metadata Extraction

Suggest document title, authors, abstract, and keywords from extracted document content.

### Document Summary

Summarize a user-selected page or section.

All workflows must:

- Require user action.
- Respect privacy settings.
- Use minimal source context.
- Use EVREN's dynamic model registry.
- Check model capabilities.
- Handle unavailable models.
- Clearly identify AI-generated suggestions.
- Avoid changing source PDF content automatically.
- Preserve provenance.

Do not assume every EVREN model supports vision, OCR, or structured output.

Do not add a second incompatible AI provider implementation.

AI suggestions must never silently alter PDF data.

---

# 32. Security, Privacy and Resource Limits

Treat every PDF as untrusted input.

Handle:

- Malformed PDF structures.
- Large object graphs.
- Excessive decompression.
- Suspicious embedded JavaScript.
- External resource references.
- Unsupported attachments.
- Encryption.
- Path traversal through archives.
- Unexpected file types.
- Resource exhaustion.

Avoid automatically executing document actions.

Do not resolve external references without a user-authorized action.

Limit:

- Concurrent PDF mutations.
- OCR memory consumption.
- Temporary file sizes.
- Bitmap cache sizes.
- Export concurrency.
- Native allocations.
- Background tasks.

Delete sensitive temporary files according to a documented lifecycle.

Do not log PDF page text by default.

Never log EVREN credentials.

Review any added native libraries for:

- Supported ABIs.
- 64-bit compatibility.
- 16 KB memory page-size compatibility.
- Supply-chain integrity.
- License obligations.

Prepare for Google Play and Samsung Galaxy Store publication.

---

# 33. Testing, Verification and Performance

Build a meaningful, reproducible test suite.

## PDF Fixtures

Use licensed or internally generated fixture documents covering:

- Text-only PDF.
- Image-heavy PDF.
- Scientific article.
- Two-column paper.
- Scanned PDF.
- Rotated pages.
- Mixed page sizes.
- Password-protected PDF.
- Signed PDF.
- AcroForm.
- XFA or unsupported form.
- Existing annotations.
- Existing ink.
- Existing highlights.
- Existing comments.
- Embedded/subset fonts.
- Complex Unicode.
- Large document.
- Malformed document.

Keep test fixtures deterministic.

## Document Mutation Tests

Test:

- Insert page.
- Delete page.
- Duplicate page.
- Reorder page.
- Rotate page.
- Merge documents.
- Split document.
- Import pages.
- Undo.
- Redo.
- Save after interruption.
- Save after storage error.
- Cancel export.
- Reload output.

## Annotation Tests

Test:

- Ink export.
- Highlight export.
- FreeText export.
- Comment export.
- Third-party annotation import.
- Reopen after export.
- Annotation coordinate stability.
- Appearance streams.
- Dark-mode separation.
- No duplicate imported annotations.

## OCR Tests

Test:

- Searchable scanned PDF.
- Correct visible scan appearance.
- Text extraction from output.
- Text selection.
- Mixed digital/scanned content.
- Rotated scans.
- OCR correction.
- Text-layer alignment.
- Failed OCR recovery.

## Forms Tests

Test:

- Text field edits.
- Checkbox.
- Radio button.
- Choice field.
- Save and reopen.
- Read-only fields.
- Required-field behavior.
- Unsupported form warnings.
- Form appearance consistency.

## Data Integrity Tests

Test:

- Document revision changes.
- Stable page IDs.
- Reordering with existing notes.
- Deleting a page containing vocabulary captures.
- Splitting a document with annotations.
- Merging documents with duplicate page metadata.
- Source PDF fingerprint changes.
- Research Notebook references.
- Flashcard source links.
- Backup/restore after edits.

No unrelated user learning data may be deleted as a side effect of PDF page manipulation.

## Independent Compatibility Testing

Use independent PDF tools where available.

Candidates:

- qpdf validation.
- PDFBox parsing.
- Poppler tools.
- Adobe Acrobat.
- Foxit.
- Other compatible PDF readers.

Do not rely only on the same library that generated the output.

Compare:

- Page count.
- Text extraction.
- Annotation count.
- Visual rendering.
- Form values.
- Page rotation.
- Signature status.
- Document metadata where relevant.

## Performance

Measure:

- PDF open time.
- Page thumbnail generation.
- Document merge time.
- Split/export time.
- Ink export time.
- OCR throughput.
- Memory consumption.
- Native heap usage.
- UI frame timing.
- Save duration.

Use real measurements on available hardware.

Do not fabricate performance results.

## Hardware Tests

On Samsung Galaxy Tab S10 Ultra:

- S Pen object selection.
- S Pen drawing in Annotate mode.
- Finger scrolling in Edit mode.
- Palm rejection.
- Page reordering.
- Tablet landscape layout.
- Portrait layout.
- Split screen.
- DeX if available.
- Large PDF export.
- Recovery after application interruption.

If no device is connected, report hardware tests as unverified.

---

# 34. Definition of Done and Required Deliverables

Phase 6 is complete only when the implemented supported features are real, tested, and safe.

## Required Core Functionality

- Native Android application still builds.
- Phase 1–5 features continue working.
- Annotation exports preserve supported PDF annotations.
- Page organizer performs real PDF mutations.
- PDF merge and split work.
- Safe Save As works.
- Exported files can be reopened independently.
- Research notes and vocabulary references survive document page operations or are explicitly marked for recovery.
- OCR supports scanned-page processing.
- Searchable PDF export is correctly implemented or explicitly marked unsupported.
- User-created text boxes work in a verified editing/export format.
- Supported PDF forms can be filled and saved.
- Original PDFs are preserved by default.
- PDF signatures and protected-document limitations are handled safely.
- No false redaction or text-editing claims.
- No dependency on EVREN for document editing.

## Completion Report

Create:

`docs/PHASE_6_COMPLETION.md`

Include:

1. Existing repository audit.
2. PDF engine selection.
3. Licensing decisions.
4. Implemented PDF operations.
5. Deferred operations.
6. Annotation interoperability.
7. OCR implementation status.
8. Form compatibility.
9. Actual text editing capabilities.
10. Safe-save behavior.
11. Build results.
12. Automated tests.
13. Device tests.
14. Independent PDF validation results.
15. Performance measurements.
16. Security findings.
17. Document integrity findings.
18. Known limitations.
19. Risks requiring future work.
20. Phase 7 handoff recommendations.

Additional documentation:

```text
docs/architecture/pdf-edit-engine.md
docs/architecture/document-revisions.md
docs/architecture/pdf-operation-model.md
docs/architecture/page-identity.md
docs/architecture/annotation-interoperability.md
docs/architecture/pdf-export-pipeline.md
docs/architecture/ocr-text-layer.md
docs/architecture/pdf-form-engine.md
docs/architecture/safe-save.md
docs/research/pdf-editing-engine-evaluation.md
docs/research/native-pdf-text-editing-feasibility.md
docs/research/pdf-annotation-compatibility.md
docs/security/document-integrity.md
docs/security/pdf-import-threat-model.md
docs/testing/pdf-export-compatibility.md
docs/testing/phase-6-results.md
docs/testing/pdf-editing-performance.md
docs/PHASE_6_COMPLETION.md
```

## Implementation Sequence

Follow this order:

1. Inspect repository.
2. Verify Phase 1–5 build and tests.
3. Audit PDF engines and licenses.
4. Define editing abstractions.
5. Implement document revision tracking.
6. Implement safe working-copy management.
7. Implement Save As.
8. Implement page identity and mapping.
9. Implement page organizer.
10. Implement page mutation operations.
11. Implement merge/split.
12. Implement standard PDF annotation export.
13. Implement annotation import.
14. Implement S Pen ink export.
15. Implement research anchor preservation.
16. Implement text box insertion.
17. Implement supported AcroForm editing.
18. Extend OCR workflows.
19. Implement searchable PDF text-layer export when supported.
20. Evaluate genuine existing-text editing.
21. Implement verified limited text editing if feasible.
22. Implement security and signature awareness.
23. Implement adaptive Edit and Pages modes.
24. Integrate existing EVREN intelligence optionally.
25. Run automated tests.
26. Run independent PDF compatibility tests.
27. Run available device tests.
28. Measure performance.
29. Fix document-integrity defects.
30. Finalize documentation.
31. Generate Phase 6 completion report.
32. Prepare Phase 7 architecture handoff.

Prioritize:

**Correctness → Data Safety → Interoperability → S Pen UX → Performance → Advanced Features.**

Do not trade document integrity for feature count.

Do not automatically begin Phase 7.

### Final Definition of Success

The user opens an academic PDF on Samsung Galaxy Tab S10 Ultra, adds handwritten and text annotations, reorganizes pages, combines documents, fills forms, creates searchable scanned documents where supported, safely exports PDF files, and verifies that annotations open correctly in other PDF applications.

The user's academic comments, source quotations, vocabulary captures, and learning history must remain intact.

The application must clearly distinguish between editable native annotations, standard PDF annotations, page content modifications, and unsupported advanced editing operations.

**Build Lexpira Phase 6 now. Do not stop after architectural planning. Deliver working, validated Android functionality and a truthful engineering completion report.**
