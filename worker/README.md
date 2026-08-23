# live-translate-token-broker

Cloudflare Worker that mints short-lived Gemini Live API ephemeral tokens so
the `GEMINI_API_KEY` never ships inside the Android APK.

## Setup

```bash
npm install
wrangler kv namespace create RATE_LIMIT_KV
# paste the returned id into wrangler.toml -> kv_namespaces[0].id
wrangler secret put GEMINI_API_KEY
```

## Run locally

```bash
npm run dev
```

## Deploy

```bash
npm run deploy
```

## Verify (Phase 1 of the build)

```bash
curl -sS -X POST https://<your-worker>.workers.dev/token | jq
```

Expected:

```json
{ "token": "auth_tokens/...", "expiresAt": "2026-08-23T..." }
```

Then confirm the token actually opens a Live API socket, e.g. with a quick
`wscat` / Python check against:

```
wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained?access_token=<token>
```

sending a `setup` message as the first frame (see the Android
`GeminiLiveClient` for the exact JSON shape). A `setupComplete` message back
confirms the token and model are valid.

## Notes / things to re-verify against current docs

This API is in **preview** and Google has changed field names on it before.
Before relying on this in production, re-check against
https://ai.google.dev/gemini-api/docs/live-api/ephemeral-tokens :

- The REST endpoint used here is `v1beta/auth_tokens` per the task spec.
  Some official Python SDK examples mint tokens with
  `http_options={"api_version": "v1alpha"}` instead — if `v1beta` starts
  rejecting the request, try switching this Worker (and the Android
  WebSocket URL's `v1beta` segment) to `v1alpha`.
- `liveConnectConstraints` + `lockAdditionalFields` are documented as the
  mechanism to lock/unlock session parameters server-side, but the exact
  field paths accepted by `lockAdditionalFields` were not confirmed against
  the live doc page (network access to `ai.google.dev` was blocked in the
  environment this was built in). The current config intentionally leaves
  `lockAdditionalFields: []` and omits `translationConfig` from
  `liveConnectConstraints`, so the client's `setup` message stays free to
  set `targetLanguageCode`. If token minting 400s, this is the first place
  to check.

## Rate limiting

`RATE_LIMIT_KV` tracks `rl:<ip>:<hour-bucket>` counters (TTL 1h) and caps
each IP to `RATE_LIMIT_PER_HOUR` (default 30) token mints per hour. This is
a best-effort abuse guard, not a hard billing cap — Workers KV is eventually
consistent, so a burst from one IP can briefly overshoot the limit.
