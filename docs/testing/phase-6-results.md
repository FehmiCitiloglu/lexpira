# Phase 7 (Master Prompt Phase 6) Automated Verification & Test Results

Date: 2026-11-24
Toolchain: Gradle 9.8.1, AGP 9.4.1, Kotlin 2.4.21, Android Studio JBR, `compileSdk = 37`, `targetSdk = 36`, `minSdk = 28`, Robolectric SDK 34, Room 2.8.5 (schema v11), `PDFBox-Android 2.0.27.0` (prod), `Apache PDFBox 3.0.8` (independent test verifier).

## 1. Executed Commands & Observed Outcomes

| Command | Outcome | Observed Output |
|---|---|---|
| `./gradlew :core:database:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | **26 tests passed**, 0 failures (`Migration10To11Test` `v10→v11` + full `v1→v11` chain + `PRAGMA foreign_key_check == 0` + exported `schemas/.../11.json`) |
| `./gradlew :core:input:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | **31 tests passed**, 0 failures (including `HoverButtonScrollTest`: top/bottom zone direction, neutral/step-down middle zone, short tap vs continuous hold, touch eraser handoff cancellation, `HOVER_DRAG_PAN`, `300ms` hover dictionary cooldown) |
| `./gradlew :core:pdf-edit:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | **14 tests passed**, 0 failures (page mutations, Undo/Redo, stale revision rejection, interrupted recovery, merge/split, security/permissions/signatures, bidirectional annotations, editable vs flattened Ink, deduplicated third-party import, `FreeText`/image/shape objects, AcroForm fill+flatten+XFA+JS, 2-column OCR layout, 90°-rotated Turkish searchable OCR PDF + mixed digital/scanned skip — all independently cross-checked via upstream Apache PDFBox 3.0.8) |
| `./gradlew testDebugUnitTest :app:lintDebug --console=plain` | **BUILD SUCCESSFUL** | **883 tests passed**, 0 failures, 0 errors, 0 skips across all 20 tested modules; `:app:lintDebug` **0 errors** |
| `bash tools/release/check_release.sh` | **EXIT 0 (PASS)** | `:app:exportReleaseDependencyInventory` + `build_notices.py --fetch-missing` (**239 dependencies; 0 unresolved POM license entries; 0 copyleft flags; 5 distinct bundled notices**); Python release tests (**4 passed**) + pack-builder tests (**1 passed**); `assembleDebug`, `assembleSmoke` (R8), `bundleRelease` (R8) **BUILD SUCCESSFUL**; `audit_native_alignment.py` APK & AAB (**14 64-bit native libraries checked; 0 failures**); `zipalign -c -P 16 4` **PASS**; `apksigner verify` **PASS**; `git diff --check` **PASS** |

## 2. Module-by-Module JVM / Robolectric Test Breakdown (883 Total)

| Module | Passed | Failures / Errors / Skips |
|---|---:|---:|
| `:core:ai:domain` | 36 | 0 |
| `:core:ai:provider-evren` | 30 | 0 |
| `:core:ai:provider-openai` | 9 | 0 |
| `:core:annotation` | 121 | 0 |
| `:core:common` | 18 | 0 |
| `:core:database` | 26 | 0 |
| `:core:dictionary` | 208 | 0 |
| `:core:document` | 22 | 0 |
| `:core:ink` | 96 | 0 |
| `:core:input` | 31 | 0 |
| `:core:learning` | 47 | 0 |
| `:core:pdf` | 40 | 0 |
| `:core:pdf-edit` | 14 | 0 |
| `:core:security` | 5 | 0 |
| `:feature:ai-settings` | 7 | 0 |
| `:feature:annotate` | 19 | 0 |
| `:feature:dictionary` | 19 | 0 |
| `:feature:learning` | 6 | 0 |
| `:feature:reader` | 68 | 0 |
| `:feature:research` | 61 | 0 |
| **Total** | **883** | **0** |

## 3. Defects Discovered & Fixed During Testing

1. **SQLite `ON DELETE CASCADE` on `annotations` during `AnchorRemapper`:** `AnnotationDao.upsertAnnotation` (`INSERT OR REPLACE`) silently deleted and re-inserted parent rows, triggering `ON DELETE CASCADE` on `text_anchors`. Fixed to `@Update` (`updateAnnotation`) and hardened `AnchorRemapperTest` to assert `StudyCardEntity` + `CardSchedulingStateEntity` survival alongside `TextAnchorEntity`.
2. **Missing `PDResources` on `PDAppearanceStream`:** Creating `/AP` streams with `ExtGState` opacity required `apStream.resources = PDResources()` prior to `PDPageContentStream(doc, apStream)` across all 6 appearance generators in `PdfBoxAnnotationCodec` and `PdfBoxObjectEditor`.
3. **PDFBox `COSArrayList.removeAll` mutation quirk:** Replacing/deleting page annotations via `page.annotations.removeAll { ... }` did not reliably rewrite the underlying `/Annots` `COSArray`. Fixed to explicit filtered list rebuild + `page.annotations = updatedList`.
4. **Single-select `PDComboBox.setValue(List)` exception:** PDFBox 2.0 throws `IllegalArgumentException` if `setValue(List)` is called on a non-multiselect choice field even with 1 item. Fixed to `setValue(String)` when `!field.isMultiSelect`, plus resilient checkbox/radio fallbacks and single grouped widget emission per radio group.
5. **Un-namespaced Maven POM license parsing (`build_notices.py`):** BouncyCastle 1.72 official POMs declare `<licenses>` under un-namespaced `<project>`. Updated `tools/release/build_notices.py` to detect root XML namespace dynamically and added regression test in `tools/release/test_release_tools.py`.
6. **R8 missing optional `JPXFilter` classes:** Added targeted `-dontwarn com.gemalto.jp2.JP2Decoder` / `JP2Encoder` plus keep rules for reflective PDFBox encryption handlers in `app/proguard-rules.pro`.

## 4. Hardware & External Viewer Verification Status (Honest)

- **Physical Samsung Galaxy Tab S10 Ultra:** **UNVERIFIED** (`adb devices` returned 0 connected devices). S Pen hover-button scroll feel, One UI Air Command interaction, palm rejection across 4 modes, drag-reorder ergonomics, Split View isolation, DeX windowing, 120Hz frame timing, and real-device ML Kit OCR throughput remain pending physical hardware testing.
- **External GUI PDF Viewers (Adobe Acrobat, Foxit PDF Editor, macOS Preview, Chrome PDFium):** **UNVERIFIED** interactively in this CLI environment; automated structural & semantic cross-verification passed via completely independent upstream **Apache PDFBox 3.0.8**.
