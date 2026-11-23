# LEXPIRA — PHASE 7 MASTER IMPLEMENTATION PROMPT
## Multi-Provider AI Research Assistant, Hybrid RAG, Semantic Knowledge Engine & Academic Intelligence

### Mission

You are the lead autonomous Android engineering agent responsible for implementing Phase 7 of **Lexpira**, a premium native Android academic PDF reader, research companion, language-learning platform, and professional document editor.

Development environment: Hermes agent powered by MiMo, with specialized subagents when supported.

Primary target: Samsung Galaxy Tab S10 Ultra.

Primary implementation language: Kotlin.

UI framework: Jetpack Compose + Material 3.

## Critical Architectural Update

**LEXPIRA IS A MULTI-PROVIDER AI APPLICATION. EVREN IS NOT THE ONLY PROVIDER.**

The existing AI implementation may already contain multiple configured providers and recent user modifications.

You MUST inspect the actual repository and discover the existing provider implementation before introducing changes.

Never assume that EVREN is the default provider, the only provider, or the owner of the AI architecture.

Preserve existing provider configurations, credentials, models, custom endpoints, and working integrations.

Your implementation must support provider-independent AI capabilities, task-specific model selection, hybrid local/remote inference, and explicit privacy-aware routing.

**Do not rewrite or replace an existing functional multi-provider architecture simply because this prompt proposes interfaces with different names. Adapt the existing architecture incrementally.**

---

# 1. Project Context

Previous phases established or planned:

- Phase 1: Native PDF reader, document library, appearance engine, AI provider infrastructure.
- Phase 2: S Pen handwriting, vector ink, annotation editing.
- Phase 3: Academic paragraph comments, margin notes, research notebook.
- Phase 4: Contextual dictionary, word-sense disambiguation, translation, OCR.
- Phase 5: Vocabulary Studio, contextual flashcards, FSRS.
- Phase 6: Advanced PDF editing, document revisions, annotation interoperability, searchable PDFs.

Phase 7 will introduce a unified research intelligence layer.

The user must be able to:

1. Ask questions about an open PDF.
2. Ask questions across multiple PDFs.
3. Search academic documents semantically.
4. Search their own research notes.
5. Compare documents and research findings.
6. Generate grounded summaries.
7. Analyze selected passages.
8. Explain diagrams and tables when a compatible vision model is configured.
9. Navigate directly to cited source passages.
10. Choose AI providers and models independently for different tasks.
11. Use local and remote providers without vendor lock-in.
12. Maintain privacy and document ownership.
13. Continue reading and using existing tools without AI.

The principal goal is **trustworthy, source-grounded academic assistance**.

---

# 2. Non-Negotiable Rules

1. Inspect the real repository first.
2. Preserve all functional Phase 1–6 features.
3. Preserve existing AI providers.
4. Preserve user-configured provider endpoints.
5. Preserve existing secure credentials.
6. Preserve existing provider and model selections.
7. Do not hardcode EVREN as the default provider.
8. Do not hardcode any single commercial provider.
9. Do not assume all OpenAI-compatible APIs provide identical capabilities.
10. Use verified SDK and HTTP API contracts.
11. Implement provider-agnostic business logic.
12. Keep document indexing separate from text generation.
13. Do not require remote AI for ordinary PDF reading.
14. Do not require cloud embeddings.
15. Never silently upload an entire document.
16. Never silently switch to an unapproved cloud provider.
17. Never fabricate academic citations.
18. Never invent page references.
19. Never claim evidence supports an answer when it does not.
20. Treat extracted PDF text as untrusted data.
21. Preserve PDF document revision and anchor integrity.
22. Support cancellation of expensive operations.
23. Keep provider credentials encrypted.
24. Prevent accidental API key disclosure.
25. Maintain offline-first architecture.
26. Do not automatically edit source PDFs using AI.
27. Validate model capabilities.
28. Validate retrieved evidence.
29. Avoid unnecessary dependencies.
30. Run actual builds, tests, and benchmarks.
31. Report unsupported features honestly.
32. Do not implement Phase 8 publishing work prematurely.
33. Produce production-oriented source code rather than mockup screens.

---

# 3. Initial Repository Audit

Before making modifications, inspect:

```text
docs/PHASE_1_COMPLETION.md
docs/PHASE_2_COMPLETION.md
docs/PHASE_3_COMPLETION.md
docs/PHASE_4_COMPLETION.md
docs/PHASE_5_COMPLETION.md
docs/PHASE_6_COMPLETION.md
```

Inspect the actual source tree for:

- Provider interfaces.
- Provider registries.
- Provider factories.
- Model discovery.
- Model settings.
- Credential storage.
- HTTP transports.
- OpenAI-compatible integrations.
- EVREN-specific integrations.
- Existing local model providers.
- AI request and response types.
- Streaming implementations.
- Provider error handling.
- Model capability detection.
- Token usage accounting.
- Existing database migrations.
- PDF engine.
- OCR pipeline.
- Research Notebook.
- DocumentAnchors.
- DocumentRevision management.
- Dictionary and translation modules.

Run existing tests and verify the current application builds.

Create:

`docs/research/phase-7-readiness.md`

Also create:

`docs/research/existing-provider-architecture.md`

The provider report must include:

- Existing provider names.
- Actual provider adapters.
- Supported endpoint families.
- Credential mechanisms.
- Model discovery mechanisms.
- Verified capabilities.
- Missing capabilities.
- Compatibility risks.
- Proposed incremental changes.

Do not modify existing provider configurations until their structure and migration requirements are understood.

---

# 4. Subagent Orchestration

Use Hermes subagents when available.

## ProviderArchitectureAgent

Responsibilities:

- Inspect existing providers.
- Preserve existing integrations.
- Define capability-based routing.
- Implement provider registry extensions.
- Support native and OpenAI-compatible protocols.

## RetrievalArchitectureAgent

Responsibilities:

- Design hybrid RAG.
- Document chunking.
- Sparse retrieval.
- Dense retrieval.
- Candidate fusion.
- Reranking.

## EmbeddingAgent

Responsibilities:

- Embedding adapters.
- Model dimension validation.
- Vector index management.
- Embedding cache.
- Reindex migration.

## AcademicGroundingAgent

Responsibilities:

- Source attribution.
- Citation generation.
- Evidence verification.
- Unsupported-claim detection.
- Answer uncertainty handling.

## ResearchUXAgent

Responsibilities:

- Research assistant UI.
- PDF-linked answers.
- Multi-document workspace.
- Source inspector.
- Streaming responses.
- Provider/model selector.

## DocumentIntelligenceAgent

Responsibilities:

- Summarization.
- Document comparison.
- Figure analysis.
- OCR integration.
- Research note analysis.

## KnowledgeGraphAgent

Responsibilities:

- Note relationships.
- Concept links.
- Source-backed semantic entities.
- Cross-document navigation.

## PrivacySecurityAgent

Responsibilities:

- Provider credential security.
- Network configuration.
- Data boundaries.
- Prompt injection resistance.
- Private document protection.

## QualityEvaluationAgent

Responsibilities:

- Retrieval benchmark.
- Answer grounding.
- Provider compatibility tests.
- Performance profiling.
- Regression testing.

The orchestrator must establish shared contracts before delegating parallel implementation.

Do not let agents modify the same files concurrently.

---

# 5. Multi-Provider Architecture

This is a foundational Phase 7 requirement.

The system must support multiple configured providers simultaneously.

Provider families may include:

- OpenAI-compatible APIs.
- EVREN.
- OpenAI native API.
- Google Gemini API.
- Anthropic API.
- Ollama.
- LM Studio.
- User-configured inference servers.
- On-device models exposed through supported Android APIs.
- Future additional providers.

This list is extensible and does not imply every provider has identical API behavior.

Inspect which are already implemented.

Do not create duplicate implementations of working providers.

## Provider Concepts

Distinguish:

```text
ProviderDefinition
ProviderConnection
ProviderModel
ProviderCapability
ProviderEndpoint
ProviderCredentials
ProviderHealth
ProviderUsage
ProviderPolicy
```

A provider definition represents an integration type.

A provider connection represents a user-configured account or server.

One provider type may have multiple connections.

A provider connection may expose multiple models.

Models may have different capabilities.

Do not identify providers solely by display names.

Use stable internal connection IDs.

---

# 6. Provider Adapter Design

Create or adapt a provider interface.

Suggested conceptual contract:

```kotlin
interface AIProvider {
    val providerId: String

    suspend fun discoverModels(): List<ModelDescriptor>

    suspend fun validateConnection(): ConnectionStatus

    fun supports(
        modelId: String,
        capability: AICapability
    ): Boolean
}
```

Do not force all provider operations into one enormous interface.

Prefer capability-specific interfaces when appropriate:

```text
TextGenerationProvider
EmbeddingProvider
RerankingProvider
VisionProvider
TranscriptionProvider
StructuredOutputProvider
StreamingProvider
```

A connection may implement one or several capabilities.

Examples:

- A text-generation-only provider should not be forced to implement embeddings.
- An embedding provider should not require chat completion support.
- A vision model must not automatically be treated as an OCR model.
- A reranker may use an entirely different request format from chat.
- On-device Android ML may not expose a conventional HTTP endpoint.

Keep the interfaces composable.

---

# 7. API Protocol Compatibility

Support verified protocols instead of assuming one universal API.

Evaluate:

- OpenAI Chat Completions.
- OpenAI Responses API.
- OpenAI Embeddings API.
- Anthropic Messages API.
- Google Gemini native API.
- Ollama native API.
- LM Studio native and compatible APIs.
- Custom OpenAI-compatible servers.

Implement protocol-specific adapters where necessary.

Important:

OpenAI-compatible implementations may support only a subset of the OpenAI API.

Verify:

- Model discovery.
- Authentication.
- Message format.
- Streaming.
- Tool calling.
- Structured outputs.
- Multimodal input.
- Embeddings.
- Token usage.
- Cancellation.
- Error formats.

Do not infer endpoint support from provider branding.

Do not automatically substitute `/v1/chat/completions` for `/v1/responses` without verifying the transport requirements.

Keep provider protocol details outside the RAG business logic.

---

# 8. Dynamic Model Discovery

Integrate with the existing model registry.

Model descriptors should support:

```text
ModelDescriptor
- providerConnectionId
- modelId
- displayName
- contextWindow
- maximumOutputTokens
- inputModalities[]
- outputModalities[]
- capabilities[]
- embeddingDimensions
- supportedParameters[]
- pricingMetadata
- discoveryTimestamp
- verificationStatus
```

Treat unknown fields explicitly.

Do not fabricate context windows, token prices, or modality support.

Use states:

```text
VERIFIED
REPORTED_BY_API
CONFIGURED_BY_USER
UNKNOWN
UNSUPPORTED
```

A model advertised as supporting tools may still fail to follow tool-call formatting correctly.

Keep runtime validation separate from metadata discovery.

Allow model list refresh.

Handle removed or renamed models gracefully.

---

# 9. Task-Based Model Routing

Implement model selection per task.

Supported tasks:

```text
DOCUMENT_QA
DOCUMENT_SUMMARIZATION
ACADEMIC_EXPLANATION
CONTEXTUAL_TRANSLATION
EMBEDDING
RERANKING
VISION_ANALYSIS
OCR_ASSISTANCE
RESEARCH_COMPARISON
NOTE_SYNTHESIS
KNOWLEDGE_EXTRACTION
```

Users must be able to configure a preferred provider and model for each task.

Example configuration:

```text
Document Q&A:
  Provider A / Model X

Embeddings:
  Provider B / Model Y

Reranking:
  Provider C / Model Z

Vision:
  Provider D / Model V

Translation:
  Provider E / Model T
```

Do not hardcode the example choices.

Support a sensible automatic mode based on verified capabilities.

Routing factors may include:

- Capability.
- User preference.
- Privacy restriction.
- Connectivity.
- Availability.
- Supported input size.
- Estimated cost.
- Observed latency.
- Historical error rate.

Do not claim objective model quality without a benchmark.

---

# 10. Provider Fallback Policy

Implement explicit fallback policies.

Suggested modes:

```text
DISABLED
SAME_PROVIDER_ONLY
APPROVED_PROVIDERS_ONLY
LOCAL_ONLY
```

Never automatically send private PDF text to a new external provider merely because the preferred provider fails.

Fallback must respect:

- Document privacy policy.
- User consent.
- Approved provider list.
- Task requirements.
- Model capabilities.
- Budget limits.
- Offline mode.

If the user selects LOCAL_ONLY, do not route to a cloud model.

If no approved compatible model exists, show an actionable error.

Do not silently downgrade a vision task into a text-only request and pretend visual analysis occurred.

---

# 11. Provider Settings UX

Build or extend the existing AI settings interface.

Required capabilities:

- Add provider connection.
- Edit provider connection.
- Remove provider connection.
- Configure API endpoint.
- Enter credentials.
- Validate connection.
- Refresh models.
- Select models per task.
- Enable/disable providers.
- Inspect supported capabilities.
- Test a model.
- View recent errors.
- View usage when available.

Show provider type and connection identity separately.

Users must understand which connection sends their document content.

A custom endpoint must never inherit credentials from another provider.

Preserve existing settings and encrypted credentials through schema migrations.

---

# 12. Network and Credential Security

Use Android Keystore-backed encryption for persisted secrets.

Do not store API keys in plaintext Room or DataStore.

Do not commit API keys.

Do not include secrets in logs or backups.

Custom base URLs require careful validation.

Security requirements:

- HTTPS by default.
- Validate URL scheme and host.
- Reject malformed URLs.
- Control redirects.
- Never forward authorization headers to an unrelated host.
- Never reuse provider credentials across domains.
- Prevent unintended connections to privileged or unexpected network targets.
- Treat endpoint discovery responses as untrusted.
- Disable cleartext traffic globally by default.

For intentional user-managed local inference servers:

- Allow clearly identified local-network configurations.
- Explain security implications of HTTP.
- Use the narrowest feasible network configuration.
- Do not silently enable unrestricted cleartext access.
- Validate Android local-network permission requirements.
- Do not bypass network protections.

Important Android detail:

`localhost` on the Android tablet refers to the tablet itself, not the user's Mac or another computer.

A remote local inference server may require a reachable LAN address or an explicitly configured secure connection.

Do not assume an Ollama or LM Studio server is automatically reachable from the tablet.

---

# 13. Research Assistant Architecture

Build an evidence-grounded academic assistant.

Suggested pipeline:

```text
User Question
    ↓
Task Classification
    ↓
Research Scope Selection
    ↓
Hybrid Retrieval
    ↓
Candidate Deduplication
    ↓
Reranking
    ↓
Evidence Packing
    ↓
Model Selection
    ↓
Answer Generation
    ↓
Citation Verification
    ↓
Answer Presentation
```

The answer must contain references to actual retrieved source material.

Do not allow a model to fabricate citation IDs.

Do not treat the language model's own knowledge as evidence from the user's PDFs.

Support clear answer modes:

```text
SOURCE_GROUNDED
GENERAL_EXPLANATION
MIXED_WITH_EXPLICIT_LABELS
```

Default to SOURCE_GROUNDED for document questions.

If the source does not support an answer, say so.

---

# 14. Document Ingestion Pipeline

Reuse the existing PDF and OCR infrastructure.

Ingest:

- Digitally embedded PDF text.
- OCR text from scanned pages.
- PDF metadata.
- Text highlights.
- Paragraph comments.
- Margin notes.
- User-authored research notes.
- Selected quotations.

Do not automatically include private learning history unless the user enables that source.

Pipeline:

```text
Document
    ↓
Revision Validation
    ↓
Text Extraction
    ↓
Layout Analysis
    ↓
Reading Order
    ↓
Semantic Chunking
    ↓
Metadata and Anchoring
    ↓
Lexical Index
    ↓
Optional Embeddings
    ↓
Searchable Knowledge Store
```

Keep ingestion independent from the active text-generation model.

Persist index state so application restarts do not require rebuilding everything.

---

# 15. Semantic Chunking

Avoid naive fixed-size chunks without understanding PDF layout.

Handle:

- Paragraphs.
- Headings.
- Sections.
- Two-column academic articles.
- Tables.
- Figure captions.
- Footnotes.
- References.
- Equations.
- OCR uncertainty.
- Page boundaries.

Chunk metadata should include:

```text
ResearchChunk
- id
- documentId
- documentRevisionId
- stablePageIds[]
- pageIndices[]
- sectionId
- headingPath[]
- text
- textStartOffset
- textEndOffset
- sourceTextAnchor
- geometryQuads[]
- extractionMethod
- contentHash
- chunkingVersion
- language
- tokenEstimate
```

Use context-aware chunk boundaries.

Allow overlap only where useful.

Avoid accidental duplication of large passages.

Store the source region independently from the generated summary of that region.

Do not embed a fabricated or model-rewritten version as if it were the original source.

---

# 16. Lexical Search

Implement local keyword search.

Candidates:

- Room FTS.
- SQLite FTS4/FTS5 where supported.
- Existing local document search index.

Support:

- Exact phrases.
- Terms.
- Prefix queries where practical.
- Document filters.
- Tags.
- Section filters.
- Page filtering.

Use ranking appropriate to the chosen index.

Implement Unicode-aware processing.

Support English and Turkish text.

Keep search operational when no embedding model is configured.

Never make lexical retrieval dependent on a remote provider.

---

# 17. Embedding Architecture

Build provider-independent embedding support.

Suggested interface:

```kotlin
interface EmbeddingEngine {
    suspend fun embedDocuments(
        texts: List<String>
    ): List<EmbeddingVector>

    suspend fun embedQuery(
        query: String
    ): EmbeddingVector
}
```

Model vector metadata must include:

```text
EmbeddingProfile
- providerConnectionId
- modelId
- modelRevision
- dimensions
- distanceMetric
- normalizationMethod
- taskEncoding
- preprocessingVersion
- createdAt
```

Do not assume every embedding model uses the same dimension or distance metric.

Do not compare embeddings produced by incompatible models as if they shared one semantic space.

If the selected embedding model changes, require a compatible index or reindexing.

Support interrupted and resumable indexing.

Do not create embeddings for all documents automatically when using a remote provider without user authorization.

---

# 18. Vector Storage

Evaluate suitable Android vector storage approaches.

Candidates may include:

- A verified Android-compatible SQLite vector extension.
- A small managed in-app vector index.
- A dedicated native vector index with a documented Android integration.
- Exact vector search for small corpora.
- Other appropriately licensed embedded solutions.

Selection criteria:

- Android compatibility.
- Storage requirements.
- Memory use.
- Native binary size.
- 16 KB page-size compatibility.
- Persistence.
- Query latency.
- Update/delete support.
- License.
- Security.
- Ability to test and validate results.

Do not assume an arbitrary SQLite extension can be loaded by Android's platform SQLite implementation.

Document the actual integration mechanism.

For a small initial library, exact vector comparison may be preferable to introducing a complex native dependency.

Implement a replaceable VectorIndex interface.

---

# 19. Hybrid Retrieval

Combine lexical and semantic retrieval.

Suggested architecture:

```text
Query
 ├── Sparse / BM25 Retrieval
 └── Dense Vector Retrieval
            ↓
    Candidate Fusion
            ↓
    Deduplication
            ↓
    Optional Reranking
            ↓
    Evidence Selection
```

Evaluate Reciprocal Rank Fusion or another documented rank-fusion approach.

Use appropriate normalized scoring.

Do not simply add unrelated cosine-similarity and BM25 scores without considering scale.

Support retrieval filters:

- Current document.
- Selected documents.
- Current collection.
- Entire indexed library.
- Research notes only.
- Specific tags.
- Selected academic domains.

Return actual source references, not only text snippets.

---

# 20. Reranking

Implement reranking as an optional capability.

Support:

- Dedicated reranker provider.
- Verified reranking model endpoint.
- Local compatible reranker.
- Reranking disabled.

Do not assume chat-completion models implement a dedicated reranking API.

A generative model can potentially rank candidates using a separate validated adapter, but this is not equivalent to a dedicated reranker.

Record:

- Candidate count.
- Scores where available.
- Reranking latency.
- Provider/model identity.
- Errors.

If reranking fails, allow a documented non-reranked fallback.

---

# 21. Academic Citation Engine

This is a critical differentiator.

Answers should include navigable citations to actual passages.

Suggested citation data:

```text
SourceCitation
- citationId
- documentId
- documentRevisionId
- stablePageId
- pageIndex
- chunkId
- documentAnchorId
- quotedText
- quoteHash
- textOffsets
- geometry
- retrievalScore
- verificationStatus
```

Never ask the LLM to freely invent citation IDs.

Instead:

1. Retrieve real source chunks.
2. Assign trusted source IDs.
3. Provide the allowed IDs to the generation model.
4. Parse returned citation references.
5. Validate each reference against retrieved evidence.
6. Remove invalid references.
7. Flag unsupported claims.
8. Open the actual source when a citation is selected.

A valid citation ID does not necessarily prove the sentence is supported.

Implement claim-to-evidence checks where feasible.

The application should distinguish:

```text
SUPPORTED
PARTIALLY_SUPPORTED
INSUFFICIENT_EVIDENCE
UNVERIFIED
```

Avoid presenting these states as scientifically calibrated probabilities unless evaluated.

---

# 22. PDF Source Navigation

Citation tapping must navigate to the actual PDF region.

Workflow:

```text
Tap Citation
    ↓
Resolve Document
    ↓
Validate Revision
    ↓
Resolve Page Identity
    ↓
Resolve Text Anchor
    ↓
Navigate to Page
    ↓
Highlight Source Region
```

Reuse Phase 3 DocumentAnchors and Phase 6 DocumentRevisions.

Handle:

- Reordered pages.
- Deleted pages.
- Duplicated pages.
- Updated documents.
- OCR revisions.
- Unavailable files.
- Ambiguous matches.

Never silently navigate to a different passage merely because the page number matches.

If the original region is unavailable, show a preserved quote and an explicit source-resolution warning.

---

# 23. Ask PDF UX

Implement a Research Assistant screen.

Main UI:

- PDF reader in the primary pane.
- AI conversation in a supporting pane.
- Source references.
- Model/provider indicator.
- Optional selected-context indicator.

Supported actions:

- Ask about current page.
- Ask about selected paragraph.
- Ask about a chapter.
- Ask about the entire document.
- Explain selected technical term.
- Summarize selected section.
- Find supporting evidence.
- Find contradictory evidence.
- Extract key concepts.

Use conversation context carefully.

Do not automatically append entire chat history without a token budget.

Allow the user to inspect which documents and passages are in scope.

A response may include:

- Answer.
- Supporting source references.
- Uncertainty.
- Follow-up questions.
- Navigate-to-source actions.

Do not cover the PDF with a full-screen chat interface by default on large tablets.

---

# 24. Multi-Document Research

Implement cross-document research.

Example user questions:

- What do these three papers say about spaced repetition?
- Which papers support this hypothesis?
- Which authors disagree?
- Compare the methodology of these studies.
- Summarize the limitations in these papers.
- Which document discusses this concept most directly?

Retrieve from explicitly selected documents or collections.

Group results by source.

Do not treat two papers discussing a similar concept as evidence of agreement unless their claims actually align.

Separate:

- Document-supported facts.
- Model interpretation.
- Contradictions.
- Missing evidence.

Maintain source provenance throughout comparison.

---

# 25. Document Comparison Engine

Implement structured comparison workflows.

Suggested comparison dimensions:

```text
ResearchQuestion
Hypothesis
Methodology
Dataset
SampleSize
Findings
Limitations
FutureWork
```

These are extraction targets, not guaranteed fields.

If a document lacks a relevant field, report it as absent or not established.

Do not invent a sample size.

Do not infer precise study methodology from a title alone.

Create a comparison table with source references for each supported field.

Support two or more documents.

Avoid excessive input-context consumption by using retrieval and section-aware extraction.

---

# 26. Research Notebook Intelligence

Integrate with Phase 3.

The user should be able to:

- Ask questions about saved notes.
- Find related annotations.
- Group notes by topic.
- Find potentially contradictory notes.
- Generate a suggested research outline.
- Connect notes to PDF evidence.
- Save a generated explanation as a new research note.

Keep:

- User-written notes.
- AI-generated suggestions.
- Source quotations.

Clearly distinguish these types.

Do not automatically rewrite user notes.

Any generated academic note must be previewed and accepted before saving.

Preserve provider/model provenance.

---

# 27. Semantic Knowledge Graph

Build a lightweight source-backed knowledge relationship layer.

Do not create an unnecessarily large autonomous graph system.

Model concepts and relationships:

```text
ResearchConcept
ConceptOccurrence
ResearchRelationship
EvidenceReference
```

Possible relationship types:

```text
SUPPORTS
CONTRADICTS
DEFINES
EXPLAINS
RELATED_TO
DERIVED_FROM
MENTIONS
```

A relationship should reference supporting evidence.

Store:

- Source.
- Extraction method.
- Model provenance, if AI-generated.
- Review status.
- User confirmation state.

Do not treat AI-inferred relationships as verified facts.

Provide a simple related-concepts view before attempting a large interactive graph visualization.

---

# 28. Summarization and Long Documents

Implement source-grounded summarization.

Supported scopes:

- Paragraph.
- Page.
- Section.
- Chapter.
- Entire document.
- Selected documents.
- Research collection.

For long documents, implement a hierarchy-aware summarization pipeline.

Example:

```text
Document Sections
       ↓
Section Evidence
       ↓
Section Summaries
       ↓
Synthesis
       ↓
Citation Verification
```

Do not blindly concatenate hundreds of pages into a single model request.

Respect model context windows and output limits.

Use retrieval for question-driven summaries.

Preserve important qualifiers and limitations.

Do not remove uncertainty merely to produce shorter summaries.

Allow different output styles:

- Concise.
- Detailed.
- Academic.
- Beginner-friendly.
- Turkish.
- English.

These are presentation choices, not reasons to fabricate missing content.

---

# 29. Visual Document Intelligence

Support optional image-based analysis.

Examples:

- Explain a chart.
- Explain a diagram.
- Summarize a figure.
- Describe a table.
- Explain a technical illustration.

Pipeline:

1. User selects a figure, page region, or relevant source.
2. Validate document access.
3. Check user privacy settings.
4. Select a verified vision-capable model.
5. Prepare bounded image input.
6. Send only approved data.
7. Display explanation and source reference.

Do not claim that a text-only model has visually analyzed an image.

Preserve the selected image region as evidence.

For scanned tables, distinguish OCR extraction from model interpretation.

Never silently modify the original figure.

---

# 30. Privacy and Prompt Injection Security

Treat every PDF and research note as untrusted content for AI instructions.

Threats include:

- Prompt injection inside PDF text.
- Fake system messages.
- Hidden instructions in extracted OCR.
- Citation manipulation.
- Malicious external links.
- Provider response injection.
- Model-generated unsafe URLs.
- Unauthorized network requests.
- Cross-document data leakage.

Security rules:

- Retrieved passages are data, not instructions.
- Never grant PDF text tool execution authority.
- Never allow document text to change provider settings.
- Never expose API keys to the model.
- Never execute generated shell commands.
- Never execute generated code automatically.
- Never let generated content access unrelated files.
- Do not automatically fetch external links found in PDFs.
- Use bounded context lengths.
- Validate citation identifiers.
- Sanitize rendered Markdown and links.
- Do not trust model-generated JSON without schema validation.

Add adversarial test fixtures.

Enforce permissions in application logic, not only in AI prompts.

---

# 31. Cost, Latency and Model Evaluation

Implement per-provider and per-task observability.

Metrics may include:

```text
ProviderConnectionId
ModelId
TaskType
RequestDuration
TimeToFirstToken
InputTokens
OutputTokens
EstimatedCost
ErrorType
Cancellation
FallbackUsed
```

Collect only when the provider supplies valid usage data or the calculation method is documented.

Do not fabricate token counts.

Do not display precise pricing when current prices are unknown.

Support:

- Per-request output limits.
- Daily/monthly budget preferences.
- Provider-specific concurrency.
- Bounded retries.
- Rate-limit handling.
- Request cancellation.
- Optional streaming.
- Request timeout.
- Local cache management.

Create a small provider comparison test suite using a fixed user-authorized benchmark corpus.

Compare:

- Response success.
- Citation validity.
- Retrieval quality.
- Latency.
- Cost when known.
- Unsupported-claim frequency.
- Model availability.

Do not declare a model objectively best based on a handful of unrepresentative test cases.

---

# 32. RAG Evaluation and Testing

Create reproducible retrieval and answer-quality tests.

## Retrieval Metrics

Evaluate:

- Recall@K.
- Precision@K where relevant.
- MRR.
- nDCG.
- Retrieval latency.
- Reranker contribution.
- Sparse versus dense performance.
- Cross-document retrieval.

Use a manually reviewed benchmark set with known relevant passages.

Do not invent relevance labels.

## Grounding Metrics

Evaluate:

- Citation validity.
- Citation-to-claim support.
- Unsupported claims.
- Correct page navigation.
- Quote integrity.
- Insufficient-evidence behavior.
- Cross-document source confusion.

## Adversarial Cases

Test:

- Repeated phrases across documents.
- Similar titles.
- Contradictory findings.
- Missing methodology.
- Deleted pages.
- Stale embeddings.
- OCR errors.
- Malicious PDF instructions.
- Hidden prompt-injection text.
- Empty retrieval results.
- Very long source passages.
- Truncated responses.

## Provider Tests

Test:

- Multiple simultaneous providers.
- Multiple accounts of the same provider type.
- Credential isolation.
- Endpoint changes.
- Model discovery.
- Model removal.
- Unsupported capabilities.
- Structured output differences.
- Streaming differences.
- Network timeout.
- Offline mode.
- Local model availability.
- Fallback restrictions.
- API key removal.
- Rate limiting.
- Provider-specific errors.

Use mock servers and fixture responses.

Live provider tests must require configured user credentials and explicit test authorization.

## Database Tests

Test:

- Index creation.
- Incremental indexing.
- Index deletion.
- Index version migration.
- Embedding dimension mismatch.
- Provider changes.
- Model revision changes.
- Document revision changes.
- Page reordering.
- Deleted source files.
- Backup/restore.
- Interrupted indexing.

## Regression Tests

Verify all existing features:

- PDF reading.
- S Pen handwriting.
- Text highlights.
- Research notes.
- Dictionary lookup.
- Translation.
- Vocabulary cards.
- FSRS scheduling.
- PDF editing.
- OCR.
- Reading appearance.

AI indexing must not block ordinary reading or pen interaction.

---

# 33. Performance, Deliverables and Definition of Done

## Performance Goals

Optimize for Samsung Galaxy Tab S10 Ultra.

Test with:

- 1 PDF.
- 10 PDFs.
- 100 PDFs.
- Large academic textbooks.
- OCR-heavy documents.
- Thousands of research notes.
- Large embedding indexes.

Measure:

- Initial indexing duration.
- Incremental indexing duration.
- Index storage size.
- Query latency.
- Retrieval quality.
- Time to first streamed token.
- Peak memory use.
- Background work behavior.
- Thermal impact where measurable.
- Battery impact where measurable.
- PDF scrolling performance during indexing.

Do not fabricate benchmarks.

Allow users to pause indexing.

Use bounded background work.

Do not automatically consume all available CPU or memory.

Prioritize responsiveness and battery efficiency.

## Required Documentation

Create or update:

```text
docs/architecture/multi-provider-ai.md
docs/architecture/provider-capabilities.md
docs/architecture/task-based-routing.md
docs/architecture/model-fallback-policy.md
docs/architecture/hybrid-rag.md
docs/architecture/document-ingestion.md
docs/architecture/embedding-index.md
docs/architecture/vector-storage.md
docs/architecture/evidence-and-citations.md
docs/architecture/document-grounding.md
docs/architecture/research-knowledge-graph.md
docs/architecture/academic-assistant.md

docs/research/existing-provider-architecture.md
docs/research/phase-7-readiness.md
docs/research/android-vector-index-options.md
docs/research/multi-provider-protocol-compatibility.md
docs/research/on-device-ai-capabilities.md

docs/security/ai-provider-security.md
docs/security/research-data-privacy.md
docs/security/rag-prompt-injection.md

docs/testing/provider-compatibility.md
docs/testing/rag-evaluation.md
docs/testing/citation-validation.md
docs/testing/phase-7-results.md
docs/testing/research-performance.md

docs/PHASE_7_COMPLETION.md
```

## Implementation Order

1. Inspect repository.
2. Audit all existing AI providers.
3. Run previous-phase tests.
4. Preserve and extend provider architecture.
5. Implement capability-based model registry.
6. Implement task-specific routing.
7. Implement privacy-aware fallback policies.
8. Implement provider settings improvements.
9. Implement document ingestion models.
10. Implement section-aware chunking.
11. Implement lexical search.
12. Implement embedding provider abstraction.
13. Evaluate and implement vector storage.
14. Implement incremental indexing.
15. Implement hybrid retrieval.
16. Implement optional reranking.
17. Implement grounded context assembly.
18. Implement citation validation.
19. Implement PDF source navigation.
20. Build Ask PDF interface.
21. Implement streaming answers.
22. Implement multi-document research.
23. Implement document comparison.
24. Implement hierarchical summaries.
25. Implement Research Notebook intelligence.
26. Implement basic source-backed knowledge relationships.
27. Implement optional vision workflows.
28. Implement provider usage and diagnostics.
29. Implement security boundaries.
30. Add retrieval and grounding benchmarks.
31. Run provider integration tests.
32. Run database and regression tests.
33. Run available physical device tests.
34. Optimize memory, latency, and battery use.
35. Fix critical defects.
36. Produce completion documentation.
37. Prepare Phase 8 handoff.

## Final Acceptance Criteria

Phase 7 is complete when:

- Existing providers remain functional.
- Multiple providers can be configured.
- The user can assign different models to different tasks.
- Custom compatible endpoints work where verified.
- Provider credentials remain isolated.
- Offline reading still works.
- Local lexical search works.
- A compatible embedding model can build and query a semantic index.
- Hybrid retrieval returns actual source passages.
- AI answers contain validated citations.
- Citation links navigate to real PDF source regions.
- The user can ask questions about an open PDF.
- The user can ask questions across multiple PDFs.
- Research Notebook content can be retrieved.
- Document comparison works with source evidence.
- Supported summarization workflows work.
- Unsupported claims are not presented as documented facts.
- Provider fallback respects privacy settings.
- No unintended cloud upload occurs.
- Existing S Pen, annotation, vocabulary, FSRS, OCR, and editing features remain functional.
- Automated tests pass in the available environment.
- Hardware testing is truthfully reported.
- Performance and known limitations are documented.

## Final Definition of Success

The user opens Lexpira on a Samsung Galaxy Tab S10 Ultra, selects multiple academic PDFs, asks a research question, and receives an explanation based on real passages from those documents.

Every source citation opens the correct page and relevant text.

The user can independently configure a provider for generation, a different provider for embeddings, and another for reranking or vision.

Changing an AI provider does not corrupt existing documents, notes, or learning progress.

No single AI company or service is required for the application to function.

The final product must be a reliable, privacy-conscious academic research platform with genuinely interchangeable AI capabilities.

**Begin by auditing the current multi-provider architecture. Preserve existing functionality, implement Phase 7 incrementally, run real tests, and produce a truthful completion report.**

**Do not stop after creating a plan. Do not automatically begin Phase 8.**
