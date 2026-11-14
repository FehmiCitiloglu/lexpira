# Release preparation — 0.5.0-beta1

This is a preparation packet, not a Play submission or legal clearance.
Device acceptance is intentionally left to the project owner after Phase 5.

## Artifacts and signing

- `app/build/outputs/apk/debug/app-debug.apk`: development build, package `com.lexpira`.
- `app/build/outputs/apk/smoke/app-smoke.apk`: R8/resource-shrunk device-test build,
  debug certificate, package `com.lexpira.smoke`, launcher name **Lexpira Preview**.
  Installs separately and does not share documents/keys with the development app.
- `app/build/outputs/bundle/release/app-release.aab`: optimized production bundle.
  It is **unsigned unless upload signing is configured**. Never publish the smoke
  variant or use its debug certificate as an upload key.
- `app/build/outputs/mapping/release/mapping.txt`: preserve with the exact release
  bundle for crash retracing / Play mapping upload.

Production signing is environment-only; no key or password is stored in the repo:

```text
LEXPIRA_UPLOAD_KEYSTORE=/absolute/path/to/upload-key.jks
LEXPIRA_UPLOAD_STORE_PASSWORD=...
LEXPIRA_UPLOAD_KEY_ALIAS=...
LEXPIRA_UPLOAD_KEY_PASSWORD=...
```

Configure the four variables privately in the build environment, then run
`./gradlew :app:bundleRelease`. Partial signing configuration fails. The test APK
always uses the existing debug signing configuration and a separate package id.

## Repeatable checks

```bash
export ANDROID_HOME=/path/to/Android/sdk
bash tools/release/check_release.sh
```

The script verifies unit tests, Android Lint, debug/optimized builds, exact dependency
notices, 64-bit ELF 16 KiB segment alignment, APK ZIP page alignment and APK signing.
Build Tools 36.0.0 is used for the independent ZIP/signature checks. R8 is enabled for
release and smoke; release rules rely on AndroidX/ML Kit/Room consumer rules rather
than blanket keep-all or blanket missing-class suppression.

## Play metadata draft

Application id: `com.lexpira`. Version code: `5`. Version: `0.5.0-beta1`.
Target SDK: 36; compile SDK: 37; minimum SDK: 28. Target 36 matches the
[current Play target requirement](https://support.google.com/googleplay/android-developer/answer/11926878).
The target is pinned deliberately; upgrade-to-latest tooling/SDK lint warnings are
review notes, not hidden in a blanket lint baseline.

Suggested category: Education. No advertising, account creation, subscription,
payment or remote app backend has been added. Do not declare supported hardware or
performance as tested before the owner's actual tablet/DeX session.

Short English description (draft):

> Academic PDF reading, pen notes and vocabulary study, offline first.

English description (draft):

> Lexpira brings PDF reading, handwritten and text annotations, research notes and
> vocabulary study into one local workspace. Read two imported PDFs in a split
> workspace, switch between Read and Study modes, and use desktop keyboard shortcuts.
>
> Look up words using separately installed dictionary packs, save source-linked
> vocabulary and review flashcards on a spaced schedule. Optional OCR and Google
> Translate work on-device with a separate privacy opt-in and downloadable translation
> model. Google Translate powers machine translation. Supported AICore devices can
> summarize selected English passages using the optional on-device AI action.
>
> EVREN cloud AI is optional and requires your own API key, provider terms acceptance
> and cloud-processing consent. Your provider may charge separately. AI outputs are
> labeled and can be inaccurate. No whole-document cloud upload happens automatically.
>
> PDFs, notes and learning data remain in app-private storage. Explicit exports and
> Android share actions let you choose a destination. The app has no advertising or
> account system. Interface language is currently English. Dictionary corpus and
> offline speech voices are supplied separately. Device capability and model
> availability affect optional pen/AI/language features.

Short Turkish description (draft):

> PDF okuma, kalem notları ve kelime çalışması için çevrimdışı çalışma alanı.

The Turkish listing must explicitly say that the current UI is English and that
EVREN requires a user-provided key; do not imply that the dictionary already ships
an EN–TR dataset or that every Galaxy tablet supports AICore.

## Privacy and Data Safety inputs

The exact in-app policy is `app/src/main/assets/legal/privacy.txt`, reachable through
Settings → Privacy, AI disclosure & third-party licenses. The publisher must provide
an actual developer contact and a public, accessible policy URL before submission.
This work does not invent either, publish a policy or accept store terms.

Review the exact SDK versions/build against Google's [ML Kit Android disclosure](https://developers.google.com/ml-kit/android-data-disclosure)
and [ML Kit GenAI terms](https://developers.google.com/ml-kit/genai/terms). Starting points:

| Flow | Behavior to disclose / verify |
|---|---|
| Core reading, ink, research and cards | Local data; no app-owned analytics or account backend |
| Optional Google tools | Separate default-off consent; SDK diagnostics/identifiers/performance data and model-update traffic |
| OCR / language id / Google Translate | On-device input/output processing; do not call all SDK behavior “network-free” |
| Optional AICore summaries | Runtime support check, Google tools consent, explicit model download/processing; beta API |
| Optional EVREN | Selected user content sent only after enabled/consented action; provider terms, retention and charges are external |
| Keys | Keystore-backed, excluded from exports/logs; do not describe user-supplied credentials as app-owned credentials |
| Exports/shares | User-initiated content sent to selected apps; copies persist independently at the recipient |
| Data deletion | Local cache controls and Android clear-storage/uninstall; no app account to delete |
| Backups/transfers | Disabled plus explicit file/database/preference exclusions, including device and cross-platform transfer rules |

The publisher must classify the optional SDK/cloud flows in the actual Play form,
verify retention/deletion assertions with provider terms, and review the content
rating/target-audience questionnaire. A prefilled compliance claim is not generated.

## Licenses

`app/src/main/assets/legal/third-party.txt` enumerates the exact resolved runtime
graph and bundled upstream notices. `verifyReleaseNotices` blocks release/smoke if
the graph changes, license metadata is unresolved, or copyleft metadata is flagged.
The single explicit `javax.inject:1` metadata override links to its official source
license header because its published POM omits license entries. No corpus is bundled;
imported dictionary licenses remain pack-specific.

The Google Translate badge is an unmodified official asset. Do not remove its adjacent
machine-translation attribution. Review model/SDK terms in addition to POM licenses.

## Owner acceptance before store upload

- Run the physical tablet checklist in `docs/testing/phase-5-device-checklist.md`.
- Confirm source PDF integrity, pen/mouse input, two-pane independence and export
  compatibility with Samsung Notes / at least one other receiving PDF app.
- Confirm unsupported AICore/voice/model cases remain usable without cloud fallback.
- Provide developer contact, public policy URL, screenshots/feature graphic, content
  rating and accurate Data Safety answers for this exact bundle.
- Configure the real upload key; verify the production signature and retain mapping.
- Use Play internal testing/pre-launch results before deciding to publish.
