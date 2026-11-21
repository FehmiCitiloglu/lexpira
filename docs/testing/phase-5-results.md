# Phase 5 Automated Verification & Test Results

Date: 2026-11-20
Toolchain: Gradle 9.8.1, AGP 9.4.1, Kotlin 2.4.21, OpenJDK 25.0.4, Robolectric 4.17, Room 2.8.5.

## 1. Executed Commands & Observed Outcomes

| Command | Outcome | Notes |
|---|---|---|
| `./gradlew testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | **706 tests passed**, 0 failures, 0 errors, 0 skips across all 19 tested modules |
| `./gradlew :core:database:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | 16 tests passed (real Room migrations v1→v6, v2→v6, v3→v6, v4→v6, v5→v6) |
| `./gradlew :core:learning:testDebugUnitTest --console=plain --info` | **BUILD SUCCESSFUL** | 27 tests passed (FSRS-6.1.0 & FSRS-6.0.0 live oracle, DST/TZ, cloze, templates, sessions, undo, idempotency, sibling burying, practice, analytics, reminders, CSV/TSV, Anki, backup/restore, AI validation, 1,000N/10,000C benchmark) |
| `./gradlew :feature:learning:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** | 2 end-to-end Compose UI tests passed (PDF capture → study cards → Study Session dark mode + S Pen pad → reveal → Open Source → grade → DB restart persistence; deleted PDF unavailable state) |
| `./gradlew :app:verifyReleaseNotices :app:lintDebug :app:assembleDebug --console=plain` | **BUILD SUCCESSFUL** | 0 lint errors, 0 source warnings (13 Gradle version advisories only); exact 235 runtime dependency notices verified (0 unresolved POM licenses, 0 copyleft flags); debug APK assembled |
| `python3 -m unittest discover -s tools/release -p 'test_*.py'` | **OK** | 3 tests passed |
| `python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'` | **OK** | 1 test passed |
| `git diff --check` | **OK** | 0 whitespace or conflict markers |

## 2. Module-by-Module JVM Test Breakdown (706 Total)

| Module | Passed | Failures / Errors / Skips |
|---|---:|---:|
| `:core:ai:domain` | 35 | 0 |
| `:core:ai:provider-evren` | 30 | 0 |
| `:core:ai:provider-openai` | 9 | 0 |
| `:core:annotation` | 97 | 0 |
| `:core:common` | 16 | 0 |
| `:core:database` | 16 | 0 |
| `:core:dictionary` | 206 | 0 |
| `:core:document` | 9 | 0 |
| `:core:ink` | 70 | 0 |
| `:core:input` | 19 | 0 |
| `:core:learning` | 27 | 0 |
| `:core:pdf` | 26 | 0 |
| `:core:security` | 5 | 0 |
| `:feature:ai-settings` | 7 | 0 |
| `:feature:annotate` | 15 | 0 |
| `:feature:dictionary` | 17 | 0 |
| `:feature:learning` | 2 | 0 |
| `:feature:reader` | 44 | 0 |
| `:feature:research` | 56 | 0 |
| **Total** | **706** | **0** |

## 3. Hardware & External Environment Verification Status

- **Samsung Galaxy Tab S10 Ultra physical device tests:** **UNVERIFIED** (`adb devices -l` reported zero attached physical devices). S Pen hover/pressure feel on `StudyHandwritingPad`, palm rejection ergonomics, DeX windowing, TalkBack, real Android TTS offline voices, and real-device frame timings remain pending physical hardware execution.
- **Live Anki Desktop import test:** **UNVERIFIED** (`anki` is not installed on this build workstation). Headered TSV exports are validated programmatically against the official Anki 2.1.54+ text import spec; binary `.apkg` export is accordingly deferred.
- **Live EVREN remote inference:** **UNVERIFIED** without user BYOK credentials; covered by fake-provider privacy, consent, offline-mode, XSS, and prompt-injection tests.
