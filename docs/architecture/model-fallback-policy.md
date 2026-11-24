# Model Fallback Policy

## Policies (`AiFallbackPolicy`)

Users explicitly control cross-model and cross-provider fallback behavior in `AiSettingsScreen` (`UserPreferences.ai.fallbackPolicy`):

| Policy | Behavior |
|---|---|
| `DISABLED` (default) | Strictly uses only the resolved primary provider and model. Zero silent retries on other models or providers. |
| `SAME_PROVIDER_ONLY` | May try another compatible model on the same provider connection if the primary model fails transiently; never crosses to another provider. |
| `APPROVED_PROVIDERS_ONLY` | May fail over strictly to providers explicitly listed in `AiPreferences.approvedFallbackProviderIds`. Unapproved providers are never contacted. |
| `LOCAL_ONLY` | Restricts execution and fallback exclusively to local/LAN providers (`provider.isLocalProvider == true`). Cloud providers are strictly blocked. |

## Failure Handling & Observability

- Authentication errors (`AppError.Authentication`) and user cancellations (`AppError.Cancelled`) immediately abort fallback loops.
- Every fallback attempt is recorded in Room table `ai_usage_metrics` (`fallbackUsed = true`, `providerConnectionId`, `modelId`, `errorType`, `requestDurationMs`, `timeToFirstTokenMs`).
- Remote fallback providers still enforce consent rules: if a user has not approved sending data to a remote provider, fallback cannot bypass the consent gate.
