# Vocabulary Studio UX Specification (Phase 5)

Implemented in `feature/learning/src/main/java/com/lexpira/feature/learning/ui/VocabularyStudioScreen.kt`.

## Tablet-First Adaptive Navigation

- **Wide Windows (`>= 840 dp`, Samsung Galaxy Tab S10 Ultra landscape & split-screen):** Uses Material 3 `NavigationRail` on the leading edge for one-thumb / S Pen reach without crowding vertical study space.
- **Compact Windows (`< 840 dp`, portrait / narrow split):** Switches smoothly to Material 3 `NavigationBar`.

## Five Primary Sections

1. **Today:** Displays due reviews, available new cards, completed reviews today, a suggested manageable session size, Resume Session (when an active/paused session exists), Start Review, quick access to ungraded Practice, and a dedicated conversion banner for any newly saved Phase 4 PDF `VocabularyCapture`s. Intentionally omits guilt-based streak mechanics.
2. **My Vocabulary:** Searchable list of all `LearningNote`s with filters for Learning Status (`All`, `New`, `Learning`, `Due`, `Review`, `Suspended`), Deck, Document, Language Pair, Academic Domain, and Tag. Displays IPA, language pair, card count, contextual meaning, verbatim sentence, last/next review timestamps, offline TTS pronunciation button, Edit Note, Delete, and **Open Source** (showing `Source document unavailable` cleanly if the source PDF was removed).
3. **Decks:** Displays deck cards with card count, due count, new count, suspended count, direct Study Deck action, New Deck creation, Rename, and safe Delete Deck (preserving all vocabulary notes and moving cards to the default deck).
4. **Practice:** Hosts all 6 ungraded active practice modes (`Context Completion`, `Meaning Selection`, `Reverse Translation`, `Synonym Selection`, `Listening Challenge`, `Handwritten Recall`) with a prominent banner confirming practice attempts never modify FSRS schedules.
5. **Insights:** Strictly distinguishes (1) Vocabulary Inventory, (2) Observed Review Outcomes (with `< 20` review sample-size disclaimer), (3) FSRS-6 Model-Based Retrievability Estimate, (4) Upcoming 14-Day Workload bars, (5) Most Difficult & Frequent-Lapse Cards, and (6) Source Document & Academic Domain breakdowns.

## Preserved Phase 4 Access

The top bar exposes **Packs & Tools** (`Routes.DICTIONARY_PACKS`) to reach Phase 4's Dictionary Pack Importer and optional Google ML Kit Language Tools, and **Settings** (`Routes.LEARNING_SETTINGS`) for FSRS presets, WorkManager reminders, CSV/TSV/Anki export, and JSON backup/restore.
