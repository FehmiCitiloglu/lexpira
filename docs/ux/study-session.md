# Study Session & S Pen Study Mode UX

Implemented in `feature/learning/src/main/java/com/lexpira/feature/learning/ui/StudySessionScreen.kt` and `StudyHandwritingPad.kt`.

## Focused Review Flow

1. **Session Progress & Distraction-Free Mode:** Progress bar, reviewed/remaining counter, Pause/Resume toggle, Undo last rating, S Pen pad toggle, Distraction-Free fullscreen toggle (`F`), and visible Keyboard Shortcuts modal (`/`).
2. **One-Time FSRS Grading Onboarding:** Dismissible banner shown once explaining that `Again` means failed recall (never substitute `Hard` for a forgotten card).
3. **Question Face:** Large readable Material 3 `headlineLarge` typography, card type/deck/state chips, OCR source warning chip when applicable, verbatim context sentence, and offline TTS audio bar (`Pronounce Word`, `Play Sentence`, `Repeat`, `Speed 0.75x/1.0x/1.25x`).
4. **Deliberate Reveal Before Grading:** Answer and 4 FSRS grade buttons (`Again`, `Hard`, `Good`, `Easy`) with live interval previews are hidden until the user taps **Reveal Answer** or presses `Space`/`Enter`.
5. **Typed Check vs. Self-Rating:** Optional typed recall field on Cloze/Listening/Reverse cards displays deterministic match status (`EXACT`, `NORMALIZED_MATCH`, `ALTERNATIVE_MATCH`, `NO_MATCH`) with matching-rule explanation while leaving the final FSRS grade strictly under the user's honest self-rating.
6. **S Pen Study Mode (`StudyHandwritingPad`):** Embeds Phase 2's native Jetpack Ink `InkOverlayView` with Pen, Eraser, Clear, dark-mode contrast adaptation, palm rejection, and a **S Pen only (fingers scroll)** switch. Strokes stay strictly ephemeral in session memory, reset automatically per card, never modify source PDFs, and never upload to EVREN.
7. **Hardware Keyboard & Accessibility Support:** Full keyboard shortcuts (`Space`/`Enter`, `1`–`4`, `U`/`Ctrl+Z`, `R`, `H`, `F`, `/`), large touch targets, semantic headings and switch labels, dark-mode contrast, and zero gesture-only required actions.
