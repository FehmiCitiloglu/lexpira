# Galaxy AI & On-Device AI: Public API Availability Matrix

**Audience:** Android engineers deciding how to integrate AI features into a tablet PDF reader.
**Date of research:** 2026-10-27. **Method:** desk research only — see Scope/Method.

---

## 1. Scope

This document answers one question per capability: **can a third-party Android app (not published by Samsung or Google, no partner agreement) legally and publicly integrate this capability today?**

Covered capabilities:

- Samsung Galaxy AI features: Note Assist, Writing Assist, Drawing Assist, Galaxy AI summarization/translation
- S Pen Air Command integration
- On-device translation (ML Kit Translate)
- On-device OCR (ML Kit Text Recognition v2)
- On-device LLM (AICore / Gemini Nano via Android ML Kit GenAI APIs)
- The legitimate "use another app's AI" path: `ACTION_PROCESS_TEXT` and Android share intents

Out of scope: cloud LLM APIs (OpenAI, Gemini API, Firebase AI Logic), accessibility-service UI scraping, and anything requiring Samsung/Google partnership paperwork.

## 2. Method (no hardware)

- Desk research only. **No Samsung Galaxy device, tablet, S Pen, or DeX dock was available for testing.** Therefore `SUPPORTED_AND_TESTED` is impossible for every row and is never assigned.
- Sources: `developer.samsung.com` (SDK listings, S Pen Remote SDK docs, Neural SDK notice, DeX docs), `developer.android.com/ai` and Android reference docs, `developers.google.com/ml-kit` (Translate, Text Recognition v2, GenAI APIs, AICore Developer Preview), and the official Android Developers blog.
- Classification is based **only on documented public surfaces**. A capability is `PUBLIC_API_AVAILABLE_NOT_TESTED` if a documented, downloadable/public SDK or framework API exists that any developer can use without a partnership; `NOT_AVAILABLE` if it exists only as a Samsung product feature with no documented third-party API; `UNKNOWN` if public evidence is ambiguous or contradictory.
- Low-quality SEO/comparison sites claiming a "Galaxy AI SDK" with partner NDAs were **not** treated as evidence (see Evidence log, §8). No such SDK appears anywhere on `developer.samsung.com`.

### Policy: what is out of bounds

The following are **out of policy for this project, without exception**:

- **Reflection or binder calls into Samsung private services** (e.g. `com.samsung.android.*` internal AI services, IntelligenceService-style hidden interfaces). These are undocumented, break across One UI versions, and violate Samsung's licensing on non-public interfaces.
- **Undocumented intents / implicit actions not published in Samsung developer docs** (e.g. guessing intent extras to trigger Note Assist or Writing Assist).
- **Hidden/greylist Android APIs**, `@hide` framework classes, or anything requiring `android:sharedUserId`-style tricks.
- **Accessibility-service scraping of other apps' text** to simulate AI integration.
- Anything requiring a Samsung Partner Agreement, Knox partner onboarding, or an NDA-gated SDK is treated as `NOT_AVAILABLE` for us even if it exists privately.

Only documented, publicly downloadable or framework-shipped surfaces qualify as available.

## 3. Matrix

| Capability | Classification | Public surface (what the API actually exposes) | Evidence URL | Notes |
|---|---|---|---|---|
| **Note Assist** (Samsung Notes summarize/format/transcribe) | `NOT_AVAILABLE` | None. Feature lives inside the Samsung Notes app (summarize, auto-format, translate, transcription, Math solver). No Samsung SDK, intent, or content-provider surface is documented for third parties. | https://samsung.com/us/support/answer/ANS10000941 ; https://developer.samsung.com/ | Samsung's own docs describe it as an app feature (One UI 6.1+, Samsung account + internet, 200–4,000-char input). developer.samsung.com lists no Galaxy AI / Note Assist API. |
| **Writing Assist** (Samsung Keyboard rewrite/proofread/tone/translate/composer) | `NOT_AVAILABLE` | None. Runs inside Samsung Keyboard / One UI text-selection UI (One UI 7 "Writing assist"; formerly "Chat Assist"). Not exposed to app developers. | https://samsung.com/us/support/answer/ANS10000753 ; https://developer.samsung.com/ | An app cannot invoke, extend, or receive results from Writing Assist. Usable only by the end user manually inside our text fields. |
| **Drawing Assist** (One UI generative sketch/image) | `NOT_AVAILABLE` | None. One UI system/Samsung-app feature; no public API on developer.samsung.com. | https://developer.samsung.com/ ; https://en.wikipedia.org/wiki/Galaxy_AI | Nothing to integrate; relevant only as a user-facing feature on the device. |
| **Galaxy AI summarization / translation (calling Samsung's models from our app)** | `NOT_AVAILABLE` | None. Galaxy AI is delivered as Samsung product experiences (Samsung Notes, Samsung Keyboard, Interpreter/Live Translate, PDF overlay translation in Notes), not as a callable developer API. | https://developer.samsung.com/ ; https://developer.samsung.com/neural/overview.html ; https://samsung.com/us/support/answer/ANS10000753 | Samsung's own on-device NN runtime (Neural SDK) was **withdrawn from third-party developers** ("no longer provided to third-party developers"), which is the strongest official signal that Samsung on-device AI is not an open platform. Knox AI Services (SDC24) exposes data APIs to *partners* only. |
| **On-device translation** (ML Kit Translate) | `PUBLIC_API_AVAILABLE_NOT_TESTED` | `com.google.mlkit:language-id` / translation API: `Translation.getClient(options)`, on-device model download via `Translator.downloadModelIfNeeded()`, `translate(text)` → translated string. 50+ languages, offline, dynamic language-pack download. Attribution requirements apply. | https://developers.google.com/ml-kit/language/translation ; https://developers.google.com/ml-kit/language/translation/android | Same models as Google Translate offline mode; non-English↔non-English pivots through English (quality caveat for PDF text). No device tested by us. |
| **On-device OCR** (ML Kit Text Recognition v2) | `PUBLIC_API_AVAILABLE_NOT_TESTED` | `com.google.mlkit:text-recognition-v2` + script-specific artifacts: `TextRecognizer` → `Text` with blocks/lines/elements/symbols, bounding boxes, corner points, rotation, confidence, recognized language + text. Chinese, Devanagari, Japanese, Korean, Latin scripts. On-device, real-time capable. | https://developers.google.com/ml-kit/vision/text-recognition/v2 ; https://developers.google.com/ml-kit/vision/text-recognition/v2/android | Directly applicable to a PDF reader (page rasterization → OCR). Docs' own suggestion: pair OCR output with a GenAI prompt for document understanding. |
| **On-device LLM** (AICore / Gemini Nano via ML Kit GenAI APIs) | `PUBLIC_API_AVAILABLE_NOT_TESTED` | ML Kit GenAI APIs (built on the AICore system service; Gemini Nano models): **Summarization** (beta, bullets), **Proofreading** (beta), **Rewriting** (beta, predefined styles), **Image Description** (beta), **Speech Recognition** (alpha), **Prompt API** (beta, custom text/multimodal prompt, structured output, model selection). Streaming and non-streaming clients; `checkFeatureStatus()` (UNAVAILABLE/DOWNLOADABLE/DOWNLOADING/AVAILABLE); per-app inference quota (`ErrorCode.BUSY`, `PER_APP_BATTERY_USE_QUOTA_EXCEEDED`). | https://developer.android.com/ai/gemini-nano ; https://developers.google.com/ml-kit/genai ; https://developers.google.com/ml-kit/genai/prompt/android ; https://developers.google.com/ml-kit/genai/summarization/android | Public and usable **without** a partner program today (artifact coordinates documented, e.g. `com.google.mlkit:genai-summarization:1.0.0-beta1`). Hard device gate — only devices on Google's support lists (Pixel 8 Pro+ class, select Galaxy S24+/other OEM flagships; see per-API device tables), so a tablet fleet may partially lack support. Beta: no SLA, breaking changes possible. ML Kit GenAI Additional ToS apply. AICore is not a public SDK itself; ML Kit GenAI is the sanctioned access path. An **AICore Developer Preview program** exists for preview models (opt-in via Play testing program). |
| **S Pen Air Command integration** | `NOT_AVAILABLE` | No public API to register our app/action in the Air Command radial menu. Adjacent public surface: the **Galaxy S Pen Remote SDK** (Air Actions) — maps S Pen button presses and motion gestures to app KeyEvents via a manifest-declared `remote_action.xml` (`com.samsung.android.support.REMOTE_ACTION` intent-filter + meta-data); one remote action per app; foreground-only; default-off with user toggle in Settings, or `enable_key` granted by Samsung (`spen.sec@samsung.com`). | https://developer.samsung.com/galaxy-spen-remote/overview.html ; https://developer.samsung.com/galaxy-spen-remote/air-actions.html ; https://developer.samsung.com/galaxy-spen-remote/faq.html | Air Actions ≠ Air Command menu registration. S Pen Remote SDK is downloadable public (last release 2019, v1.0.1) → treat the *SDK* as `PUBLIC_API_AVAILABLE_NOT_TESTED`, but *Air Command integration* itself has no public entry point. A user can manually pin an app shortcut to Air Command in One UI settings — user action, not an API. |

## 4. Samsung public SDK findings

- **developer.samsung.com publishes no Galaxy AI SDK.** The Mobile/Wearable SDK catalog (Galaxy GameDev, Themes, Watch, Health, IAP SDK, Samsung Browser, Wallet, S Pen Remote, AR Emoji, DeX, Knox, Bixby) contains no AI/Galaxy AI API. Galaxy AI features appear on the site only as news/blog content and SDC session descriptions.
- **Samsung Neural SDK is withdrawn from third parties.** `developer.samsung.com/neural/overview.html` carries the notice: "The Samsung Neural SDK download policy has been changed, and the SDK is no longer provided to third-party developers." This was Samsung's only on-device NN execution SDK, and its closure for the public reinforces that on-device Samsung AI is not a developer platform.
- **Note Assist / Writing Assist / Drawing Assist are product features, not APIs.** Samsung's support documentation describes them purely as user-facing One UI 6.1+/One UI 7 features with device, language, Samsung-account and network prerequisites. There is no documented way for an app to invoke them or consume their output.
- **Knox AI Services** (SDC24 session) offers APIs "for accessing collected data, allowing seamless integration with partners' applications" — partner-gated Knox insight data, not Galaxy AI model access, and behind business onboarding. Classified out of reach for a normal third-party app.
- **Bixby** exists as a public developer platform (developer.samsung.com/bixby) but covers Bixby capsules (voice assistant NL), not Galaxy AI text capabilities. Not a substitute for summarization/translation of PDF text.
- **S Pen**: the only public Samsung mobile "AI-adjacent" surface is the S Pen Remote SDK / Air Actions (2019, static Java JARs, depends on internal S Pen Framework modules present only on Note-series-class devices). Air Command has no registration API. S Pen events are deliverable to the foreground activity only.
- **Unverified claims**: several SEO articles assert a "Galaxy AI SDK" gated by a Samsung Partner Agreement with ~41 integrated apps. None of this is corroborated anywhere on developer.samsung.com or Samsung newsroom; we treat these claims as unreliable and classify Galaxy AI as `NOT_AVAILABLE`. If Samsung later publishes a public SDK, this table must be revisited.

## 5. Native Android AI alternatives (ML Kit, AICore)

The practical substitute stack for a PDF reader is Google's, not Samsung's:

| Need | API | Status / gate |
|---|---|---|
| Page text extraction | ML Kit Text Recognition v2 | GA, on-device, any device via bundled/downloadable model |
| Translation of extracted text | ML Kit Translation | GA, on-device, 50+ languages, attribution required |
| Summarization of chapters/selections | ML Kit GenAI Summarization | **Beta**, device-gated (AICore devices only), 1–3 bullets, article/conversation input types |
| Rewrite / proofread / tone | ML Kit GenAI Rewriting / Proofreading | **Beta**, device-gated, short-message oriented |
| Custom PDF-specific prompts (e.g. "explain this passage") | ML Kit GenAI Prompt API | **Beta**, device-gated, text/multimodal input, structured output, per-app quota |
| Image description (figures) | ML Kit GenAI Image Description | **Beta**, device-gated |
| Speech (read-aloud transcription) | ML Kit GenAI Speech Recognition | **Alpha** |
| Full model control / custom weights | LiteRT + MediaPipe, Play for On-device AI model delivery | GA tools; own-model route avoids AICore device gates |

Key architectural points:

- **AICore is an Android system service**, not an API you code against directly; ML Kit GenAI APIs are the sanctioned client layer. Apps share the already-downloaded Gemini Nano model (no per-app model download for the shared model; feature downloads still occur per feature).
- **Device gate is the main adoption risk.** Feature APIs are supported on a documented subset of devices (Google's per-API device tables on the ML Kit GenAI pages); anything older is `FeatureStatus.UNAVAILABLE`. A PDF-reader AI feature must ship a graceful no-op/fallback (e.g. ML Kit Translate + Text Recognition work widely even where GenAI APIs are absent).
- **Quotas & reliability:** AICore enforces per-app inference quotas (`BUSY` with exponential-backoff guidance; long-duration battery quota). Not suitable for batch-processing a whole PDF silently; scope summarization to user-triggered, bounded inputs.
- **Terms:** ML Kit GenAI API Additional Terms of Service apply; ML Kit Translation has attribution guidelines; developers own output safety for GenAI APIs.
- Cloud/hybrid fallback for unsupported devices: Firebase AI Logic / Gemini API (out of scope here, listed for completeness — see `developer.android.com/ai/overview`).

## 6. ACTION_PROCESS_TEXT & sharing — the legitimate "use another app's AI" path

Since Galaxy AI cannot be invoked programmatically, the sanctioned way to let users reach *any* AI app (Google Translate, ChatGPT, Gemini, Copilot, Tasker-style automation) from our reader is the standard Android text-processing surface.

**As a provider of text (our app is the source — essential for a PDF reader):**

- Selected text in a standard Android text-selection UI automatically offers `ACTION_PROCESS_TEXT` handlers from other apps. If we use framework text selection (`TextView`/Compose selection), this is free — no code needed in our app. Apps with custom text selection must enumerate handlers themselves: `PackageManager.queryIntentActivities(new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain"))` and add `MenuItem`s — the exact pattern Google documented for in-app translation (Android 6.0 behavior; official blog link below).
- This is how Google Translate appears in our selection toolbar today, and how any AI app's "Summarize/Rewrite/Translate" action can appear there tomorrow — without Samsung APIs.

**As a consumer of text (we implement an AI action):**

- Declare an activity with `<intent-filter>` `android.intent.action.PROCESS_TEXT`, `category.DEFAULT`, `data mimeType="text/plain"` (one action per activity).
- Receive `Intent.EXTRA_PROCESS_TEXT` (`CharSequence`, may carry spans) and `Intent.EXTRA_PROCESS_TEXT_READONLY` (boolean).
- Started with `startActivityForResult()` semantics: return replacement text via `setResult(RESULT_OK, intent with EXTRA_PROCESS_TEXT)` before `finish()` when the source text is editable.

**Share intents (whole-document / whole-page path):**

- `ACTION_SEND` / `ACTION_SEND_MULTIPLE` with `EXTRA_TEXT` (text/plain) or `EXTRA_STREAM` (e.g. `application/pdf` via `FileProvider` content URI) through the Android Sharesheet (`Intent.createChooser`) reaches every AI app that registers a share target — including Samsung's own apps and Google Gemini/Translate apps. Current official guidance: `developer.android.com/develop/ui/compose/sharing/send` (Sharesheet, MIME types, custom targets/actions, share-target exclusion).
- Both directions are documented, stable, policy-safe framework APIs; no OEM cooperation required, and they work identically on Samsung tablets, DeX, and other devices.

**Practical implication for the reader:** ship AI features as (a) our own on-device implementations via ML Kit where device support exists, and (b) selection/share hooks so users can route text or the PDF to whichever AI app they already use. Do not attempt to trigger Samsung's AI UI.

## 7. DeX / multi-window notes

- Samsung DeX runs compliant apps in **freeform multi-window**; Samsung's guidance for DeX optimization is the standard Android multi-window contract: target SDK ≥ 24 and `android:resizeableActivity="true"` (developer.samsung.com/samsung-dex/modify-optimizing.html; how-it-works.html confirms "Resizable Window: Apps that comply with Android N Multi-Window standards… Free-Form Multi-Window Mode").
- Relevance to AI integration: selection toolbars, `ACTION_PROCESS_TEXT` activities, and Sharesheet flows must behave in freeform/resized windows (config-change handling, no assumed full-screen). Floating AI result panels we build must be activity/embedded-UI based (no SYSTEM_ALERT_WINDOW dependence).
- S Pen Remote events are delivered to the **foreground activity only** and must be unregistered on pause — relevant if we add pen-button shortcuts in multi-window.
- ML Kit and AICore availability is a device property, not a DeX property; DeX mode does not change the device-support gate.

## 8. Policy conclusions

1. **Every Samsung Galaxy AI capability (Note Assist, Writing Assist, Drawing Assist, Galaxy AI summarization/translation, Air Command integration) is `NOT_AVAILABLE` to third-party apps.** There is no public API to invoke, extend, or consume them. Build no feature that depends on their presence.
2. **Reflection into Samsung private services, undocumented intents, hidden APIs, and accessibility-based scraping are out of policy.** They are fragile across One UI versions, untestable for us (no hardware), and legally/contractually risky.
3. **On-device AI that we can ship today is Google's:** ML Kit Text Recognition v2 and Translate (GA, broadly available), and ML Kit GenAI APIs on top of AICore/Gemini Nano (beta, device-gated) for summarization/rewrite/prompting. None of these have been device-tested by this team — all `PUBLIC_API_AVAILABLE_NOT_TESTED`, so prototype validation on target tablets is a prerequisite before committing UX.
4. **The legitimate "use another app's AI" path is `ACTION_PROCESS_TEXT` + the Android Sharesheet.** Framework-documented, works with Google Translate and any AI app that registers handlers, and works in DeX/freeform windows.
5. **S Pen:** the Air Actions (S Pen Remote SDK) surface is public but marginal (2019 SDK, one action per app, foreground-only, default-disabled per app). Do not gate any core feature on it; Air Command menu integration does not exist as an API.
6. If Samsung ever publishes a Galaxy AI SDK publicly on developer.samsung.com, revisit this matrix; until then, treat third-party SEO claims of an SDK as noise.

## 9. Evidence log

| # | URL | What it establishes | Checked |
|---|---|---|---|
| E1 | https://developer.samsung.com/ | Mobile/Wearable SDK catalog: no Galaxy AI SDK of any kind is listed. | 2026-10-27 |
| E2 | https://developer.samsung.com/neural/overview.html | Samsung Neural SDK "no longer provided to third-party developers" — Samsung's on-device NN runtime is closed to the public. | 2026-10-27 |
| E3 | https://samsung.com/us/support/answer/ANS10000941 | Note Assist is a Samsung Notes app feature (One UI 6.1+, Samsung account + internet, 200–4,000 chars); no API mentioned. | 2026-10-27 |
| E4 | https://samsung.com/us/support/answer/ANS10000753 | Writing/Chat Assist is a Samsung Keyboard/One UI user feature with language/device prerequisites; no API. | 2026-10-27 |
| E5 | https://developer.samsung.com/galaxy-spen-remote/overview.html , .../air-actions.html , .../faq.html , .../download.html | S Pen Remote SDK (Air Actions) is the only public S Pen surface: manifest RemoteActions XML, KeyEvent delivery, one action per app, foreground-only, enable_key via spen.sec@samsung.com, SDK v1.0.1 (Sep 2019). No Air Command registration API. | 2026-10-27 |
| E6 | https://developer.samsung.com/conference/sdc24/sessions/knox-ai-service-for-business | Knox AI Services APIs are partner/business-oriented ("integration with partners' applications"); Galaxy AI cloud processing toggle is a Knox admin API — not an app API. | 2026-10-27 |
| E7 | https://developer.samsung.com/samsung-dex/modify-optimizing.html , https://developer.samsung.com/samsung-dex/how-it-works.html | DeX = freeform multi-window; enable via targetSdk ≥ 24 + `resizeableActivity="true"`. | 2026-10-27 |
| E8 | https://developer.android.com/ai , https://developer.android.com/ai/gemini-nano | Android AI surface: ML Kit GenAI APIs on AICore/Gemini Nano (Prompt, Summarization, Proofreading, Rewriting, Image Description, Speech Recognition), LiteRT custom models, AppFunctions (private preview), AICore Developer Preview. | 2026-10-27 |
| E9 | https://developers.google.com/ml-kit/genai , .../genai/summarization/android , .../genai/prompt/android , .../genai/aicore-dev-preview | ML Kit GenAI APIs: beta status ("not subject to any SLA or deprecation policy"), artifact coordinates (`com.google.mlkit:genai-summarization:1.0.0-beta1`), feature status/download flow, per-app AICore quota errors, device-support tables, Prompt API multimodal/structured output and model selection. | 2026-10-27 |
| E10 | https://developers.google.com/ml-kit/language/translation | ML Kit on-device translation: 50+ languages, offline, dynamic language packs, attribution guidelines; quality caveat for non-English pivots. | 2026-10-27 |
| E11 | https://developers.google.com/ml-kit/vision/text-recognition/v2 | ML Kit Text Recognition v2: on-device OCR across Chinese/Devanagari/Japanese/Korean/Latin; blocks/lines/elements/symbols with boxes, corners, rotation, confidence, language. | 2026-10-27 |
| E12 | https://developer.android.com/reference/android/content/Intent#ACTION_PROCESS_TEXT | Canonical reference for `ACTION_PROCESS_TEXT`, `EXTRA_PROCESS_TEXT`, `EXTRA_PROCESS_TEXT_READONLY`. | 2026-10-27 |
| E13 | https://android-developers.googleblog.com/2015/10/in-app-translations-in-android.html | Official pattern: query `PROCESS_TEXT` handlers via PackageManager and add them to a custom text-selection menu (how "Translate" reaches selection toolbars). | 2026-10-27 |
| E14 | https://developer.android.com/develop/ui/compose/sharing/send | Current official guidance for `ACTION_SEND`/Sharesheet (text, streams, MIME types, custom targets). | 2026-10-27 |
| E15 | https://en.wikipedia.org/wiki/Galaxy_AI | Feature inventory (Writing Assist, Note Assist, etc.) as user-facing Samsung app/system features — corroborates absence of developer API. | 2026-10-27 |
| E16 | Excluded as unreliable: shopfloorspicks.com / sitewisetools.com / techyorker.com / positioniseverything.net "Galaxy AI SDK" claims | SEO-generated pages asserting a partner-gated "Galaxy AI SDK" and "Galaxy AI Studio" — not corroborated by any Samsung-hosted source; not used as evidence. | 2026-10-27 |

**Testing status:** nothing in this document was validated on hardware. `SUPPORTED_AND_TESTED` is intentionally absent from the matrix. Before shipping, run a device-validation pass on the target tablet fleet for rows marked `PUBLIC_API_AVAILABLE_NOT_TESTED` (ML Kit GenAI device support in particular).