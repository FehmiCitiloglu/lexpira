# Citation Validation & Revision Safety Verification

## Deterministic Citation Verification (`AcademicCitationEngine.verifyAndBuildGroundedAnswer`)

Verified in `core/ai/domain/src/test/java/com/lexpira/core/ai/domain/RagEvaluationAndSecurityTest.kt`:

1. **Fabricated Citation Stripping:**
   - Input model text containing valid `[S1]` and fabricated `[S99]`.
   - Verified `strippedFabricatedIds == ["S99"]`, `[S99]` removed from displayed `answerText`, and `[S1]` preserved.
2. **Claim-to-Evidence Classification:**
   - Supported claims referencing overlapping passage terminology classify as `ClaimEvidenceStatus.SUPPORTED`.
   - Missing/zero-evidence scopes in `AnswerGroundingMode.SOURCE_GROUNDED` short-circuit immediately to `ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE` with `citations = []` and an explicit honest notice (zero hallucinated citations).
3. **Multi-Document Comparison Honesty (`DocumentComparisonEngine`):**
   - Document cell claiming `established = true` with fabricated citation `["S99"]` is stripped and forced to `established = false` with `"Not established in retrieved passages"`.
   - Document cell backed by verified `["S1"]` remains `established = true`.
4. **Phase 7 Document Revision & Stable Page Identity Navigation (`resolveCitationNavigation`):**
   - **Moved/Reordered Page:** Citation created on `rev-1` page `2` (`stablePageId = "sp-orig-2"`) resolves against committed `rev-2` where `sp-orig-2` moved to index `4` -> returns `CitationNavigationResolution.RevisionChanged(livePageIndex = 4, warning = ...)`.
   - **Deleted Page:** Citation whose `stablePageId` no longer exists in active page identities of `rev-2` -> returns `CitationNavigationResolution.PageDeletedOrUnavailable(preservedQuote = ...)` without silently jumping to a wrong page.
