# Real-Time Speech Translation

Two components:

- `worker/` — Cloudflare Worker that mints ephemeral Gemini Live API tokens so the API key never ships in the app. See `worker/README.md`.
- `android/` — Kotlin/Compose app (`com.rt.livetranslate`, minSdk 26) that talks to the Gemini Live API (`gemini-3.5-live-translate-preview`) over a raw OkHttp WebSocket for near-real-time speech-to-speech translation.

## Important: this was built without live access to the Gemini docs

Network egress to `ai.google.dev` was blocked by this environment's org
policy for the entire session (confirmed domain-wide, not a transient
failure). The wire protocol implemented here — WebSocket setup message
shape, `translationConfig`/`echoTargetLanguage` fields, ephemeral token
minting body, the `v1beta` `BidiGenerateContentConstrained` endpoint and
`access_token` query param — was reconstructed from Google's own public
example repos (`google-gemini/gemini-live-api-examples`,
`google-gemini/gemini-skills`) and web search results, **not** fetched from
the authoritative docs pages named in the task. Before shipping, someone
with docs access should diff this against:

- https://ai.google.dev/gemini-api/docs/live-api/live-translate
- https://ai.google.dev/gemini-api/docs/live-api/ephemeral-tokens
- https://ai.google.dev/gemini-api/docs/live-api/session-management

Places most likely to have drifted, flagged inline in code comments too:

- `worker/src/index.ts` — the `v1beta` vs `v1alpha` question on `auth_tokens`, and the exact accepted shape of `liveConnectConstraints` / `lockAdditionalFields`.
- `android/.../network/GeminiLiveClient.kt` — the `v1beta` WebSocket host string.
- `android/.../core/Languages.kt` — the supported-language list is a curated approximation, not scraped from the docs.

## Build phases (per the original spec)

1. **Worker + token flow** — `cd worker && npm install && npm run dev`, then `curl -X POST http://localhost:8787/token`. Confirm a token comes back and it opens a Live API socket (see `worker/README.md`).
2. **Audio capture only** — `AudioCapture` (16kHz/mono/PCM16, 100ms chunks) is isolated in `android/.../audio/AudioCapture.kt`; wire it to a file sink to sanity-check the format before touching the network.
3. **WebSocket round-trip** — `GeminiLiveClient` + `TokenClient` connect and log transcripts; playback isn't required to validate this stage.
4. **Playback** — `AudioPlayback` (24kHz/mono/PCM16, ~250ms jitter buffer). This is the milestone where headphone mode is actually usable end-to-end.
5. **Speaker mode + echo handling** — `EchoCancellationManager` (AEC/NS/AGC) + the half-duplex gate in `TranslationEngine`, route switching in `AudioRouteManager`.
6. **UI, foreground service, reconnect** — `MainScreen` + `TranslationForegroundService` + exponential-backoff reconnect in `TranslationEngine`.

All six are implemented in this commit rather than gated turn-by-turn, since the full spec was provided upfront — but the split above is exactly where to put breakpoints when verifying on a real device.

## What was not build-verified

No Android SDK is available in the environment this was built in (no
`ANDROID_HOME`, no `sdkmanager`), so `./gradlew assembleDebug` has **not**
been run. The Kotlin was written and reviewed carefully, but treat the
first local build as the real first compile — open in Android Studio and
resolve whatever the compiler flags before testing on a device.

## Config before running

- `worker`: `wrangler secret put GEMINI_API_KEY`, create and bind the `RATE_LIMIT_KV` namespace.
- `android`: pass your deployed Worker URL via `-PtokenBrokerUrl=https://your-worker.workers.dev` (see `app/build.gradle.kts`), or edit the default there directly.
