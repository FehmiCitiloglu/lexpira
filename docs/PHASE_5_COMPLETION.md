# Phase 5 — Premium polish and release engineering

Implemented on 14 November 2026. Physical tablet acceptance is deferred to the owner,
as requested. This report records development and emulator checks; it is not a Play
publication or a claim that Galaxy/DeX/AICore hardware has passed acceptance.

## Delivered behavior

- **Read / Study:** a quiet reading mode hides authoring controls and hover lookup;
  Study restores the annotation/language workflow. Existing marks remain visible.
  Each pane retains its mode in the document session across tab/layout changes.
- **Two-document workspace:** each PDF has a distinct navigation entry and Hilt
  ViewModel store, separating document state, annotations and history. At 1,000 dp
  or wider, both panes are visible; smaller windows use primary/secondary tabs.
  AndroidX viewport state is retained while a pane's View is removed or recreated.
  Initial page/zoom restoration waits for the first PDF content load.
  The second document can be changed or closed without replacing the first.
- **Keyboard / mouse:** Ctrl+F, PgUp/PgDn, Ctrl++/−, Ctrl+0, Ctrl+Z/Shift+Z/Y,
  Ctrl+D, Ctrl+Tab, Escape and a shortcut reference. Commands bubble after editable
  controls; ordinary typing/Tab are preserved. Ctrl+wheel zoom uses native motion
  events. Pane activation follows focus and pointer input. Page labels, navigation
  and current-page OCR use the page occupying the largest visible area so a sliver
  of the preceding page cannot trap forward navigation.
- **PDF handoff:** original or ink/text-mark copies are shared via Android ACTION_SEND
  with a scoped FileProvider URI and read-only permission. The user selects Samsung
  Notes where available. No private Samsung API or explicit recipient is used.
  Original PDFs are never overwritten. Temporary copies are bounded and expired on
  subsequent shares. Comments/notebook notes remain notebook exports; underline and
  strikeout retain the existing documented approximation.
- **Optional on-device summaries:** the public ML Kit GenAI summarization beta API
  checks AICore feature status, uses default-off Google tools consent, and previews
  processing/model download. English article selections of 401–12,000 characters
  produce three bullets when supported; SDK token/content constraints still apply.
  Results are labeled AI-generated and can be explicitly saved with provenance.
  Unsupported devices get an error without an automatic cloud fallback.
- **Accessibility / layout:** reader and library overflow menus replace crowded
  action bars; split controls wrap and respect system-bar safe areas; pane bounds
  constrain floating content. Settings
  radio rows form a semantic selection group, switches have labels, and the launcher
  icon includes a monochrome layer. Physical TalkBack/200% scaling remains in the
  owner's acceptance list.

## Release preparation

Version code **5**, version **0.5.0-beta1**. Release and smoke variants use R8 and
resource shrinking. `com.lexpira.smoke` / **Lexpira Preview** uses a debug certificate
and separate app storage; production upload signing is configured only by private
environment variables. No signing key has been generated or committed.

Privacy, optional Google SDK diagnostics, on-device AI and EVREN BYOK charges are
disclosed in-app. Backup/transfer exclusions are explicit. The generated third-party
report enumerates **230 exact runtime dependencies**, **0 unresolved license metadata
entries**, **0 copyleft metadata flags** and **5 distinct extracted notice texts**.
A release gate rejects stale/incomplete notices. This metadata inventory does not
replace SDK/model terms or publisher license review.

Build/check instructions, store listing drafts, Data Safety inputs, signing variables
and publisher-owned items are in [PLAY_RELEASE.md](release/PLAY_RELEASE.md).

## Verification

| Check | Result |
|---|---|
| JVM tests | **520 passed**, 0 failures/errors/skips; includes Compose/Robolectric pane isolation across adaptive movement and temporary pane removal |
| Python tests | **4 passed**: release metadata/ELF helpers (3), dictionary builder (1) |
| Android Lint | **0 errors, 8 warnings**; deliberate target/tooling dependency upgrade advisories, no blanket baseline |
| Debug APK, R8 preview APK, release AAB | All built successfully |
| Exact runtime notice gate | Passed |
| 64-bit native alignment | APK and AAB: **14 libraries each**, 0 PT_LOAD alignment failures at 16 KiB |
| APK ZIP page alignment | Passed `zipalign -c -P 16 4` |
| Preview signature | Passed `apksigner verify`; Android Debug certificate as intended |
| Partial upload signing configuration | Intentionally rejected during Gradle configuration; no key created |
| Production bundle signature | Confirmed unsigned in this environment; upload signing remains publisher-owned |
| API 37 emulator, optimized preview | Cold launch, SAF import, narrow/wide split, isolated titles/page counters, page 2 retained across tab/layout/settings transitions and process restart, PgDn advances 1→2→3, Ctrl+Tab/Ctrl+F/Ctrl+D, standard PDF share chooser and privacy/license pages exercised |

The emulator uses synthetic PDFs only. A real model inference, S Pen latency/hover,
DeX mouse behavior, Samsung Notes import, TalkBack, large-font clipping and real-device
performance are not claimed as verified. Use the [device checklist](testing/phase-5-device-checklist.md)
for the later owner session.

## Reviewable artifacts

- `app/build/outputs/apk/debug/app-debug.apk` — development app.
- `app/build/outputs/apk/smoke/app-smoke.apk` — optimized device-test preview (~117 MiB).
- `app/build/outputs/bundle/release/app-release.aab` — unsigned production bundle (~56 MiB).
- `app/build/outputs/mapping/release/mapping.txt` — preserve alongside the exact AAB.
- `app/build/reports/lint-results-debug.html` — lint report.

SHA-256 for the verified artifacts:

```text
Preview APK: 18e304b6d2a3e096ebc5ac6a38c20547a5210fc9198cd7f0f0d6799705a67513
Release AAB: 624b434c0477ae9c0bcb7e4d7c2fe4f3100365376ee52cd96015beec0e3eef3c
```

Before any Play upload, provide the real developer contact/public privacy URL, upload
key, store graphics and declarations, complete hardware acceptance, and review the
internal-testing/pre-launch results. No store upload or external sharing was performed.

## API references

- [Android keyboard commands](https://developer.android.com/develop/ui/compose/touch-input/keyboard-input/commands)
- [Multi-window support](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode)
- [ML Kit on-device summarization](https://developers.google.com/ml-kit/genai/summarization/android)
- [R8 / resource optimization](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization)
- [Android backup and transfer rules](https://developer.android.com/identity/data/autobackup)
