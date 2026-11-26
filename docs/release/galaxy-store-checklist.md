# Lexpira / Tomevo — Samsung Galaxy Store Preparation Checklist

**Date:** 2026-11-26
**References:** `https://developer.samsung.com/galaxy-store/prepare.html`, `https://developer.samsung.com/galaxy-store/launch.html`, `https://developer.samsung.com/galaxy-store/distribution-guide.html`

> **Hard Policy Rule:** Never imply Samsung endorses Lexpira/Tomevo, never misuse Samsung / Galaxy AI trademarks, never claim unverified hardware behavior, and **never invoke Galaxy Store publishing endpoints automatically**.

---

## 1. Seller Portal Readiness & Account Requirements

- [ ] Register Samsung Account & **Samsung Galaxy Store Seller Portal** profile.
- [ ] Verify whether Commercial Seller status (D-U-N-S verification) is required for the intended distribution countries / S Pen Remote Actions listing.
- [ ] Confirm brand & package name availability (`com.tomevo.app`) in Seller Portal before first irreversible upload.
- [ ] Provide verified owner support email (`fehmi@kaizokuoni.com` or updated owner support contact) and public privacy policy URL (`https://fehmicitiloglu.github.io/tomevo-privacy-policy/`).

---

## 2. Binary, Signing & Hardware Compatibility

| Item | Requirement | Lexpira / Tomevo Status |
|---|---|---|
| **Single Source Tree** | Do not fork codebase per store; ship identical signed build identity unless store-specific config is strictly necessary. | **MET** (`app/build.gradle.kts` single source tree) |
| **Binary Format** | Galaxy Store accepts signed `.aab` or `.apk` (check active Seller Portal track option). | **MET** (`tools/release/prepare_store_release.sh` prepares & verifies both `app-release.aab` and `app-release.apk`) |
| **Signing Key Continuity** | **Critical warning:** Google Play App Signing re-signs AABs with a Play-managed key, whereas Galaxy Store delivers the signing key uploaded to Seller Portal (or Galaxy Store App Signing if opted in). Never assume Play-signed and Galaxy-signed installs cross-upgrade seamlessly — see `docs/release/signing-strategy.md`. | **DOCUMENTED — OWNER DECISION REQUIRED** |
| **Target SDK & 16 KiB Alignment** | `targetSdk = 36`, 64-bit ABIs (`arm64-v8a`, `x86_64`), 16 KiB ELF `PT_LOAD` alignment verified on both APK and AAB. | **MET** (`audit_native_alignment.py`) |
| **Samsung Tablet & S Pen Metadata** | `spen_remote_actions.xml` (v1.2, all 8 gestures, localized EN/TR `@string` labels), `REMOTE_ACTION` intent-filter + meta-data, `resizeableActivity="true"`, DeX shortcuts & mouse hover/right-click. | **CODE COMPLETE; PHYSICAL TABLET VERIFICATION PENDING** |
| **Optional S Pen Air Actions `enable_key`** | By Samsung design, third-party Air Actions default to OFF in One UI Settings unless enabled manually by the user or granted an `enable_key` via `spen.sec@samsung.com`. | **OPTIONAL POST-ACCEPTANCE OWNER REQUEST** |

---

## 3. Store Listing & Review Hygiene

- [ ] Capture genuine screenshots on **Samsung Galaxy Tab S10 Ultra** (landscape reading, dark hue-preserving mode, S Pen annotation, split workspace PDF + Research Note, Learning Studio) and DeX window mode — **no static mockups**.
- [ ] Clearly distinguish **offline native features** from **optional BYOK external AI providers** in EN & TR store descriptions (see `docs/release/store-metadata.md`).
- [ ] Do **not** claim Samsung Galaxy AI integration (Note Assist / Writing Assist / Drawing Assist are unavailable to third-party apps per `docs/ai/galaxy-ai-capability-audit.md`).
- [ ] Complete Galaxy Store content rating, country/region availability, and binary device-exclusion review (ensure Galaxy Tab S9 / S10 Ultra / tablet series are supported).
- [ ] **Deployment Automation Evaluation:** Samsung provides the Galaxy Store Developer API (`GSDA`) and community Fastlane plugins for automated uploads, but per non-negotiable release rules, Lexpira uses `tools/release/prepare_store_release.sh` with an explicit **manual approval gate** and manual Seller Portal upload so no unintended production push can occur.
