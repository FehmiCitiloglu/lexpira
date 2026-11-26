# Lexpira / Tomevo — Release Candidate Validation Report

**Date:** 2026-11-26
**Release Candidate:** `0.5.0-beta4` (`versionCode = 8`, `applicationId = com.tomevo.app`)
**SDK Configuration:** `minSdk = 28`, `targetSdk = 36` (Android 16), `compileSdk = 37`
**Validation Pipeline:** `tools/release/check_release.sh` + `:app:verifyReleaseNotices` + `:benchmark:compileBenchmarkKotlin` + `tools/tests`

---

## 1. Automated Release Gate Execution Log

| Step | Command / Task | Observed Output | Status |
|---|---|---|---|
| 1 | `./gradlew :app:exportReleaseDependencyInventory --console=plain` | `BUILD SUCCESSFUL` | **PASS** |
| 2 | `python3 tools/release/build_notices.py --fetch-missing` | `239 dependencies; 0 unresolved POM license entries; 0 copyleft flags; 5 distinct bundled notices` | **PASS** |
| 3 | `python3 -m unittest discover -s tools/release -p 'test_*.py'` | `Ran 4 tests in 0.006s — OK` | **PASS** |
| 4 | `python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'` | `Ran 1 test in 0.009s — OK` | **PASS** |
| 5 | `./gradlew testDebugUnitTest :app:lintDebug --console=plain` | **944 / 944 JUnit tests PASS** across 156 classes (0 failures, 0 errors, 0 skipped); Lint **0 errors** (22 warnings) | **PASS** |
| 6 | `./gradlew :app:assembleDebug :app:assembleSmoke :app:bundleRelease --console=plain` | `BUILD SUCCESSFUL` (`lintVitalSmoke`, `lintVitalRelease`, `minifySmokeWithR8`, `minifyReleaseWithR8`, `compileSmokeArtProfile`, `compileReleaseArtProfile`, `packageReleaseBundle` all PASS) | **PASS** |
| 7 | `python3 tools/release/audit_native_alignment.py app/build/outputs/apk/smoke/app-smoke.apk` | `14 64-bit native libraries checked; 0 failures` | **PASS** |
| 8 | `python3 tools/release/audit_native_alignment.py app/build/outputs/bundle/release/app-release.aab` | `14 64-bit native libraries checked; 0 failures` | **PASS** |
| 9 | `"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 4 app/build/outputs/apk/smoke/app-smoke.apk` | Exit code `0` (16 KiB uncompressed `.so` ZIP boundary alignment verified) | **PASS** |
| 10 | `"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify app/build/outputs/apk/smoke/app-smoke.apk` | Exit code `0` (v2/v3 APK signature verified) | **PASS** |
| 11 | `git diff --check` | Exit code `0` (zero whitespace errors or conflict markers) | **PASS** |
| 12 | `./gradlew :app:verifyReleaseNotices :benchmark:compileBenchmarkKotlin --console=plain` | `BUILD SUCCESSFUL` | **PASS** |
| 13 | `python3 -m unittest discover -s tools/tests -p 'test_*.py'` | `Ran 11 tests in 4.415s — OK` | **PASS** |

---

## 2. Built Artifacts & SHA-256 Checksums

| Artifact | Size | SHA-256 | Baseline Profile | 16 KiB Native ELF |
|---|---:|---|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | `204,384,108 B` (`194.92 MiB`) | `baa668d463037694734e7ffd5571315a58018b07b5c258580b6046cca1a5c2b4` | N/A (debuggable) | 21 `.so` packaged |
| `app/build/outputs/apk/smoke/app-smoke.apk` | `102,306,364 B` (`97.57 MiB`) | `d1ce6b9d5b40b3436981eed38f79b7079476d9b2692429177c97aa1c6d7d71f2` | `baseline.prof` (`17,109 B`) + `baseline.profm` (`2,197 B`) | **14/14 64-bit PASS** + `zipalign -P 16` PASS |
| `app/build/outputs/bundle/release/app-release.aab` | `59,318,775 B` (`56.57 MiB`) | `3e4b821487f73c67755010da9d02a0d6e2893abf7ed8d56342133b9fefeb592b` | `baseline.prof` (`17,109 B`) + `baseline.profm` (`2,197 B`) | **14/14 64-bit PASS** |
| `app/build/outputs/mapping/release/mapping.txt` | `173,269,776 B` (`165.24 MiB`) | `a8bbf0aed8009e808dac6f0873142bdf23f1b2c58cb958d014e3688518f14b75` | ProGuard/R8 symbol mapping ready for Play Console | — |

> **Signing Notice:** The release AAB produced during local automated verification used fallback/unsigned verification settings because private upload keystore credentials (`LEXPIRA_UPLOAD_STORE_FILE`, `LEXPIRA_UPLOAD_STORE_PASSWORD`, `LEXPIRA_UPLOAD_KEY_ALIAS`, `LEXPIRA_UPLOAD_KEY_PASSWORD`) are intentionally never stored in the repository. For actual Play / Galaxy Store packaging, the project owner must run `tools/release/prepare_store_release.sh` with private signing credentials supplied in the environment.

---

## 3. Compliance & Store Policy Spot-Checks

- **Target SDK (Google Play Aug 2026 rule):** `targetSdk = 36` (Android 16) — **PASS**.
- **16 KiB Native Page Size (Google Play Nov 2025 / Feb 2027 enforcement):** 14/14 64-bit native libraries aligned (`p_align >= 16384`) and `zipalign -c -P 16 4` passes — **STATIC PASS** (16 KiB kernel boot test pending).
- **Google Play AI-Generated Content Policy:** Privacy-preserving in-app AI output flagging (`AiContentReportDialog` + `AiContentFlagStore`) reachable directly from `AskPdfPanel`, `ExplanationCard`, `VisionAcademicHost`, and `SocraticReadingSheet`, with zero hidden telemetry or PDF/key leakage, and documented in `app/src/main/assets/legal/privacy.txt` — **PASS**.
- **Third-Party Licenses:** 239 release dependencies audited, 0 unresolved POM entries, 0 GPL/AGPL/LGPL copyleft dependencies, bundled `third-party.txt` verified — **PASS**.
- **CI Workflow & Manual-Approval Release Packaging:** `.github/workflows/ci.yml` and `tools/release/prepare_store_release.sh` verified; **no automated store publishing** exists anywhere in the repository — **PASS**.

---

## 4. Remaining Owner Actions Before Public Store Submission

1. **Physical Samsung Galaxy Tab S10 Ultra Acceptance (`G9`):** Run `./tools/connect-tablet.sh --install`, execute `docs/testing/spen-device-test-plan.md` & `docs/testing/phase-5-device-checklist.md`, and run `./gradlew :benchmark:connectedBenchmarkAndroidTest` when the tablet is idle.
2. **External Desktop Interop Check:** Open exported PDF annotations in Adobe Acrobat/Foxit, `.apkg` in Anki Desktop, `.bib`/`.ris` in Zotero, and Markdown notes in Obsidian.
3. **Production Signing & Store Listing Assets (`G10`):** Provision private `LEXPIRA_UPLOAD_*` credentials, run `tools/release/prepare_store_release.sh`, publish the updated privacy policy text (including in-app AI flagging disclosure) to the public privacy URL, capture real tablet/DeX screenshots, complete Play Data Safety & Galaxy Store Seller Portal declarations, and upload manually.
