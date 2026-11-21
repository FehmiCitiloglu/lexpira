# Card Template System & Cloze Deletion Engine

## Supported Card Types (`CardType`)

Implemented in `core/learning/src/main/java/com/lexpira/core/learning/templates/CardTemplateRenderer.kt`:

1. **`WORD_RECOGNITION`** — Front: surface form (+ optional IPA/POS/context). Back: contextual meaning, alternatives, synonyms, verbatim source sentence, translation.
2. **`REVERSE_TRANSLATION`** — Front: target-language contextual meaning (+ POS/translated sentence hint). Back: source expression, lemma, IPA, verbatim source sentence. Automatically skipped when the meaning equals the source word or exceeds concise recall bounds (>160 chars or multiline).
3. **`CONTEXTUAL_CLOZE`** — Front: verbatim source sentence with span-accurate `[...]` blank (+ meaning hint). Back: target expression, contextual meaning, full source sentence.
4. **`LISTENING_RECOGNITION`** — Front: offline TTS playback prompt (`requiresAudioFront = true`). Back: word, IPA, contextual meaning, source sentence. Automatically skipped for passages >6 words.
5. **`MEANING_DISAMBIGUATION`** — Front: target word + verbatim source sentence. Back: active contextual sense contrasted with alternative senses.
6. **`SYNONYM_RECOGNITION`** — Front: target word + sense prompt. Back: verified sense-specific synonyms. Automatically skipped when no verified synonyms exist.

Templates are persisted in `learning_card_templates`, independently toggleable in Learning Settings, and strictly decoupled from `CardSchedulingState`.

## Span-Aware Cloze Engine (`ClozeEngine`)

Implemented in `core/learning/src/main/java/com/lexpira/core/learning/templates/ClozeEngine.kt`:

1. **Explicit Offset Priority:** Uses verified character offsets `[startOffset, endOffset)` whenever available.
2. **Word-Boundary Enforcement:** Verifies non-word boundary characters on both sides so `"run"` is never stripped inside `"runtime"`.
3. **Unicode & Turkish Locale Handling:** Applies NFC normalization and locale-aware case folding (`tr-TR` for Turkish dotted/dotless `İ`/`i`/`I`/`ı`; `en` for English), falling back to tokenized matching whenever case folding changes code-unit length.
4. **Inflected & Multiword Support:** Matches multiword idioms (`"bank on"`) and safe inflected forms (`"retain"` → `"retained"`, `"retaining"`, and Turkish stem suffixation).
5. **Ambiguity Guard:** When the target occurs more than once without an explicit span, `ClozeEngine.generate` returns `ClozeResolution.Ambiguous` listing all `candidateSpans`. `DefaultCardGenerationService` refuses to guess and surfaces the spans in `CardEditorScreen` for explicit user choice.
6. **OCR Uncertainty:** Preserves `ocrUncertain = true` whenever `NoteExtractionSource.OCR_TEXT` produced the sentence.
7. **Anki Cloze Rendering:** Emits standard `{{c1::answer}}` / `{{c1::answer::hint}}` syntax while escaping `::` and `}}`.
