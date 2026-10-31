# Phase 3 Test Results

Date: 2026-10-28. Environment: macOS workstation (JVM unit tests via Robolectric 4.17
where Android classes are needed). **No Android device or emulator is attached** —
every hardware-dependent item is explicitly UNVERIFIED.

## 1. Build

| Command | Result |
|---|---|
| `./gradlew assembleDebug testDebugUnitTest` | **BUILD SUCCESSFUL** (whole project, 18 modules) |
| `app/build/outputs/apk/debug/app-debug.apk` | built (87 MB debug APK) |

## 2. Automated tests — 297 passing, 0 failures, 0 errors

| Module | Tests | Covers |
|---|---|---|
| core:annotation | 97 | anchor engine 16 (spec scenario matrix), geometry 47 (margin layout + highlight regions), export 12 (Markdown/JSON/citations), history 11 (undo/redo), repository integration 9 (Room-backed repos + FTS) |
| core:database | 12 | Room v3 persistence + **real 1→2→3 and 2→3 migrations** (exact old-schema seeding + Room schema validation), FK integrity rollback |
| core:pdf | 12 | luminance theme processor, export guardrails, text-mark→PDF mapping (per-line quads, underline/strikeout strips) |
| feature:research | 56 | markdown-lite classifier, snippet ranges, note-title rule, edit history, notebook sort/filter reducer (fake repository), export assembler determinism + JSON round-trip + citation + SHA-256 vector |
| core:ink | 51 | Phase 2 ink suite (unchanged, green) |
| core:ai:provider-evren | 23 | Phase 1 EVREN suite (unchanged, green) |
| core:ai:domain | 17 | Phase 1 AI domain suite (unchanged, green) |
| core:input | 15 | Phase 1 stylus/hover suite (unchanged, green) |
| core:document | 9 | Phase 1 document/appearance suite (unchanged, green) |
| core:security | 5 | Phase 1 keystore suite (unchanged, green) |
| **Total** | **297** | **0 failures, 0 errors** |

Baseline comparison: Phase 2 closed at 137 green tests; Phase 3 adds 160 new tests
and keeps every Phase 1/2 suite green.

## 3. Test categories required by the Phase 3 spec

| Spec category | Status | Where |
|---|---|---|
| Text anchor creation, fingerprints, prefix/suffix matching | ✅ | `anchor/AnchorEngineTest` |
| Duplicate quote disambiguation, ambiguity | ✅ | same (incl. tied-evidence AMBIGUOUS case) |
| Anchor resolution + orphan detection | ✅ | same (RESOLVED_EXACT/CONTEXTUAL/AMBIGUOUS/GEOMETRY_ONLY/ORPHANED) |
| Geometry conversion, multi-line, multi-page | ✅ | `anchor/` + `geometry/HighlightRegionBuilderTest` |
| Annotation serialization | ✅ | `repository/RepositoryIntegrationTest` (payload tolerance) |
| Comment threading, parent validation, cycles | ✅ | `repository/` + `history/` |
| Tag normalization, collections, note linking | ✅ | `repository/` |
| Undo/redo | ✅ | `history/AnnotationHistoryTest` (all 9 command types) |
| Research search filtering | ✅ | `repository/` (FTS + sanitizer injection tests) |
| Citation formatting | ✅ | `export/ExportLayerTest` (exact shape asserted) |
| Export serialization + round trips | ✅ | `export/` (Markdown determinism, JSON round trip) |
| DB migration Phase 1→3, Phase 2→3 | ✅ | `database/AnnotationMigrationTest` (exact v1/v2 schema seeds) |
| Transaction rollback / FK failure | ✅ | same |
| UI flow tests (Compose instrumentation) | ❌ **not run** | needs device/emulator (see §4) |

## 4. Device / hardware tests — UNVERIFIED

`adb devices`: none attached (the Tab S10 Ultra dropped off wireless ADB in Phase 2
and has not reappeared). Therefore ALL of the following are implemented and
logic-tested but NOT device-verified:

- S Pen writing, hover, palm rejection with the new marker layer present.
- Text selection → contextual toolbar on real PDFs.
- Highlight alignment at real zoom levels (mapping is engine-based by construction).
- Comment indicators, margin panel scroll behavior, notebook UI.
- PDF export files opening in third-party readers (Acrobat/Preview/Foxit/Chrome).
- EVREN live inference incl. "Save explanation as research note".

`docs/testing/spen-device-test-plan.md` remains the device checklist; new Phase 3
items to run on hardware are listed in `PHASE_3_COMPLETION.md` §Device.

## 5. Notable defects found and fixed BY these tests

1. `danglingFor()` treated soft-deleted annotation endpoints as live (test caught it).
2. FTS query sanitizer kept reserved words (AND/OR/NOT/NEAR) as searchable terms.
3. Multi-segment quote splitting mis-detected single-page quotes containing newlines
   (hyphenated line breaks) as cross-page anchors.
4. Cross-page candidates claimed exact-range verification from single-segment checks.
5. Migration test seeded invalid SQL literal (`0.25f`) — test fixture bug, fixed.