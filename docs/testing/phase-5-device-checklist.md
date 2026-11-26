# Phase 5 — owner device acceptance

Physical tablet/DeX testing is intentionally deferred to the owner. This checklist
does not claim these tests passed. Prefer the optimized **Lexpira Preview** APK for
R8 coverage; it has separate storage from the normal development package.

1. Import two different PDFs. Open Reader actions → Open second PDF. Confirm each
   pane has its own page/zoom, search, notes, ink and undo history. Close/change the
   second PDF, rotate, resize DeX windows and return from Settings. Narrow windows
   should use tabs; wide windows should show both documents.
2. Read/Study: Read hides authoring controls; Study restores them. Existing highlights
   remain visible. Switching out of handwriting cancels active input safely.
3. Keyboard: Ctrl+F, PgUp/PgDn, Ctrl++/-, Ctrl+0, Ctrl+Z/Shift+Z, Ctrl+D, Ctrl+Tab and
   Escape. Text fields retain normal editing; Tab/Shift+Tab move focus. The clicked
   pane receives commands. Test command keys on the actual keyboard layout.
4. Mouse/DeX: ordinary wheel scrolling, Ctrl+wheel zoom, text selection, right-click
   native selection menu, resizable windows, focus indication and pointer targets.
5. S Pen: repeat the Phase 2–4 pen checklist, including hover while scrolling/zooming,
   palm input, eraser and switching between both panes and Read/Study modes.
6. Share original: receiving app reads a new copy. Share ink/highlights: source remains
   unchanged; pressure appearance survives where the renderer supports it; underline
   and strikeout approximations are understood. Comments/notes use notebook exports.
   Select Samsung Notes in the standard share sheet if it accepts the PDF.
7. On-device summary: enable Google tools after reading its privacy dialog, select an
   English passage >400 chars, inspect the local processing/model-download preview.
   Verify AVAILABLE / DOWNLOADABLE / unsupported / cancelled states. On supported
   hardware, save a result as an AI-labeled research note; never assume tablet support.
8. Accessibility: TalkBack reading order and labels, keyboard-only navigation,
   200% text/display scaling, dark themes, dialogs, settings radio groups and split
   pane tabs. No essential control should be clipped after resize or larger text.
9. Release smoke: cold start, process death/reopen, Room migrations on an existing
   install, default-off Google SDK consent, key storage and offline operation. Review
   privacy/license screens and ensure the preview build cannot be confused with the
   production upload bundle.
10. Phase 6–10 additions:
    - S Pen Air Actions (all 8 gestures in One UI Settings) and hover side-button scroll
      (confirm Read vs Pen mode isolation and One UI Air Command behavior).
    - Hold-to-Snap shapes, Partial Eraser, Extended Virtual Margin (`25%`/`40%`), and
      Unified PDF Export.
    - Page Organizer (`PAGES` mode), non-destructive working revision save (`Ctrl+S`),
      Safe Save As (`Ctrl+Shift+S`), AcroForm filling, and Adobe Acrobat / Foxit verification.
    - Multi-provider AI routing (EVREN + BYOK/Ollama LAN), Ask PDF `[S#]` citation jumps,
      in-app **Flag output** dialog (`AiContentReportDialog`), and `.tomevo-backup` / BYOS
      SAF or HTTPS WebDAV round-trip.
    - Interop verification in Anki Desktop (`.apkg`), Zotero (`.bib`), and Obsidian (`.md`).

Report device/model, OS/One UI, window size, input devices, APK version, steps and
screenshots for any failure. Do not paste API keys or private document content.
