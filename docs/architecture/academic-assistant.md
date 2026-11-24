# Academic Assistant UX & Multi-Script OCR

## Tablet-First Non-Occluding Reading UX (`AGENTS.md` Compliant)

- **Ask PDF Side Pane (`WorkspacePane.AskPdf`):** Hosted inside `ReaderWorkspaceScreen`'s adaptive split pane so the PDF remains unobstructed on large tablets (e.g. 14.6" Galaxy Tab S10 Ultra), with a modal bottom sheet fallback on compact screens.
- **Citation Jump Continuity:** Tapping any `[S#]` citation resolves via `AcademicCitationEngine.resolveCitationNavigation()`, updates an already-open tab via `externalNavigateToPage` (never duplicating tabs unnecessarily), and immediately dismisses any stale hover dictionary popup.
- **Pen Mode Isolation:** Ask PDF, Socratic, and Vision overlays never alter S Pen `InkMode.WRITE` / `ERASE` / `LASSO` isolation or hover-scroll cancellation guarantees.
- **Preview-Before-Save AI Research Notes:** Saving any Ask PDF answer opens an editable preview dialog before inserting a separate `AnnotationPayload.ResearchNote(isAiGenerated = true, aiProvenance = "<provider>/<model>")` — user-written notes are never silently overwritten.

## BYOK Visual Document Intelligence (`VisionAcademicService` & `VisionConsentDialog`)

- Accessible from lasso selections in `RegionOcrSheet` for **Equation -> LaTeX**, **Table -> Markdown/CSV**, and **Figure Explanation**.
- Strictly requires visible cropped bitmap preview confirmation (`VisionConsentDialog`), compresses strictly within `1 MiB` (`AiImageAttachment.MAX_BYTES`), routes exclusively to verified `VisionProvider` models, and provides 1-tap export to AI Research Note, Synthesis Matrix, or Formula FSRS Card.

## Socratic Academic Reading Assistant (`SocraticReadingService` & `SocraticReadingSheet`)

- Reads `document_metadata.domainHint` automatically so discipline context informs **Socratic Questions**, **Methodological Limitations**, and **Undergraduate / Graduate / Interdisciplinary** level adaptations.
- Streams progressively via SSE/NDJSON with explicit consent preview and cancellation.

## Multi-Script Offline OCR & Generalized Dictionary Packs

- **Consent-Gated `PdfView` OCR (`ConsentGatedPdfOcrProvider`):** Bridges AndroidX PDF `1.0.0-beta01` `PdfView.setOcrProvider(...)` strictly behind `mlKitEnabled && pdfViewOcrEnabled` consent toggles, returning spatial `OcrResult` (`getAllText`, `getText`, `getWordAt`, `getSearchBounds`).
- **Multi-Script OCR Selector (`OcrScript`):** Supports Latin, Chinese, Devanagari, Japanese, and Korean with runtime availability probing in `MlKitLanguageTools` and Settings UI (`SettingsScreen`).
- **Dictionary Pack Generalization:** Removed the orphaned `oewn-en-2025.json` asset and generalized `PackCapability` (`DEFINITIONS`, `SYNONYMS`, `ANTONYMS`, `EXAMPLES`, `IPA`, `FORMS`, `TRANSLATION_GLOSSES`, `TRANSLATED_EXAMPLES`) in `PackValidator` while preserving legacy capability aliases.
