# Lexpira / Tomevo — Signing Strategy & Key Continuity Plan

**Date:** 2026-11-26
**Application ID:** `com.tomevo.app` (Smoke preview: `com.tomevo.app.smoke`)

---

## 1. Environment-Only Key Injection (Zero Secrets in VCS)

`app/build.gradle.kts` reads signing credentials strictly from private build environment variables:

```bash
export LEXPIRA_UPLOAD_KEYSTORE=/secure/outside-repo/tomevo-upload.jks
export LEXPIRA_UPLOAD_STORE_PASSWORD='...'
export LEXPIRA_UPLOAD_KEY_ALIAS='tomevo-upload'
export LEXPIRA_UPLOAD_KEY_PASSWORD='...'
```

- All four variables must be set together; partial configuration fails Gradle immediately.
- When unset (e.g., local verification / CI), `app-release.aab` and `app-release-unsigned.apk` are generated **unsigned** for R8/16 KiB/lint verification only and **must never be uploaded**.
- The `smoke` build type (`com.tomevo.app.smoke`, launcher label *Tomevo Preview*) uses the debug certificate intentionally and isolates local storage so on-device QA never collides with development or production installs.

---

## 2. Multi-Store Signing Continuity (Google Play vs. Samsung Galaxy Store)

**Critical Risk:** Two APKs/AABs with the same `applicationId` (`com.tomevo.app`) signed with **different** release certificates cannot update each other cleanly on Android (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).

### Recommended Owner Strategy (Requires Explicit Owner Approval Before First Upload)

1. **Generate one strong 4096-bit RSA (or ECDSA) Release Keystore offline** (validity 25+ years) and store encrypted backups in at least two offline locations (hardware security key / encrypted vault). Never commit to Git or CI logs.
2. **Google Play:** Enroll in **Play App Signing** using this keystore as either:
   - *(Option A — Unified certificate across Play & Galaxy Store):* Export/upload the exact same app signing key to Play App Signing AND sign Galaxy Store builds with that same certificate (or enroll the same key in Galaxy Store App Signing) so users migrating between Play and Galaxy Store keep update compatibility.
   - *(Option B — Play-managed app signing key + separate upload key):* Keep Play App Signing managed by Google with a separate upload key, and document explicitly that Google Play installs and Galaxy Store installs are separate distribution tracks that should be updated from their originating store.
3. **Never ship the debug certificate** to any external testing or store track.
4. **Mapping Retention:** Archive `app/build/outputs/mapping/release/mapping.txt` alongside the exact `versionCode`, Git commit SHA, and `SHA256SUMS.txt` for every signed build.
