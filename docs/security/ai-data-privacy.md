# Lexpira — AI and Language Tool Privacy

## Baseline

Reading is fully local. Importing, rendering, text selection, search, appearance
processing, S Pen input and dictionary pack lookups function offline. Remote AI is
opt-in, per-action, and user-controlled. Optional Google language tools are separately
opted in and have the SDK diagnostic behavior described below.

## Optional Google language tools (Phase 4)

Approved product decision, 2026-11-14: permit ML Kit only with explicit information
and an application-level user opt-in. The default is **disabled**. The automatic
`MlKitInitProvider` is removed from the merged manifest; clients initialize manually
only when an enabled ML Kit operation is invoked. Plain reading, dictionary packs,
Android offline speech and flashcards do not require this opt-in.

The Vocabulary screen explains that ML Kit processes OCR images, language detection
and translation text on-device. Google states that input/output content is not sent
to Google by these APIs, but that the SDK sends usage/performance metrics and may
contact Google for updates. The dialog links to [Google's privacy documentation](https://developers.google.com/ml-kit/terms#privacy).
Disabling tools blocks new operations; diagnostics from an already initialized SDK
may continue independently. This control does not claim to disable Google's internal
diagnostic transport. Google's [Android data disclosure guide](https://developers.google.com/ml-kit/android-data-disclosure)
must be reflected in the Phase 5 Play Data Safety declaration.

Translation model downloads are explicit, default to Wi-Fi only, and can be deleted.
English is the built-in pivot; Turkish is the downloadable model. A bounded private
cache holds up to 48 translation/OCR records and has an explicit clear action.
Speech selects only Android TTS voices marked as not requiring network access.

On-device translations are identified as machine-generated and carry the official
Google Translate attribution badge. See [ML Kit translation guidelines](https://developers.google.com/ml-kit/language/translation/translation-terms).

## Optional AICore summaries (Phase 5)

The public ML Kit GenAI summarization API uses the same default-off Google tools
consent and centralized manual SDK initialization. Every summary starts with a
local-processing/model-download preview. Lexpira currently configures English
articles and three-bullet output; selected input is limited to 401–12,000 characters,
with additional SDK token/content limits enforced by AICore. Runtime feature status
determines support; device names do not imply compatibility. No cloud fallback is
used. Results are labeled AI-generated and are only saved when the user chooses
to create a research note with Google AICore / Gemini Nano provenance.

The SDK/model terms remain applicable; see the official [summary API guide](https://developers.google.com/ml-kit/genai/summarization/android)
and [GenAI terms](https://developers.google.com/ml-kit/genai/terms). Model download,
device capability and real inference require acceptance testing on supported hardware.

The bundled policy in `app/src/main/assets/legal/privacy.txt` also documents scoped
PDF sharing, local deletion, optional SDK diagnostics and EVREN BYOK charges. Backup
and transfer exclusions protect app storage; the publisher must still supply a real
developer contact and public policy URL before distribution.

## Structured EVREN translations (Phase 4)

The dictionary's AI translation action always displays its bounded JSON payload for
confirmation. It sends at most 300 word characters, 1200 sentence characters (omitted
when selected-text-only is enabled), source/target language and up to 12 supplied
dictionary sense ids/glosses (240 chars per gloss). Document ids, filenames and whole
PDFs are not included. Returned JSON is validated against the supplied sense ids and
certainty labels; malformed output is rejected. Results remain labeled as AI
interpretations, separate from published dictionary facts, and are cached only with
remembered consent using document-scoped keys.

## What may be transmitted (and when)

Only when the user explicitly triggers "Explain" on a selection AND cloud processing is
enabled AND consent is given (per request, or remembered and revocable):

- the selected word/phrase (capped at 300 chars),
- the containing sentence (capped at 600 chars) — only if "Send selected text only" is
  OFF,
- the target response language and domain hint (optional user settings),
- request metadata limited to the feature name.

Never transmitted automatically: whole PDFs, other pages, file names, document
metadata, reading history, or unrelated text. Before sending, the consent preview shows
the exact payload; test-asserted (`context minimization sends only the word and one
sentence`).

## User controls (Settings → AI)

| Control | Effect |
|---|---|
| Cloud processing ON/OFF | OFF blocks every remote call with a typed error |
| Send selected text only | Drops the sentence from the payload |
| Show data preview before sending | Per-request payload preview dialog |
| Remember consent | Skips the preview; revoking it also clears the AI cache |
| Clear AI cache | Deletes all cached answers |
| Provider = Disabled | Full no-AI mode |

No automatic cloud inference fallback exists. Disabled cloud processing blocks
remote inference; optional ML Kit diagnostics are controlled separately as above.

## Optional web-grounded lexical lookup (`HttpWebLexicalLookupClient`)

Web-grounded lexical lookup is **OFF by default** (`webSearchForTranslation = false`).
Only when the user explicitly triggers the web lookup action or opts into web-grounded
translation in AI Settings does `HttpWebLexicalLookupClient` send HTTPS GET requests to
public lexical/reference endpoints:

- Wiktionary REST API (`en.wiktionary.org` / language-scoped Wiktionary)
- Free Dictionary API (`api.dictionaryapi.dev`)
- Wikipedia REST summary API (`en.wikipedia.org` / language-scoped Wikipedia)

Only the trimmed selected word/headword (and language code) is included in the lookup URL;
no whole PDFs, file names, surrounding sentences, or AI API credentials are transmitted.
Returned snippets are treated as untrusted text, capped in length, and displayed with
clickable source attribution chips.

## Local AI cache

Cached answers are keyed by SHA-256 `requestHash` (+ `contextHash`) and scoped per
document. Stored provenance per entry: `provider`, `model`, `requestHash`,
`contextHash`, `createdAt`, `response`, `responseLanguage`. Hashes are computed over
the request shape, so provenance alone does not reveal prompt text.

Retention policy: cache writes happen only while "Remember consent" is enabled; the
user can clear the cache at any time, per feature or per document (deleting a document
cascades). Cached responses contain the model's explanation of a selected word — treat
as private content and clear it when done with shared devices.

## Usage metadata

Per request: provider, model, status, duration, token counts and a timestamp. No
prompt or response text is stored in usage records (test-asserted).

## Logging

`SafeLogger` redacts key-shaped and header-shaped strings from every message. Prompt
content is not logged at all.

## Visible remote-processing indication

The explanation card shows provider + model (and "cached" when applicable); the consent
preview names EVREN explicitly and states that no other pages are transmitted. The
hover preview card states "On-device lookup · no cloud AI".

## Provider-side notes

EVREN processes requests under its own terms (must be explicitly accepted in-app).
Costs/quotas are provider-controlled; the app surfaces rate-limit and quota states and
never attempts to bypass them.
