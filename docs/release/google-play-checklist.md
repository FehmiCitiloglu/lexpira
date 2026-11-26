# Lexpira / Tomevo — Google Play Compliance & Submission Checklist

**Date:** 2026-11-26
**Target Artifact:** Signed `app/build/outputs/bundle/release/app-release.aab` (`com.tomevo.app`, `versionCode = 8`, `versionName = 0.5.0-beta4`)
**Policy Sources Verified:** `developer.android.com/google/play/requirements/target-sdk`, `developer.android.com/guide/practices/page-sizes`, Google Play Developer Program Policies (AI-Generated Content, Data Safety, Personal Account Closed Testing).

> **Hard Policy Rule:** This checklist is a release-preparation record only. Do **NOT** claim Google Play approval or submit automatically without explicit project owner action.

---

## 1. Platform & Technical Requirements

| Requirement | Official Rule (Verified Nov 2026) | Lexpira / Tomevo Status | Evidence |
|---|---|---|---|
| **Target API Level** | New apps & updates must target **Android 16 (API 36)** or higher (effective Aug 31, 2026). | **MET (`targetSdk = 36`, `compileSdk = 37`, `minSdk = 28`)** | `gradle/libs.versions.toml`, `app/build.gradle.kts` |
| **Artifact Format** | Android App Bundle (`.aab`) mandatory for Google Play. | **MET** (`app-release.aab` built & verified) | `./gradlew :app:bundleRelease` |
| **16 KiB Native Page-Size Compatibility** | Required for all 64-bit apps targeting API 35+ (Play hard enforcement Feb 1, 2027). | **MET** (all 64-bit `.so` ELF `PT_LOAD` segments ≥ 16,384 bytes; OpenJPEG JPXFilter omitted; pure-Kotlin vector index) | `tools/release/audit_native_alignment.py`, `zipalign -c -P 16 4` |
| **Baseline Profiles** | Recommended for startup & frame smoothness on Play Store installs. | **MET** (`androidx.profileinstaller:1.4.1` + `app/src/main/baseline-prof.txt` compiled into AAB) | `app/build.gradle.kts`, `app/src/main/baseline-prof.txt` |
| **R8 & Deobfuscation Mapping** | `isMinifyEnabled = true`, `isShrinkResources = true`, upload `mapping.txt` to Play Console. | **MET** (`app/build/outputs/mapping/release/mapping.txt` retained) | `app/build.gradle.kts`, `tools/release/prepare_store_release.sh` |
| **Permissions Minimization** | Only `INTERNET` and opt-in `POST_NOTIFICATIONS` (API 33+). Zero `MANAGE_EXTERNAL_STORAGE` or broad media permissions. | **MET** | `app/src/main/AndroidManifest.xml` |

---

## 2. Google Play AI-Generated Content Policy Compliance

| Requirement | Lexpira / Tomevo Implementation | Status |
|---|---|---|
| **In-App Flagging / Reporting Without Leaving App** | `AiContentReportDialog` directly reachable via **Flag output** action on every generative AI output surface (`AskPdfPanel` Q&A answers & hierarchical summaries, `ExplanationCard`, `VisionAcademicHost`, `SocraticReadingSheet`). | **MET** (`AccessibilityAndAiReportUiTest`) |
| **Privacy-Minimized Reporting** | Records only feature surface, provider ID, model ID, category, and optional redacted user note (`SafeLogger.redact`); **never attaches private PDF text, prompt excerpts, or API credentials**. | **MET** (`AiContentFlagStoreTest`) |
| **Honest Delivery Disclosure** | Explicitly distinguishes **Save Locally** (device-only safety log, never falsely claims server transmission) vs user-initiated **Share Redacted Report** via Android Sharesheet, and notes that external BYOK AI providers maintain independent reporting channels. | **MET** |
| **AI Provenance Labeling & Guardrails** | Every AI output carries provider/model provenance badge (`AI-generated`); `PromptInjectionGuard` fences source text and sanitizes Markdown/URIs; AI defaults to `NoAiProvider` (`"disabled"`). | **MET** (`RagEvaluationAndSecurityTest`) |

> **Owner Policy Review Note:** Because Tomevo is an offline-first academic workspace with optional BYOK external AI and no app-owned telemetry/reporting backend, the local safety log + user-initiated redacted report share satisfies privacy-first reporting while avoiding silent exfiltration of private PDFs. If Google Play Console review requests a dedicated hosted abuse-report ingestion endpoint for the built-in optional EVREN provider, treat that as a launch follow-up before moving from Closed Testing to Production.

---

## 3. Play Console Declarations & Testing Gates (Owner Action Required)

- [ ] **Developer Account Verification:** Complete identity / D-U-N-S / contact verification in Play Console (do not publish placeholder info).
- [ ] **Closed Testing Rule (Eligible New Personal Developer Accounts):** If publishing under an eligible newly created personal developer account, complete **at least 12 continuously opted-in testers over 14 consecutive days** on a Closed Testing track before applying for Production access. Do not claim completion until Play Console confirms eligibility.
- [ ] **Privacy Policy Sync:** Publish updated `app/src/main/assets/legal/privacy.txt` text (including Phase 10 in-app AI flagging paragraph) to `https://fehmicitiloglu.github.io/tomevo-privacy-policy/`.
- [ ] **Data Safety Form:** Declare local-only default behavior, optional default-off Google ML Kit SDK diagnostics/model downloads, optional BYOK external AI transmission of user-selected passages only, and zero account/ad/analytics SDKs (exact table in `docs/release/PLAY_RELEASE.md`).
- [ ] **App Content Declarations:** Content rating (IARC), target audience (non-child academic/general productivity), government/news/financial/health declarations, AI-generated content declaration.
- [ ] **Tablet & Large-Screen Store Listing:** Upload genuine screenshots captured from a real build on Galaxy Tab S10 Ultra (landscape & portrait) plus phone/7"/10" screenshots and 1024×500 feature graphic.
- [ ] **Upload Key Signing:** Build `app-release.aab` with real `LEXPIRA_UPLOAD_*` credentials and enroll in Play App Signing (see `docs/release/signing-strategy.md`).
- [ ] **Pre-Launch Report Review:** Upload first to **Internal Testing** track, inspect Play Pre-Launch crash/accessibility/security report, then promote manually to Closed Testing.
