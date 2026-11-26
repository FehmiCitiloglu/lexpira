# Lexpira / Tomevo — Device & Environment Test Matrix

**Date:** 2026-11-26
**Build Under Test:** `0.5.0-beta4` (`versionCode = 8`, `com.tomevo.app` / `com.tomevo.app.smoke`)
**Supported SDK Range:** `minSdk = 28` (Android 9), `targetSdk = 36` (Android 16), `compileSdk = 37`
**Packaged ABIs:** `arm64-v8a`, `armeabi-v7a`, `x86_64` (16 KiB ELF alignment audited on all 64-bit `.so`)

---

## 1. Test Environment & Device Coverage Matrix

| Target / Environment | Architecture / Page Size | Input Modalities | Verification Method | Status (2026-11-26) |
|---|---|---|---|---|
| **JVM + Robolectric 4.17 (SDK 34)** | macOS host JVM (JDK 21) | Synthetic `MotionEvent`, `KeyEvent`, Compose UI test rules, `MockWebServer`, Room `MigrationTestHelper` | `./gradlew testDebugUnitTest` + `:app:lintDebug` + `check_release.sh` | **VERIFIED (Automated)** |
| **Samsung Galaxy Tab S10 Ultra (`SM-X920`, 14.6", Android 16 / API 36, One UI 8.5 `80500`, `1848x2960` @ `280 dpi`)** | `arm64-v8a` (`PAGESIZE=4096`) | Physical S Pen (EMR + BLE Air Actions), palm rejection, touch, Samsung DeX, external keyboard/mouse | `./tools/connect-tablet.sh --install`, `docs/testing/spen-device-test-plan.md`, `:benchmark:connectedBenchmarkAndroidTest` | **UNVERIFIED (Read-only ADB properties confirmed; interactive run deferred so active user session was not interrupted)** |
| **Android 15/16 16 KiB Page-Size Device / Emulator** | `arm64-v8a` / `x86_64` (16 KiB kernel) | Touch, keyboard | Static ELF/ZIP audit PASS (`audit_native_alignment.py` + `zipalign -c -P 16 4`); live 16 KiB kernel boot test pending | **STATIC PASS / RUNTIME UNVERIFIED** |
| **Compact Android Tablet (8–11", Portrait/Split-Screen)** | `arm64-v8a` | Touch, stylus | Adaptive layout unit/Compose logic verified; physical UI review pending | **UNVERIFIED** |
| **Standard Android Phone (`< 600dp`)** | `arm64-v8a` | Touch, TalkBack | `NavigationBar` & compact `TopAppBar` code verified; physical UI review pending | **UNVERIFIED** |
| **Minimum SDK Floor (`API 28`, Android 9)** | `arm64-v8a` / `armeabi-v7a` | Touch | Lint API-level checks (`NewApi`) 0 errors; hardware run pending | **LINT PASS / RUNTIME UNVERIFIED** |
| **External Desktop Interop (Adobe Acrobat / Foxit, Anki Desktop, Zotero, Obsidian)** | macOS / Windows desktop apps | File import/export | Automated cross-verification via Apache PDFBox 3.0.8, SQLite `.apkg` codec, BibTeX/RIS & Markdown golden tests; manual desktop app import pending | **AUTOMATED PASS / EXTERNAL APP UNVERIFIED** |

---

## 2. Unverified Combinations Explicitly Recorded

Per Phase 8 Master Prompt §27 & §34, the following combinations remain explicitly **UNVERIFIED** until tested on physical hardware and must NOT be claimed as hardware-tested:
- Physical S Pen pen-to-pixel latency, palm rejection, tilt/pressure feel, Hold-to-Snap, and BLE Air Actions on Galaxy Tab S10 Ultra.
- Physical Samsung DeX external monitor resizing and right-click/drag ergonomics.
- On-device ML Kit GenAI (AICore / Gemini Nano) runtime availability on Galaxy Tab S10 Ultra.
- Live 16 KiB kernel runtime execution (static 16 KiB ELF & ZIP alignment are 100% verified).
- Live Macrobenchmark P50/P90/P95 cold startup and scroll frame timing on device (harness compiled & ready in `:benchmark`).
