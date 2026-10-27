# Lexpira — Credential Management (Phase 1)

## What is stored

The only secret Lexpira stores is a user-supplied EVREN API key (BYOK). The user
creates the key in their own EVREN account and pastes it into Settings → AI.

## How it is stored

`KeystoreCredentialStore` (`core:security`):

1. The plaintext key exists only in memory inside `saveApiKey`/`readApiKey` and inside
   the `AIProviderCredentials.withApiKey { key -> … }` request-signing scope.
2. Encryption: AES-256-GCM via `AndroidKeystoreCipher`, key generated in the Android
   Keystore (`KeyGenParameterSpec`, `setRandomizedEncryptionRequired(true)`), i.e. the
   raw key material never leaves secure hardware (StrongBox/TEE where available).
3. On disk (a dedicated `DataStore` file `lexpira_credentials`): only
   `[version][12-byte IV][ciphertext]` blobs, Base64-encoded. No plaintext key is ever
   written — verified by a unit test that scans the file bytes.
4. If the Keystore is unavailable or fails, the operation returns
   `AppError.Security` and NOTHING is stored. There is deliberately no plaintext
   fallback.

## Guarantees and their enforcement points

| Rule | Enforcement |
|---|---|
| Never hardcode/commit a key | No key material in the repo or APK; `local.properties`/keystores gitignored; CI-able grep check in tests |
| Never log a key | `SafeLogger` redacts key-shaped patterns; request logging is absent by design |
| No backups | `android:allowBackup="false"` in the manifest — no Auto Backup or device-to-device transfer of any app data, including the credential DataStore |
| Removal | "Remove key" deletes the blob; `deleteAll()` clears the store (unit-tested) |
| No crash-report leakage | No crash SDK is integrated; error messages contain provider error codes, never headers |
| No agent exposure | The key is only ever typed in the running app UI; the app never displays the stored key back |

## Authentication scheme

Exactly one documented scheme per request: `X-API-Key: <key>` (both this and
`Authorization: Bearer` are documented as accepted by EVREN; the app never probes
alternatives with a real key, and never sends both).

## Threat model notes

- An attacker with the device unlocked and root/backup access sees only GCM blobs; the
  Keystore key is non-exportable and bound to the app.
- API-key misuse risk is on the EVREN account side; users should set per-key daily caps
  (EVREN supports this on its API-keys page) and rotate keys from the portal.
- Removing the app removes the Keystore key entry (uninstall clears app-scoped keys),
  so reinstallation requires re-entering the API key.