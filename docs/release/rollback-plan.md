# Lexpira / Tomevo — Release Rollback & Incident Recovery Plan

**Date:** 2026-11-26
**Scope:** Google Play (Internal / Closed / Production staged rollouts) & Samsung Galaxy Store.

---

## 1. Staged Rollout Policy

1. **Internal Testing (Track 1):** Owner + core test devices (Samsung Galaxy Tab S10 Ultra + secondary tablet/phone). Inspect Play Pre-Launch Report & `dumpsys` memory/startup telemetry.
2. **Closed Testing (Track 2):** Minimum 12 opted-in testers over 14 consecutive days (if applicable to account type); monitor Android Vitals crash rate (`< 1.09%` user-perceived crash threshold) and ANR rate (`< 0.47%`).
3. **Production Staged Rollout:** `5% → 20% → 50% → 100%`, pausing at least 48 hours between increments to inspect crash traces (re-symbolicated via retained `mapping.txt`).

---

## 2. Immediate Rollback Triggers (Halt Rollout Within 1 Hour)

Halt rollout immediately on Google Play Console / Samsung Seller Portal if any of the following occurs:
- Any confirmed **P0** defect: startup crash loop, Room migration failure, PDF corruption/overwrite, data loss in annotations/notes/FSRS history, exposed API credentials, or unintended document upload.
- User-perceived crash rate exceeds `0.5%` or ANR rate exceeds `0.25%` on the new version code.
- Policy warning or 16 KiB native crash reported on Android 15/16/17 devices.

---

## 3. Rollback & Forward-Fix Procedure

Because Android forbids downgrading `versionCode` on devices that already received an update:

1. **Halt Staged Rollout Immediately:** Click **Halt rollout** in Google Play Console (and pause distribution in Samsung Galaxy Store Seller Portal) so zero additional users receive the faulty build.
2. **Preserve User Data First:** Remind affected testers/users to create an encrypted `.tomevo-backup` archive before uninstalling or clearing storage.
3. **Retrace Crashes:** Deobfuscate stack traces using the archived `mapping.txt` corresponding to the affected `versionCode`.
4. **Ship Monotonic Hotfix (`versionCode + 1`):**
   - Branch from the last known-good release tag (`git tag -l 'v*'`).
   - **Database safety rule:** If the faulty release bumped Room schema version (`vN`), the hotfix **must never drop user tables or regress schema version below `vN`**; add a lossless corrective migration `vN → v(N+1)` covered by `MigrationTestHelper`.
   - Re-run `bash tools/release/check_release.sh` (0 failures, 0 lint errors, 0 license/16 KiB errors).
   - Verify on physical Galaxy Tab S10 Ultra, sign with production upload key, and roll out hotfix to Internal → Production.
5. **Post-Incident Audit:** Record root cause, affected `versionCode`, regression test added, and updated quality gate in `docs/testing/regression-report.md`.
