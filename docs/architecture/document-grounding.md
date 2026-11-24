# Document Grounding & Hallucination Controls

## Grounding Modes (`AnswerGroundingMode`)

- **`SOURCE_GROUNDED` (Default):**
  - Strictly constrains answers to retrieved `<SOURCE_DATA>` passages.
  - If zero matching passages exist in the selected scope, `AcademicCitationEngine` immediately returns `ClaimEvidenceStatus.INSUFFICIENT_EVIDENCE` without calling the LLM to fabricate facts.
  - Every supported claim must carry a verified `[S#]` citation.
- **`MIXED_WITH_EXPLICIT_LABELS`:**
  - Instructs the model to visually separate `Document Evidence:` (with `[S#]` citations) from `General Background:` (explicitly marked as general knowledge).
- **`GENERAL_EXPLANATION`:**
  - Explicit opt-in mode for conceptual explanations not tied to retrieved PDF passages; never fabricates PDF citations.

## Multi-Document Comparison & Hierarchical Summarization (`DocumentComparisonEngine`)

- **8 Structured Comparison Dimensions:** `ResearchQuestion`, `Hypothesis`, `Methodology`, `Dataset`, `SampleSize`, `Findings`, `Limitations`, `FutureWork`.
- **Missing-Field Honesty:** A cell is marked `established = true` ONLY when the JSON sets `established: true`, supplies a non-blank value, AND references at least one valid application-assigned citation ID (`[S1]..[Sn]`). Fabricated or missing citations force the cell to `established = false` with value `"Not established in retrieved passages"`.
- **Hierarchy-Aware Long-Document Summarization:** Groups indexed PDF chunks by section/heading (never blindly concatenating hundreds of pages), summarizes bounded section batches first with `[S#]` verification, and synthesizes a final document summary preserving qualifiers and limitations.
