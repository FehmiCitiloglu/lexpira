# Release preparation — 0.5.0-beta4

This is a preparation packet, not a Play submission or legal clearance.
Device acceptance is intentionally left to the project owner after Phase 5.

## Artifacts and signing

- `app/build/outputs/apk/debug/app-debug.apk`: development build, package `com.tomevo.app`.
- `app/build/outputs/apk/smoke/app-smoke.apk`: R8/resource-shrunk device-test build,
  debug certificate, package `com.tomevo.app.smoke`, launcher name **Tomevo Preview**.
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

Application id: `com.tomevo.app`. Version code: `8`. Version: `0.5.0-beta4`.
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

> Tomevo brings PDF reading, handwritten and text annotations, research notes and
> vocabulary study into one local workspace. Read two imported PDFs in a split
> workspace, switch between Read and Study modes, and use desktop keyboard shortcuts.
>
> Look up words using separately installed dictionary packs, save source-linked
> vocabulary and review flashcards on a spaced schedule. Optional OCR and Google
> Translate work on-device with a separate privacy opt-in and downloadable translation
> model. Google Translate powers machine translation. Supported AICore devices can
> summarize selected English passages using the optional on-device AI action.
>
> Cloud or external AI (built-in EVREN, or bring-your-own-key OpenAI, Gemini, Claude,
> OpenRouter, Groq, DeepSeek, Mistral, custom OpenAI-compatible endpoints, or local
> Ollama servers) is optional and requires configuration, provider terms acceptance
> where applicable, and explicit consent. Your provider may charge separately. AI
> outputs are labeled and can be inaccurate. No whole-document cloud upload happens
> automatically.
>
> PDFs, notes and learning data remain in app-private storage. Explicit exports and
> Android share actions let you choose a destination. The app has no advertising or
> account system. Interface supports English and Turkish (System default, English,
> or Türkçe in Settings). Dictionary corpus and offline speech voices are supplied
> separately. Device capability and model availability affect optional pen/AI/language
> features.

Short Turkish description (draft):

> PDF okuma, kalem notları ve kelime çalışması için çevrimdışı çalışma alanı.

Turkish description note & draft highlights:

- Arayüz artık hem **İngilizce** hem **Türkçe** olarak kullanılabilir (Ayarlar → Dil üzerinden Sistem varsayılanı, English veya Türkçe).
- Mağaza açıklamasında bulut/harici AI özelliklerinin isteğe bağlı olduğu ve kullanıcı anahtarı (BYOK) gerektirdiği açıkça belirtilmeli; sözlük veri setinin varsayılan olarak gömülü olmadığı veya her tablette AICore bulunmadığı net yazılmalıdır.

### Release notes ("What's new") — 0.5.0-beta4

English (`en-US`):

> • Reader 2.0: TOC/bookmarks/thumbnails drawer, 2-page spread, column snap, hue-preserving dark mode, reading ruler & offline Read-Aloud TTS
> • Library & Citations: Shelves, table view, focus timer, DOI/arXiv lookup, BibTeX/RIS, APA/IEEE/Obsidian citations & Citation/Figure Peek
> • Workspace & Research 2.0: PDF + live Note Editor, synthesis notes, figure excerpts, Synthesis Matrix, Knowledge Graph & offline LaTeX
> • S Pen ink handoff, palm rejection & hover translation improvements

Turkish (`tr-TR`):

> • Okuyucu 2.0: İçindekiler/yer imi çekmecesi, çift sayfa düzeni, sütun odaklama, renk korumalı karanlık mod ve çevrimdışı sesli okuma (TTS)
> • Kütüphane & Atıf: Raflar, tablo görünümü, odak sayacı, DOI/arXiv künye, BibTeX/RIS, APA/IEEE/Obsidian atıfları ve şekil/atıf önizleme
> • Araştırma 2.0: PDF + canlı Not Editörü, sentez notları, şekil kırpma, Sentez Matrisi, Bilgi Grafiği ve çevrimdışı LaTeX/Markdown
> • S Pen çizim akıcılığı, avuç içi reddi ve hover çeviri iyileştirmeleri

### Release notes ("What's new") — 0.5.0-beta3

English (`en-US`):

> • Multi-language translation across 50+ languages with automatic source detection, target language picker, and configurable AI explanation language
> • Tiered hover and selection translation combining offline dictionary, on-device ML Kit models, AI contextual translation, optional HTTPS web lookup, and System / Galaxy AI Translate fallback
> • Lasso & selected-area OCR to recognize printed PDF text or handwritten ink with instant word lookup, translation, and research note saving
> • Bug fixes across lasso selection, ink rendering, hover dispatch, and contextual annotation tools

Turkish (`tr-TR`):

> • 50'den fazla dilde otomatik kaynak dil algılama, hedef dil seçici ve ayarlanabilir AI açıklama dili ile çok dilli çeviri desteği
> • Çevrimdışı sözlük, cihaz içi ML Kit modelleri, bağlamsal AI çevirisi, isteğe bağlı HTTPS web sözlük araması ve Sistem / Galaxy AI Çeviri yedeğini birleştiren kademeli çeviri akışı
> • Kement (lasso) ile seçili PDF alanı veya el yazısı mürekkep için cihaz içi OCR metin tanıma, anında çeviri ve araştırma notuna kaydetme
> • Kement seçimi, mürekkep çizimi, S Pen hover ve bağlamsal araç çubuğunda hata düzeltmeleri ve akıcılık iyileştirmeleri

### Release notes ("What's new") — 0.5.0-beta2

English (`en-US`):

> • Full English and Turkish (Türkçe) interface support with an instant Language selector in Settings (System default, English, or Türkçe)
> • Unified Tomevo branding across all screens and dialogs
> • Multi-provider AI settings supporting OpenAI, Gemini, Claude, OpenRouter, Groq, DeepSeek, Mistral, Ollama, and custom OpenAI-compatible endpoints alongside EVREN
> • Improved brush previews, S Pen hover/selection tools, and reader UI polish

Turkish (`tr-TR`):

> • Ayarlar altında anlık geçişli İngilizce ve Türkçe arayüz desteği (Sistem varsayılanı, English, Türkçe)
> • Tüm ekran ve pencerelerde birleştirilmiş Türkçe/İngilizce dil tutarlılığı ve Tomevo marka güncellemesi
> • EVREN yanında OpenAI, Gemini, Claude, OpenRouter, Groq, DeepSeek, Mistral, Ollama ve özel OpenAI uyumlu uç noktalar için çoklu AI sağlayıcı desteği
> • Geliştirilmiş fırça önizlemeleri, S Pen vurgulu seçim ve okuyucu arayüz iyileştirmeleri

## Privacy and Data Safety inputs

The exact in-app policy is `app/src/main/assets/legal/privacy.txt`, reachable through
Settings → Privacy, AI disclosure & third-party licenses. Published policy URL:
`https://fehmicitiloglu.github.io/tomevo-privacy-policy/` (contact: `fehmi@kaizokuoni.com`).
Verify Play Console Developer contact and Data Safety answers match this release.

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
