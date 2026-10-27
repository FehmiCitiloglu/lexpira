# Lexpira — AI Data Privacy (Phase 1)

## Baseline

Reading is fully local. Importing, rendering, text selection, search, appearance
processing, S Pen input and the hover-to-word preview make no network requests and
function offline. Remote AI is opt-in, per-action, and user-controlled.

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

No automatic cloud fallback exists anywhere: when offline-only is selected, nothing
leaves the device.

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
hover preview card states "Local preview — no network request".

## Provider-side notes

EVREN processes requests under its own terms (must be explicitly accepted in-app).
Costs/quotas are provider-controlled; the app surfaces rate-limit and quota states and
never attempts to bypass them.