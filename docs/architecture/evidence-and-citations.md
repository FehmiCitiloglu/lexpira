# Evidence & Academic Citation Engine

## Source-Grounded Verification (`AcademicCitationEngine`)

Implemented in `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/research/AcademicCitationEngine.kt`.

## Application-Assigned Trusted Citation IDs

1. The application — never the LLM — assigns immutable source IDs `[S1]`, `[S2]`, ..., `[Sn]` strictly to passages actually retrieved by `HybridRetrievalEngine` (or the user's selected passage).
2. Each `SourceCitation` records `documentId`, `documentTitle`, `documentRevisionId`, `stablePageId`, `pageIndex`, `chunkId`, `documentAnchorId`, `quotedText`, `quoteHash`, text offsets, and `PageRect` geometry.
3. After generation, `verifyAndBuildGroundedAnswer()` deterministically:
   - Sanitizes Markdown via `PromptInjectionGuard.sanitizeModelMarkdown()`.
   - Strips every fabricated `[S#]` reference not present in `allowedSources` and records them in `strippedFabricatedIds`.
   - Checks sentence-level lexical overlap against cited source chunks to assign `ClaimEvidenceStatus` (`SUPPORTED | PARTIALLY_SUPPORTED | INSUFFICIENT_EVIDENCE | UNVERIFIED`).

## Revision-Aware Citation Navigation

When a user taps a `[S#]` chip in `AskPdfPanel`, `resolveCitationNavigation(citation)` inspects live Room `document_revisions` and `document_page_identities`:
- **`Exact`:** Revision unchanged -> jumps directly to `livePageIndex` (and dismisses stale hover popups per `AGENTS.md`).
- **`RevisionChanged`:** If pages were reordered in Phase 7 Page Organizer, resolves the live page index via `stablePageId`, navigates cleanly, and displays a non-intrusive warning banner.
- **`PageDeletedOrUnavailable`:** If the cited page or PDF was deleted, refuses to silently jump to a wrong page and displays a dialog containing the preserved `quotedText`.
