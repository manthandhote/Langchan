/**
 * Ephemeral token broker for the Gemini Live API (live-translate).
 *
 * The Gemini API key never leaves this Worker. Clients POST /token and get
 * back a short-lived, single-use ephemeral token they can use to open a
 * BidiGenerateContentConstrained WebSocket session directly against
 * generativelanguage.googleapis.com.
 *
 * The Live Translate API is in preview; Google has changed field names on
 * this endpoint before. If token minting starts failing, check the current
 * shape at https://ai.google.dev/gemini-api/docs/live-api/ephemeral-tokens
 * before assuming this code is wrong.
 */

export interface Env {
  GEMINI_API_KEY: string;
  RATE_LIMIT_KV: KVNamespace;
  GEMINI_MODEL: string;
  RATE_LIMIT_PER_HOUR: string;
}

const AUTH_TOKENS_URL = "https://generativelanguage.googleapis.com/v1beta/auth_tokens";
const TOKEN_TTL_MINUTES = 30;
const NEW_SESSION_WINDOW_MINUTES = 1;

function corsHeaders(): HeadersInit {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
  };
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...corsHeaders() },
  });
}

async function checkRateLimit(env: Env, ip: string): Promise<boolean> {
  const limit = parseInt(env.RATE_LIMIT_PER_HOUR || "30", 10);
  const bucket = Math.floor(Date.now() / 3_600_000); // hourly bucket
  const key = `rl:${ip}:${bucket}`;

  const current = await env.RATE_LIMIT_KV.get(key);
  const count = current ? parseInt(current, 10) : 0;

  if (count >= limit) {
    return false;
  }

  // Best-effort counter. KV writes are eventually consistent, so under
  // heavy concurrent load from a single IP this can slightly overshoot the
  // limit -- acceptable for an abuse guard, not a hard billing cap.
  await env.RATE_LIMIT_KV.put(key, String(count + 1), { expirationTtl: 3600 });
  return true;
}

async function mintEphemeralToken(env: Env): Promise<Response> {
  const now = Date.now();
  const expireTime = new Date(now + TOKEN_TTL_MINUTES * 60_000).toISOString();
  const newSessionExpireTime = new Date(
    now + NEW_SESSION_WINDOW_MINUTES * 60_000
  ).toISOString();

  const requestBody = {
    // Constrains the token to this model, one WebSocket session, and a
    // short mint-to-connect window. translationConfig is deliberately
    // omitted from liveConnectConstraints and lockAdditionalFields is left
    // empty, so the client's own `setup` message is free to choose
    // targetLanguageCode -- locking it here would make the in-app language
    // picker dead UI.
    config: {
      uses: 1,
      expireTime,
      newSessionExpireTime,
      liveConnectConstraints: {
        model: env.GEMINI_MODEL,
      },
      lockAdditionalFields: [],
    },
  };

  const upstream = await fetch(AUTH_TOKENS_URL, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": env.GEMINI_API_KEY,
    },
    body: JSON.stringify(requestBody),
  });

  if (!upstream.ok) {
    const errText = await upstream.text();
    console.error("auth_tokens.create failed", upstream.status, errText);
    return json({ error: "token_mint_failed", status: upstream.status }, 502);
  }

  const data = (await upstream.json()) as { name?: string };
  if (!data.name) {
    console.error("auth_tokens.create returned no token name", data);
    return json({ error: "token_mint_failed_no_name" }, 502);
  }

  return json({ token: data.name, expiresAt: expireTime });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: corsHeaders() });
    }

    if (url.pathname !== "/token") {
      return json({ error: "not_found" }, 404);
    }

    if (request.method !== "POST") {
      return json({ error: "method_not_allowed" }, 405);
    }

    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    const allowed = await checkRateLimit(env, ip);
    if (!allowed) {
      return json({ error: "rate_limited" }, 429);
    }

    try {
      return await mintEphemeralToken(env);
    } catch (err) {
      console.error("token mint error", err);
      return json({ error: "internal_error" }, 500);
    }
  },
};
