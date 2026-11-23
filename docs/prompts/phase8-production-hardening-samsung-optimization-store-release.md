# LEXPIRA — PHASE 8 MASTER IMPLEMENTATION PROMPT

## Production Hardening, Samsung Galaxy Tab Optimization, Premium UX, Multi-Provider AI Reliability, Security, Accessibility & Store Release

### Mission

You are the lead autonomous Android engineering agent responsible for executing **Phase 8 of Lexpira**.

Lexpira is a premium native Android application combining academic PDF reading, S Pen handwriting, advanced PDF editing, contextual dictionaries, language learning, spaced repetition, research notebooks, and multi-provider AI research assistance.

**Primary target device: Samsung Galaxy Tab S10 Ultra.**

Development environment: Hermes agent powered by MiMo, with specialized subagents when available.

Primary implementation language: Kotlin.

Application architecture: Native Android, Jetpack Compose, Android Views where appropriate, Jetpack Ink, Room, and the existing PDF and AI provider abstractions.

## Critical Requirement: Preserve Multi-Provider AI

Lexpira is NOT an EVREN-only application.

The user has customized the AI provider infrastructure during development.

EVREN is one possible provider among several.

**Do not revert, overwrite, replace, or simplify the existing multi-provider architecture.**

Inspect the actual implementation before modifying it.

Preserve all existing provider integrations and user configurations.

## Phase 8 Objective

Transform the existing application into a stable, polished, secure, high-performance, distribution-ready product.

The project has already undergone extensive feature development.

Phase 8 is fundamentally different from earlier phases.

Its priorities are:

1. Reliability.
2. Data integrity.
3. Responsiveness.
4. Premium tablet UX.
5. Native S Pen quality.
6. AI provider reliability.
7. Privacy and security.
8. Accessibility.
9. Performance and battery efficiency.
10. Automated verification.
11. Release engineering.
12. Store compliance.

**Do not introduce large new product features unless they are required to repair an existing workflow or satisfy a verified release requirement.**

---

# 1. Non-Negotiable Engineering Rules

1. Inspect the actual repository first.
2. Preserve all functional Phase 1–7 features.
3. Do not rewrite the application from scratch.
4. Do not replace major dependencies without measured justification.
5. Do not remove working AI providers.
6. Do not hardcode EVREN as the sole provider.
7. Do not hardcode Samsung-specific functionality where standard Android APIs suffice.
8. Do not depend on undocumented Galaxy AI interfaces.
9. Do not alter original PDF files without explicit authorization.
10. Do not risk losing annotations, notes, or study history.
11. Do not silently modify user AI settings.
12. Do not upload private documents automatically.
13. Do not add mandatory accounts.
14. Do not add unnecessary analytics or advertising SDKs.
15. Do not remove offline functionality.
16. Do not claim benchmark improvements without measurements.
17. Do not claim physical-device testing without a connected physical device.
18. Do not claim Galaxy Store or Google Play approval without actual store confirmation.
19. Do not commit signing keys, API credentials, or secrets.
20. Do not automatically publish the application.
21. Do not automatically accept legal agreements.
22. Do not submit the app to a store without explicit owner authorization.
23. Use official documentation to verify current policies.
24. Prefer measurable correctness over superficial optimization.
25. Use structured logs without recording sensitive document content.
26. Preserve build reproducibility.
27. Maintain compatibility with the intended device matrix.
28. Run automated tests after significant changes.
29. Maintain an auditable engineering record.
30. Deliver a complete final readiness report.

---

# 2. Phase 1–7 Repository Audit

Before implementation, inspect the entire existing repository.

Review available completion reports:

```text
docs/PHASE_1_COMPLETION.md
docs/PHASE_2_COMPLETION.md
docs/PHASE_3_COMPLETION.md
docs/PHASE_4_COMPLETION.md
docs/PHASE_5_COMPLETION.md
docs/PHASE_6_COMPLETION.md
docs/PHASE_7_COMPLETION.md
```

Audit these systems:

### PDF Foundation

- Document import.
- PDF rendering.
- Page navigation.
- Text selection.
- Search.
- Zoom.
- Reading themes.
- Large-document memory management.

### S Pen

- Hover.
- Pressure.
- Tilt.
- Stylus buttons.
- Ink rendering.
- Palm rejection.
- Eraser.
- Lasso.
- Undo/redo.

### Academic Annotation

- Text highlights.
- Paragraph comments.
- Margin notes.
- Research Notebook.
- Document anchors.
- Citation navigation.

### Dictionary and Translation

- Multi-sense dictionary.
- Offline vocabulary.
- Hover lookup.
- Contextual translation.
- OCR.
- Pronunciation.

### Learning Studio

- Vocabulary cards.
- FSRS.
- Review history.
- Learning sessions.
- Learning analytics.
- Anki/CSV export.

### PDF Editing

- Page operations.
- Merge/split.
- Annotation export.
- Save As.
- Forms.
- OCR text layers.
- Document revisions.

### AI Research

- Multi-provider registry.
- Provider credentials.
- Dynamic model discovery.
- Embeddings.
- Vector index.
- Hybrid RAG.
- Reranking.
- Source citations.
- Research assistant.
- Document comparison.

Create:

`docs/audit/phase-8-feature-inventory.md`

For each feature, record:

```text
Feature
Implementation location
Current status
Tests
Known defects
Device validation
Dependencies
Release criticality
Recommended action
```

Possible statuses:

- WORKING_AND_VERIFIED
- WORKING_WITH_LIMITATIONS
- PARTIALLY_IMPLEMENTED
- BROKEN
- NOT_IMPLEMENTED
- UNVERIFIED

Do not consider a feature complete merely because source files exist.

Run a clean build and all available tests before making major changes.

---

# 3. Subagent Orchestration

Use Hermes subagents if the runtime supports them.

## ArchitectureAuditAgent

Responsibilities:

- Module structure.
- Dependency analysis.
- Technical debt.
- Build reproducibility.
- Architecture integrity.
- Migration safety.

## PdfPerformanceAgent

Responsibilities:

- PDF parsing and rendering.
- Page cache optimization.
- Bitmap allocations.
- Large-document behavior.
- OCR workload.
- Document editing performance.

## StylusPerformanceAgent

Responsibilities:

- Ink latency.
- Hover responsiveness.
- Palm rejection.
- Input cancellation.
- Stroke performance.
- Pen/finger gesture conflicts.

## TabletUXAgent

Responsibilities:

- Tablet layouts.
- Reader ergonomics.
- Adaptive design.
- DeX integration.
- Settings organization.
- Workspace navigation.

## AIProviderReliabilityAgent

Responsibilities:

- Existing provider preservation.
- Model selection.
- Provider compatibility.
- Local server connectivity.
- Timeout/retry behavior.
- Privacy-aware fallback.
- RAG stability.

## DataIntegrityAgent

Responsibilities:

- Room migrations.
- Document anchors.
- Annotation recovery.
- Backup/restore.
- Import/export correctness.
- Crash recovery.

## SecurityPrivacyAgent

Responsibilities:

- Credential isolation.
- Secure storage.
- Network permissions.
- AI data disclosure.
- Dependency security.
- Threat modeling.

## AccessibilityAgent

Responsibilities:

- TalkBack.
- Keyboard navigation.
- Focus management.
- Contrast.
- Dynamic text.
- Touch targets.
- Alternative input.

## ReleaseEngineeringAgent

Responsibilities:

- Versioning.
- Signing.
- Build variants.
- AAB/APK.
- CI/CD.
- Store requirements.
- Release artifacts.

## QAAgent

Responsibilities:

- Test automation.
- Regression.
- Benchmarks.
- Test matrix.
- Defect classification.
- Release readiness.

Before parallel implementation, the orchestrator must define shared contracts.

Do not allow multiple subagents to edit the same files concurrently.

Do not treat a subagent's claims as verified results without inspecting its artifacts.

---

# 4. Release Scope and Quality Gates

Define a release candidate scope.

Classify defects:

### P0 — Release Blocker

Examples:

- Data loss.
- PDF corruption.
- Exposed credentials.
- Broken application startup.
- Unrecoverable database migration failure.
- Critical security vulnerability.
- Unintended document upload.
- Incorrect PDF export that destroys user data.

### P1 — High Severity

Examples:

- Core reading failure.
- Major S Pen drawing failure.
- Incorrect source citation navigation.
- Frequent crashes.
- Serious accessibility blockers.
- Broken offline study sessions.
- Unusable annotation save workflow.

### P2 — Medium Severity

Examples:

- Layout inconsistencies.
- Noncritical performance regressions.
- Secondary feature bugs.
- Recoverable provider errors.

### P3 — Low Severity

Examples:

- Cosmetic spacing inconsistencies.
- Minor animations.
- Nonessential UI refinements.

Do not publish with unresolved P0 defects.

Treat P1 defects as release blockers unless explicitly accepted by the owner with documented impact.

Create:

`docs/release/release-quality-gates.md`

Every release gate must have:

- Owner.
- Verification method.
- Test evidence.
- Status.
- Blocking severity.

---

# 5. Performance Measurement Infrastructure

Implement reproducible measurement infrastructure before optimization.

Use official Android tools where appropriate:

- Jetpack Macrobenchmark.
- Baseline Profiles.
- Android Studio Profiler.
- Perfetto.
- Memory Profiler.
- Frame timing metrics.
- Compose tracing.
- Android vitals after distribution.

References:

https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview

https://developer.android.com/topic/performance/baselineprofiles/overview

https://developer.android.com/topic/performance/tracing

Create a baseline report.

Record:

- Device model.
- Android version.
- Build variant.
- Thermal state when available.
- Battery condition.
- Screen refresh rate.
- PDF characteristics.
- Number of annotations.
- Dataset size.
- Test repetitions.
- Measurement method.

Never compare performance using inconsistent conditions without documenting the differences.

Measure P50, P90, and P95 when sufficient samples are available.

Do not fabricate results.

---

# 6. PDF Rendering Optimization

Investigate the actual selected PDF renderer.

Measure:

- First document open.
- First page visible.
- Page-to-page scroll.
- Rapid page navigation.
- Pinch zoom.
- Search highlighting.
- Annotation overlay rendering.
- Theme changes.
- Rotation.
- Document reopening.

Optimize:

- Visible-page prioritization.
- Thumbnail rendering.
- Bitmap cache policy.
- Render task cancellation.
- Page tile rendering where appropriate.
- Memory allocation.
- Native resource cleanup.
- Redundant page decoding.
- Unnecessary PDF session recreation.

Avoid caching full-resolution bitmaps for hundreds of pages.

Do not apply one cache strategy to all document sizes.

Consider separate caches for:

- Thumbnails.
- Visible-page tiles.
- Text geometry.
- OCR results.
- Annotation overlays.

Prevent the cache from retaining obsolete document revisions.

Measure memory before and after optimizations.

---

# 7. Large PDF Stress Testing

Create representative test documents.

Suggested scenarios:

- 5-page PDF.
- 50-page article.
- 200-page academic paper compilation.
- 500-page textbook.
- 1,000-page document.
- Image-heavy scanned textbook.
- Two-column journal articles.
- Mixed page sizes.
- Complex vector graphics.
- Large tables.
- Documents with thousands of annotations.

These are test categories, not performance claims.

Stress actions:

1. Open.
2. Scroll rapidly.
3. Zoom repeatedly.
4. Search.
5. Annotate.
6. Switch reading theme.
7. Open research panel.
8. Start background indexing.
9. Suspend application.
10. Restore application.

Monitor:

- Memory growth.
- Native allocations.
- Crashes.
- ANRs.
- Frame drops.
- Resource leaks.
- Recovery time.

Avoid optimizing benchmark fixtures at the expense of real documents.

---

# 8. S Pen Low-Latency Optimization

This is one of the highest-priority sections.

The writing experience must be responsive, stable, and natural.

Investigate:

- Actual MotionEvent delivery.
- Historical stylus samples.
- Input batching.
- Stroke rendering.
- Jetpack Ink authoring.
- Pressure normalization.
- Tilt normalization.
- Palm rejection.
- ACTION_CANCEL.
- FLAG_CANCELED.
- Stylus button events.
- Resource contention.

Use native low-latency drawing where supported.

Do not render every movement through an unnecessary Compose recomposition.

Avoid network, database, or PDF decoding work in the critical drawing path.

Measure:

- Input processing duration.
- Stroke rendering timing.
- Frame timing while drawing.
- Dropped frames.
- Large stroke behavior.
- Many short stroke behavior.
- Peak memory.

When direct physical pen-to-pixel latency cannot be measured, report the available proxy metrics instead of inventing hardware latency.

Do not claim parity with Samsung Notes without equivalent comparative testing.

---

# 9. Advanced Stylus Input Reliability

Test:

- Hover enter/move/exit.
- Touch down/move/up.
- Stylus button.
- Eraser.
- Finger scrolling.
- Pinch zoom.
- Palm contact.
- Screen edge contact.
- Multiple pointers.
- Window focus changes.
- App backgrounding.
- Split screen.
- Display rotation.

Ensure:

- No accidental ink in Read mode.
- No accidental scrolling during a valid pen stroke.
- Rejected strokes are rolled back correctly.
- Pen and finger interactions remain distinguishable.
- The current tool is visually clear.
- Hover popups do not interrupt writing.

Use only verified device capabilities.

Do not assume Bluetooth Air Actions or proprietary Samsung services are available.

Expose unsupported actions through graceful fallbacks.

---

# 10. Hover Dictionary Responsiveness

Optimize the Phase 4 signature feature.

Pipeline:

```text
S Pen Hover
    ↓
Stable Word Target
    ↓
Cached Text Geometry
    ↓
Local Dictionary Lookup
    ↓
Compact Preview
    ↓
Optional Contextual Expansion
```

Optimize:

- Word hit-testing.
- Coordinate mapping.
- Hover dwell.
- Popup placement.
- Dictionary index lookup.
- Context extraction.
- Cache hit rate.
- Stale request cancellation.

Do not perform OCR on every hover event.

Do not send remote AI requests during passive hovering.

Avoid frequent popup flickering.

The hover preview must respect the active PDF theme.

Preserve behavior when:

- The page is zoomed.
- Text is rotated.
- The document has multiple columns.
- A paragraph comment is open.
- The user enters Annotate mode.

Evaluate usability on the actual Galaxy Tab S10 Ultra.

---

# 11. Annotation and Editing Reliability

Stress-test:

- Vector ink.
- Text highlights.
- Paragraph comments.
- Margin notes.
- Lasso transformations.
- Undo/redo.
- Annotation imports.
- PDF exports.
- Multi-page selections.

Verify:

- Correct page anchoring.
- Correct zoom transforms.
- Correct rotation transforms.
- Stable annotation IDs.
- Reliable persistence.
- No duplicate annotations.
- No accidental source modification.

Test interruptions during:

- Stroke persistence.
- Annotation save.
- PDF export.
- Page reordering.
- Document merge.
- Database migration.

All incomplete edits must either be recoverable or clearly reported.

Do not claim true transactional writes when an external storage provider does not guarantee them.

---

# 12. Premium UX Design Audit

Review the entire product.

Primary user journeys:

1. Import academic PDF.
2. Read comfortably.
3. Use S Pen hover dictionary.
4. Save vocabulary.
5. Add academic annotation.
6. Create paragraph comment.
7. Review research notes.
8. Study vocabulary.
9. Ask AI about PDF.
10. Export edited document.

Evaluate:

- Number of interactions.
- Discoverability.
- Navigation complexity.
- Accidental actions.
- Modal interruptions.
- Toolbar clutter.
- Context switching.
- Error recovery.
- Visual hierarchy.

Create:

`docs/ux/phase-8-ux-audit.md`

Do not add new controls merely to make the interface look more feature-rich.

Prefer fewer, clearer controls.

The PDF itself must remain visually dominant in the reading experience.

---

# 13. Adaptive Tablet Workspace

Use Material 3 adaptive layout patterns where appropriate.

Primary target:

Samsung Galaxy Tab S10 Ultra.

Support:

- Large landscape.
- Portrait.
- Split screen.
- Floating windows.
- DeX.
- Different font scales.
- External keyboard and mouse.

Prepare graceful behavior on smaller supported Android tablets.

Suggested workspace arrangements:

### Reader

Large document viewport with minimal toolbars.

### Research

PDF plus supporting research panel.

### Annotation

PDF plus collapsible annotation tools.

### Vocabulary

Learning content with optimized card interaction.

### PDF Editing

Document canvas plus contextual property panel.

### AI Research

PDF plus source-grounded conversation panel.

Avoid fixed screen coordinates.

Use window dimensions and available space to determine layout.

Preserve state when pane arrangements change.

Do not reload or reparse the document unnecessarily during simple layout transitions.

---

# 14. Samsung DeX Optimization

Research current Samsung DeX guidance.

Reference:

https://developer.samsung.com/samsung-dex/overview.html

Implement or validate:

- Resizable windows.
- Window state restoration.
- Keyboard shortcuts.
- Mouse hover.
- Mouse wheel scrolling.
- Right-click context menus where appropriate.
- Keyboard focus.
- Drag-and-drop.
- External display layouts.
- Multi-window lifecycle.
- Clipboard integration.
- File picker behavior.

Suggested shortcuts:

```text
Ctrl + O: Open document
Ctrl + F: Search
Ctrl + S: Save working document
Ctrl + Shift + S: Save As
Ctrl + Z: Undo
Ctrl + Y / Ctrl + Shift + Z: Redo
Esc: Dismiss overlay
```

Respect platform conventions and avoid conflicting shortcuts.

Do not assume a particular modifier scheme is universal across all connected keyboards.

Make shortcuts discoverable.

Support keyboard-only navigation through primary controls.

Do not force a fixed tablet orientation.

---

# 15. Reading Appearance and Visual Comfort

Preserve all existing reading themes:

- Original.
- Ivory.
- Sepia.
- Ice Blue.
- Slate Dark.
- OLED Dark.

Test:

- Digitally embedded text.
- Scanned PDFs.
- Scientific charts.
- Tables.
- Colored diagrams.
- Ink annotations.
- Text highlights.
- OCR overlays.
- Dictionary popups.
- Research side panels.

Verify that dark mode does not hide essential information.

Avoid applying destructive color transformations.

Maintain separate settings for:

- App theme.
- PDF page appearance.
- Annotation colors.
- Brightness preferences where supported.
- Contrast settings.

Do not modify document bytes simply because the user changes a reading theme.

---

# 16. Accessibility and Alternative Input

Perform a full accessibility audit.

Support:

- TalkBack.
- Switch Access where feasible.
- Hardware keyboard.
- Mouse.
- Touch.
- S Pen.
- Font scaling.
- Contrast.
- Screen magnification.
- Focus indicators.

Implement correct Compose semantics.

Provide content descriptions for meaningful controls.

Avoid redundant descriptions for decorative icons.

Ensure accessible alternatives to:

- Hover-only dictionary lookup.
- Stylus-only note creation.
- Gesture-only commands.
- Drag-based page reordering.
- Lasso-only operations.

Test focus order.

Avoid inaccessible custom drawing controls.

Where handwriting canvas content cannot be semantically represented, expose related text and relevant controls separately.

Provide accessible progress announcements for OCR and indexing.

Use official Compose accessibility testing tools where available.

---

# 17. Multi-Provider AI Regression Audit

**Do not revert to an EVREN-only design.**

Inspect all existing providers.

Verify:

- Provider registration.
- Multiple connection instances.
- API key isolation.
- Model discovery.
- Model capability metadata.
- Per-task model selection.
- Custom endpoint support.
- Local model providers.
- Error handling.
- Streaming.
- Cancellation.
- RAG integration.
- Embedding model configuration.
- Reranking configuration.
- Provider health reporting.

Test available providers independently.

Preserve all user-created configurations.

Do not rename provider IDs without a migration plan.

Do not delete unknown providers merely because the current agent does not recognize them.

Treat extensions as first-class architecture participants.

---

# 18. AI Routing, Fallback and Privacy

Test capability-aware routing.

Tasks may include:

```text
DOCUMENT_QA
SUMMARIZATION
TRANSLATION
CONTEXT_EXPLANATION
EMBEDDING
RERANKING
VISION
OCR_ASSISTANCE
```

Ensure task routing respects:

- User-selected provider.
- Selected model.
- Actual capabilities.
- Offline mode.
- Network availability.
- Privacy settings.
- Approved fallback providers.
- Model availability.
- Budget restrictions.

Do not automatically send a private document to an unauthorized provider.

Do not silently fall back from local inference to cloud inference.

Do not reuse credentials across providers.

If a selected model is removed, display a meaningful error and offer compatible choices.

Do not silently change the user's model configuration.

---

# 19. Local Model and LAN Integration

Verify supported local-provider workflows.

Candidates:

- Ollama.
- LM Studio.
- Custom OpenAI-compatible servers.
- Device-supported on-device engines.

Android networking considerations:

- Tablet localhost is the tablet itself.
- Another computer on the LAN requires a reachable address.
- The server may bind only to loopback.
- Firewall restrictions may block connections.
- HTTP and HTTPS have different security implications.
- Android network permissions and cleartext policies apply.

Provide useful connection diagnostics.

Do not encourage users to expose local model services publicly without security controls.

Do not assume a model supports vision, tools, streaming, or embeddings merely because the endpoint is OpenAI-compatible.

Respect verified protocol capabilities.

---

# 20. Galaxy AI and On-Device Intelligence

Research publicly documented APIs.

Potential integration areas:

- Android ML Kit.
- ML Kit GenAI.
- AICore-supported features.
- On-device OCR.
- Language identification.
- Text recognition.
- Local translation.
- Supported Android sharing and text-processing features.
- Public Samsung SDK functionality.

Do not assume Samsung Notes' internal Galaxy AI features can be called by third-party applications.

Do not use private Samsung services.

Implement runtime capability discovery where supported.

Create a capability report:

```text
SUPPORTED_AND_TESTED
PUBLIC_API_AVAILABLE_NOT_TESTED
DEVICE_UNSUPPORTED
API_UNAVAILABLE
UNKNOWN
```

Never claim Galaxy AI support merely because the device has Galaxy AI features in Samsung applications.

If a public integration is unavailable, preserve the existing independent AI provider implementation.

The product must remain useful without Galaxy AI.

---

# 21. RAG and Research Reliability

Verify the Phase 7 research architecture.

Test:

- Document ingestion.
- Incremental indexing.
- OCR integration.
- Chunk boundaries.
- Sparse search.
- Dense search.
- Embedding compatibility.
- Reranking.
- Evidence selection.
- Grounded answers.
- Citation validation.
- Source navigation.

Critical requirement:

A provider change must not corrupt vector indexes.

Identify indexes by embedding profile, model revision, dimensions, and preprocessing version.

Do not query an incompatible index with a new embedding model.

If a model changes, require a compatible index or explicit reindexing.

Verify document revision changes invalidate the appropriate index entries.

Do not discard unrelated user notes or learning data during reindexing.

---

# 22. Research Answer Trustworthiness

Test grounded academic question answering.

Required behaviors:

- Cite actual source passages.
- Navigate to correct PDF regions.
- Preserve source quotes.
- Distinguish evidence from model interpretation.
- Handle insufficient evidence.
- Detect stale citations.
- Handle deleted and reordered pages.
- Avoid fabricated bibliography entries.
- Avoid fabricated study outcomes.

Use a fixed evaluation corpus.

Measure retrieval and citation quality with real relevance labels.

Do not treat generated answers as ground truth.

Preserve provider and model provenance.

Do not let AI outputs silently edit the original PDF.

---

# 23. Vocabulary and FSRS Reliability

Audit Phase 5.

Verify:

- VocabularyCapture migration.
- Multiple senses per word.
- Contextual source preservation.
- Card generation.
- FSRS algorithm version.
- Scheduler parameters.
- Review event history.
- Due calculations.
- Review transactions.
- Undo last review.
- Backup and restore.

Test:

- Timezone changes.
- Daylight saving changes.
- App restart.
- Missed study days.
- Duplicate grade submissions.
- Suspended cards.
- Database migrations.
- Deleted source documents.

Do not reset review history as part of a performance optimization.

Do not substitute a simplistic interval algorithm for the verified FSRS implementation.

Keep learning functional offline.

---

# 24. Security Hardening

Conduct a full security review.

Areas:

- AndroidManifest permissions.
- Exported components.
- Content providers.
- Intent handling.
- Deep links.
- File sharing.
- PDF import.
- Custom AI endpoints.
- Credential storage.
- Network security configuration.
- WebView usage, if any.
- Sensitive logs.
- Backup policies.
- Temporary files.
- Dependency vulnerabilities.

Treat PDFs as untrusted input.

Defend against:

- Malformed files.
- Excessive decompression.
- Resource exhaustion.
- Path traversal.
- Unsupported attachments.
- Unsafe external references.
- Embedded scripts.
- AI prompt injection.

Never automatically execute PDF-embedded instructions.

Never execute AI-generated code.

Do not allow PDF content to modify provider settings.

Use secure file handling and bounded resource consumption.

---

# 25. Data Integrity, Backup and Recovery

Audit user data persistence.

Critical user data includes:

- PDF references.
- Working document revisions.
- Ink strokes.
- Highlights.
- Research notes.
- Paragraph comments.
- Document anchors.
- Vocabulary captures.
- Learning cards.
- FSRS review history.
- User-created terminology.
- AI provider configuration.
- Model preferences.

Implement or validate backup and restore.

Requirements:

- Versioned backup schema.
- Integrity checks.
- Migration support.
- Duplicate-safe import.
- Conflict handling.
- User-visible progress.
- Recoverable failures.
- Clear privacy information.

Never include plaintext API keys in backups.

Do not assume Android Keystore keys can be transferred between devices.

When restoring a backup, require reconfiguration of credentials that cannot be recovered securely.

Test recovery after:

- Process death.
- Forced application termination.
- Low storage.
- Broken import.
- Failed export.
- Database migration failure.
- Revoked document URI.
- App upgrade.

Never silently erase user work during migration.

---

# 26. Battery, Thermal and Background Work

Audit:

- OCR preprocessing.
- RAG indexing.
- Embedding generation.
- PDF thumbnail generation.
- Dictionary pack updates.
- Model downloads.
- Backup tasks.

Use appropriate background work mechanisms.

Avoid unnecessary wake locks.

Avoid continuous background polling.

Respect battery constraints.

Support pause and cancellation.

Do not perform large indexing tasks every time the user opens the application.

Prioritize the active reader over background operations.

When feasible:

- Batch work.
- Reuse cached results.
- Process only changed documents.
- Respect network preferences.
- Use bounded concurrency.

Measure battery and thermal behavior on actual hardware when tooling permits.

Do not fabricate power consumption metrics.

---

# 27. Native Libraries and 16 KB Compatibility

Audit every native dependency.

Potential examples:

- PDFium.
- PDF editing engines.
- SQLite native extensions.
- Vector search libraries.
- OCR runtimes.
- Native model runtimes.
- Image processing libraries.

Verify:

- Supported ABIs.
- 64-bit compatibility.
- 16 KB page-size compatibility.
- ELF alignment.
- APK/AAB packaging.
- Native crash behavior.
- Dynamic library loading.
- Required Android versions.
- Licensing.

Use Android's official 16 KB page-size guidance.

Reference:

https://developer.android.com/guide/practices/page-sizes

Do not assume a successful debug build proves release bundle compatibility.

Inspect actual release artifacts.

Test on a 16 KB environment where available.

Record unverified architecture/device combinations.

---

# 28. Release Build Engineering

Implement reproducible release variants.

Verify:

- Application ID.
- Version name.
- Version code.
- Release signing.
- R8 configuration.
- Resource shrinking where safe.
- ProGuard keep rules.
- Baseline Profile packaging.
- Native symbols.
- Crash deobfuscation mappings.
- Dependency licenses.
- Debug logging removal.
- Release manifest.
- Sensitive configuration exclusion.

Build artifacts:

```text
Google Play:
Signed Android App Bundle (AAB)

Samsung Galaxy Store:
Supported APK or AAB artifact,
according to current Seller Portal requirements
```

Use separate store-specific configuration only when genuinely necessary.

Do not duplicate the application source tree per store.

Plan signing identity and app-update continuity carefully.

Do not assume different signing keys produce interchangeable updates.

Never commit private signing keys.

Do not create an irreversible publishing identity or signing decision without the owner's approval.

---

# 29. Google Play Compliance

Verify the latest official requirements.

References:

https://developer.android.com/google/play/requirements/target-sdk

https://support.google.com/googleplay/android-developer/

As of November 2026, Google Play requires new phone/tablet applications and updates to target API 36 or higher.

Verify whether later requirements have changed before finalizing.

Prepare:

- Correct target SDK.
- Required 16 KB native compatibility.
- Privacy policy.
- Data safety declaration.
- App content declarations.
- Permissions review.
- Content rating.
- Store listing.
- Accessibility audit.
- Device compatibility information.
- Current developer verification requirements.

## Testing Requirements

For eligible newly created personal developer accounts, investigate the applicable closed testing rules.

The currently documented requirement includes at least 12 continuously opted-in testers over 14 days before requesting production access.

Do not assume this applies to every account.

Do not invent test participation.

Do not claim the app passed the testing requirement until Play Console confirms eligibility.

Prepare internal and closed testing artifacts where appropriate.

Do not automatically submit anything to Play Console.

---

# 30. AI-Generated Content Policy

Review the actual Google Play policy applicable to the app's feature set.

The application may generate:

- Academic explanations.
- Summaries.
- Study cards.
- Contextual translations.
- Research outlines.
- AI chat responses.

Determine whether the current AI-generated content requirements apply to each exposed feature.

Implement appropriate safeguards.

Where required by current policy, provide a functional in-app mechanism to flag or report offensive generated content without leaving the application.

The reporting flow should:

- Clearly explain what is reported.
- Avoid automatically attaching private PDF content.
- Respect user consent.
- Minimize sensitive data.
- Offer appropriate local feedback.
- Never expose provider credentials.
- Avoid falsely claiming the report was delivered.

If a reporting backend is required but absent, document the blocker and implement an appropriate compliant mechanism before launch.

Do not assume every user-provided AI provider handles reports on Lexpira's behalf.

Distinguish user feedback, provider reports, and developer reports.

Do not silently transmit reports to third parties.

---

# 31. Samsung Galaxy Store Preparation

Verify current Samsung Seller Portal requirements.

References:

https://developer.samsung.com/galaxy-store/prepare.html

https://developer.samsung.com/galaxy-store/launch.html

https://developer.samsung.com/galaxy-store/distribution-guide.html

Prepare:

- Samsung developer account readiness checklist.
- Seller Portal registration requirements.
- Package identity.
- APK/AAB requirements.
- Signing requirements.
- Compatible Samsung devices.
- Store screenshots.
- Privacy policy.
- Support contact.
- Release notes.
- Country availability.
- Content rating.
- Required declarations.

Do not imply Samsung endorses Lexpira.

Do not use Samsung trademarks or Galaxy AI branding in misleading ways.

Do not claim exclusive Samsung features unless verified.

Evaluate Samsung's official Galaxy Store deployment automation, including available Fastlane or developer API support.

Do not invoke publishing endpoints automatically.

Generate deployment scripts with an explicit manual approval gate.

---

# 32. App Store Assets and Product Identity

Prepare the Lexpira product package.

Product name:

Lexpira.

Proposed subtitle:

Academic PDF Reader & Smart Notes.

Proposed tagline:

Read deeper. Remember more.

Before final publication, verify brand and package-name availability.

Do not assume the name is legally available.

Prepare:

- App icon specification.
- Adaptive icon.
- Splash screen.
- Color palette.
- Typography system.
- Store screenshots.
- Tablet screenshots.
- Feature graphics as required.
- Short description.
- Full description.
- Privacy policy text.
- Terms or legal notices where necessary.
- Support contact placeholders.
- Release notes.
- English and Turkish localization.

Do not invent owner contact details or legal entity information.

Do not publish placeholder contact information.

Use accurate screenshots from an actual application build.

Do not present static mockups as screenshots of finished functionality.

Do not advertise unverified features.

Store copy must clearly distinguish native offline features from optional external AI providers.

---

# 33. Continuous Integration and Release Validation

Implement or improve CI.

Preferred platform:

GitHub Actions if the repository already uses GitHub.

Respect existing CI infrastructure.

Required jobs:

```text
Static analysis
Formatting
Unit tests
Database migration tests
Instrumentation tests where available
Build validation
Dependency/license checks
Native binary compatibility checks
Release artifact generation
Artifact integrity verification
```

Use caching appropriately.

Keep CI credentials in secure secrets storage.

Never print secrets.

Do not upload private test PDFs to third-party services without permission.

Use generated or appropriately licensed test fixtures.

Produce:

- Debug APK.
- Release candidate APK/AAB when signing is configured.
- Test reports.
- Benchmark summaries.
- Dependency reports.
- Build provenance.
- Release checklist.

Optional:

- Automated versioning.
- Changelog generation.
- GitHub Release draft.
- Samsung deployment preparation.

Require explicit owner approval before public release, store submission, or irreversible account actions.

Do not automatically deploy production builds.

---

# 34. Final Acceptance, Release Decision and Deliverables

## Mandatory Release Gates

Phase 8 is release-ready only when:

### Stability

- App starts reliably.
- No known critical crashes.
- No unresolved data-loss defects.
- No known PDF corruption defects.
- Database migrations are tested.
- Background jobs do not destabilize reading.

### Native Pen

- S Pen handwriting works.
- Hover dictionary works where supported.
- Palm rejection behaves correctly.
- Finger scrolling remains usable.
- Ink annotations persist.
- No major regression in drawing responsiveness.

### PDF

- Large documents remain usable.
- Reading themes work.
- Annotation exports are verified.
- Source PDFs remain protected.
- Save/restore works.
- Page operations preserve or explicitly reconcile source anchors.

### Academic Features

- Research notes remain linked to valid sources or clearly report unresolved anchors.
- Dictionary lookups work.
- Vocabulary cards persist.
- FSRS scheduling is correct.
- OCR works within documented limits.
- Source-based research answers use validated references.

### AI

- Existing providers are preserved.
- Multiple providers remain configurable.
- Per-task routing works.
- Credentials remain isolated.
- Custom endpoints work where verified.
- Local-only mode never silently uses cloud services.
- Fallback respects consent.
- RAG indexes remain model-compatible.
- No unintended document upload occurs.

### UX

- Tablet layout is coherent.
- DeX is usable where supported.
- Touch and S Pen interactions are clear.
- Keyboard navigation works.
- Accessible alternatives exist for hover-based interactions.
- Reader remains the primary focus.

### Security

- No hardcoded production credentials.
- No known critical security vulnerabilities.
- Sensitive files and settings are handled safely.
- Permissions are justified.
- Backup and restore follow documented security rules.

### Distribution

- Release artifacts build.
- Required signing is configured securely or explicitly awaiting owner action.
- Native page-size compatibility is checked.
- Google Play compliance checklist is prepared.
- Samsung Galaxy Store checklist is prepared.
- Store listings accurately describe implemented functionality.
- Applicable AI content requirements are addressed.
- Required testing/verification is planned or completed with actual evidence.

## Final Release Decision

Produce one of:

```text
READY_FOR_INTERNAL_TESTING
READY_FOR_CLOSED_TESTING
READY_FOR_STORE_REVIEW
BLOCKED_BY_CRITICAL_ISSUES
```

Explain the decision using evidence.

Do not declare the application published unless an authorized store submission has actually been completed and confirmed.

## Required Documentation

Create or update:

```text
docs/audit/phase-8-feature-inventory.md
docs/audit/architecture-health.md

docs/performance/pdf-rendering.md
docs/performance/spen-latency.md
docs/performance/hover-dictionary.md
docs/performance/memory-analysis.md
docs/performance/battery-and-thermal.md
docs/performance/baseline-profiles.md

docs/ux/tablet-ux-audit.md
docs/ux/dex-compatibility.md
docs/ux/accessibility-audit.md
docs/ux/reading-ergonomics.md

docs/ai/provider-regression.md
docs/ai/model-routing-validation.md
docs/ai/galaxy-ai-capability-audit.md
docs/ai/rag-grounding-evaluation.md

docs/security/security-audit.md
docs/security/privacy-review.md
docs/security/credential-audit.md
docs/security/backup-and-recovery.md

docs/release/release-quality-gates.md
docs/release/google-play-checklist.md
docs/release/galaxy-store-checklist.md
docs/release/signing-strategy.md
docs/release/store-metadata.md
docs/release/release-notes.md
docs/release/rollback-plan.md

docs/testing/regression-report.md
docs/testing/device-test-matrix.md
docs/testing/performance-results.md
docs/testing/release-candidate-validation.md

docs/PHASE_8_COMPLETION.md
```

## Recommended Execution Order

1. Inspect repository.
2. Run baseline builds and tests.
3. Inventory Phase 1–7 features.
4. Inspect existing provider architecture.
5. Classify release-critical defects.
6. Fix data-integrity and security defects.
7. Establish performance benchmarks.
8. Optimize PDF rendering.
9. Optimize S Pen input.
10. Optimize hover dictionary.
11. Fix annotation and editing regressions.
12. Improve tablet reading UX.
13. Improve adaptive layouts.
14. Validate DeX.
15. Complete accessibility audit.
16. Validate all AI provider integrations.
17. Validate model routing and fallbacks.
18. Validate local inference connectivity.
19. Evaluate public Galaxy AI integration capabilities.
20. Validate RAG citations and embedding indexes.
21. Validate vocabulary and FSRS persistence.
22. Optimize background indexing and OCR.
23. Audit battery and memory.
24. Validate backup and restore.
25. Run security review.
26. Verify native 16 KB compatibility.
27. Prepare release build configuration.
28. Verify Google Play requirements.
29. Verify Galaxy Store requirements.
30. Address applicable AI content policies.
31. Prepare store assets and localization.
32. Implement release CI workflows.
33. Run complete regression suite.
34. Run available physical-device tests.
35. Fix all P0 and release-blocking P1 defects.
36. Produce release artifacts where credentials and environment permit.
37. Complete release readiness documentation.
38. Generate final Phase 8 completion report.

Do not skip critical blockers merely to finish the checklist.

## Final Definition of Success

Lexpira should feel like a cohesive, premium, native Samsung tablet application.

The user can open a large academic PDF, read comfortably in a dark theme, use S Pen hover to understand complex vocabulary, annotate paragraphs, write naturally, manage research notes, review saved words, edit and safely export PDF documents, and consult an AI research assistant using whichever compatible providers they have configured.

The application must remain stable when offline.

It must protect source documents and study history.

It must not depend on EVREN or any single AI provider.

It must be demonstrably fast, recoverable, accessible, and ready for controlled testing.

Store publication must remain subject to the owner's explicit approval.

**Start by inspecting the real Lexpira repository and running the existing tests. Execute Phase 8 incrementally, prioritize actual defects, verify every major result, and produce a trustworthy release-readiness report.**

**Do not stop after creating a plan. Do not publish the app automatically.**
