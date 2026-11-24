# Research Knowledge Graph, Concepts & Related Notes

## Source-Backed Research Concepts (`ResearchConceptService`)

Stored in Room v12 tables `research_concepts` and `concept_occurrences`:
- Every `ConceptOccurrenceEntity` references a concrete `documentId`, `documentRevisionId`, `pageIndex`, `chunkId`/`annotationId`, `relationType` (`DEFINES | MENTIONS | EXPLAINS | SUPPORTS | CONTRADICTS`), and verbatim `evidenceQuote`.
- **Explicit Provenance & Review Status:**
  - AI-extracted concepts are saved with `extractionMethod = "AI_EXTRACTED"`, `modelProvenance = "<provider>/<model>"`, `reviewStatus = "UNREVIEWED"`, and `confirmedByUser = false`.
  - Offline fallback extraction (`LOCAL_HEURISTIC`) works without any AI provider.
  - Users can confirm (`CONFIRMED`) or reject (`REJECTED`) candidate concepts directly in `ResearchConceptsSheet` inside Research Notebook and jump straight to source PDF pages.

## Offline-First Related Note Discovery (`RelatedNotesEngine`)

Implemented in `core/ai/domain/src/main/java/com/lexpira/core/ai/domain/rag/RelatedNotesEngine.kt` and integrated into `NoteDetailCard` in `:feature:research`:
- **100% Offline Tier (`OFFLINE_TFIDF_COSINE`):** Computes Unicode (English + Turkish) TF-IDF sparse cosine similarity across research note titles, bodies, quotes, and tags, surfacing shared terms and 1-tap `Link` (`RelationType.RELATED_TO`) actions without requiring any AI provider.
- **Optional Hybrid Tier (`HYBRID_TFIDF_AND_EMBEDDING`):** When matching `note_embeddings` exist for the active `EmbeddingProfile`, fuses lexical TF-IDF rank and dense cosine rank via Reciprocal Rank Fusion (`k = 60`), enabling cross-lingual note discovery (e.g., linking English and Turkish notes on the same topic).
