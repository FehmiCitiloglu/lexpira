# Lexpira / Tomevo — Release Notes (`0.5.0-beta4` / RC Hardening)

**Date:** 2026-11-26
**Build Version:** `0.5.0-beta4` (`versionCode = 8`, `com.tomevo.app`)

---

## English (`en-US`, concise store summary ≤ 500 chars)

> • Production hardening: revision-scoped PDF & thumbnail caches, ART Baseline Profile, and large-PDF stress stability
> • Full Samsung S Pen Air Actions (8 gestures: press, swipe up/down/left/right, circle zoom) & Samsung DeX shortcuts (Ctrl+O, Ctrl+S, Ctrl+Shift+S)
> • Accessibility upgrades: 48dp touch targets, TalkBack live progress announcements & complete EN/TR localization
> • Privacy-preserving in-app AI output flagging, hardened intent validation & unified `.tomevo-backup` / BYOS sync

## Turkish (`tr-TR`, concise store summary ≤ 500 chars)

> • Üretim sertleştirmesi: revizyon izole PDF/küçük resim önbellekleri, ART Baseline Profile ve büyük PDF kararlılığı
> • Tam Samsung S Pen Air Actions (8 hareket: basış, yukarı/aşağı/sola/sağa sallama, daire yakınlaştırma) ve Samsung DeX kısayolları (Ctrl+O, Ctrl+S, Ctrl+Shift+S)
> • Erişilebilirlik iyileştirmeleri: 48dp dokunma hedefleri, TalkBack canlı ilerleme bildirimleri ve tam TR/EN lokalizasyon
> • Gizlilik korumalı uygulama içi AI çıktı bildirimi, güçlendirilmiş Intent güvenliği ve `.tomevo-backup` / BYOS senkronizasyon

---

## Detailed Engineering Changelog (Phases 1–10 Summary)

- **Phases 1–2:** Reader 2.0 (TOC/bookmarks/thumbnails drawer, 2-page spreads, Column Snap, Hue-Preserving Dark mode, Peek Original, Reading Ruler, offline Read-Aloud TTS, in-document search highlights).
- **Phases 3–4:** Library 2.0 (shelves, table view, focus timer, DOI/arXiv metadata, BibTeX/RIS, APA/IEEE/Obsidian citations, Citation/Figure Peek, Split Workspace 2.0) and Research Workspace 2.0 (synthesis notes, figure excerpts, Synthesis Matrix, Knowledge Graph, wiki-links/backlinks, offline Markdown + LaTeX).
- **Phases 5–6:** S Pen & Ink 2.0 (Hold-to-Snap shapes, straight highlighter, extended virtual margins, partial eraser, cross-page lasso, unified PDF export) and FSRS-6.1.0 Learning Ecosystem (conceptual/formula/multi-cloze/Image Occlusion cards, on-device optimizer, incremental reading, `.apkg`).
- **Phases 7–8:** Non-destructive PDF Editing (`PAGES` / `EDIT` modes, Merge/Split, FreeText, AcroForm, Acrobat/Foxit annotation interop, Batch OCR + searchable layer, hover side-button scroll) and Multi-Provider AI 2.0 + Hybrid RAG (EVREN, OpenAI, Anthropic, Gemini, Ollama/LM Studio LAN, task routing, prompt-injection defense, source-grounded Ask PDF, Socratic & Vision analysis).
- **Phase 9:** Room `v13`, encrypted `.tomevo-backup` ZIP archive (API keys excluded), and accountless BYOS sync (SAF Folder & HTTPS WebDAV with HLC + FSRS replay).
- **Phase 10:** Production hardening (`IntentRouteValidator`, `SafeLogger` release redaction, `RevisionScopedPdfCaches`, `PdfThumbnailGenerator` revision-keyed covers + 64 MiB cap, Baseline Profile + `:benchmark` Macrobenchmark suite, 8-gesture Samsung S Pen Air Actions, DeX `Ctrl+O`/`Ctrl+S`/`Ctrl+Shift+S`, 48dp touch targets & TalkBack live regions, in-app `AiContentReportDialog`, GitHub Actions CI & manual-approval release pipeline).
