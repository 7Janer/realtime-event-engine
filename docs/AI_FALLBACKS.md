# LLM provider fallback chain

The new LlmRouter is configured using environment variables. The default suggested priority is Groq → Gemini → OpenRouter, but set LLM_PROVIDERS to whichever sequence you prefer. Optional custom uses LLM_API_KEY, LLM_BASE_URL and LLM_MODEL. Every provider has separate credentials and model selection. Blank credentials are skipped and never logged.

## Local Docker Compose
1. Copy .env.example to .env (or run scripts/setup.ps1 if no .env exists). If upgrading, keep existing .env and add the new variables without replacing JWT_SECRET or DB_PASSWORD.
2. Add GROQ_API_KEY, GEMINI_API_KEY and OPENROUTER_API_KEY. Set models available to your accounts. Keys stay server-side; never commit .env.
3. Run docker compose up -d --build --force-recreate backend frontend. If using the scale configuration, recreate backend, backend-replica and frontend using both Compose files; restarting nginx refreshes upstream container addresses.
4. Check docker compose logs -f backend. Startup reports the usable provider sequence. Simulate a temporary provider failure by setting a deliberately invalid test key for the primary, then recreating the backend. The warning log identifies the failed provider, and fallback should serve the request. Restore the real key afterwards.

## Fault handling
- Provider 429/4xx/5xx, network timeout and malformed body trigger failover; provider cools down (default 30 seconds) after transport/status/parse failures. Numeric Retry-After extends cooldown up to 10 minutes. Invalid but syntactically readable output falls through to the next provider without treating the endpoint as down.
- Per-attempt timeout defaults to 3.5 seconds. Total attempt budget is 9 seconds per classification or selection. A response is accepted only when it is an exact allowed option.
- Commentary remains async; the server commits and broadcasts factual fallback lines before calling an LLM.
- For known questions, deterministic calculations answer from persisted data without wasting a model call. A model classifies unfamiliar phrasing to a fixed intent whitelist. No generated statistics are trusted.
- Chat uses the local abuse filter first. If configured model providers all fail, the message is rejected. A valid BLOCK stops failover immediately. Without any configured model, local-only moderation remains a demo fallback.
- Provider cooldown is per backend process, not shared across replica instances; at production scale a distributed rate limiter and metrics would be useful.

## Provider variables
| Variable | Purpose |
|---|---|
| LLM_PROVIDERS | Comma-separated groq, gemini, openrouter, custom |
| GROQ_API_KEY / GROQ_MODEL / GROQ_BASE_URL | Groq settings |
| GEMINI_API_KEY / GEMINI_MODEL / GEMINI_BASE_URL | Gemini settings |
| OPENROUTER_API_KEY / OPENROUTER_MODEL / OPENROUTER_BASE_URL | OpenRouter settings |
| LLM_API_KEY / LLM_MODEL / LLM_BASE_URL | Legacy/custom endpoint |
| LLM_TIMEOUT_MS | Individual request timeout |
| LLM_TOTAL_TIMEOUT_MS | Total chain deadline |
| LLM_COOLDOWN_MS | Provider cooldown |

OpenRouter's openrouter/free routes among free eligible models; limits may apply. Gemini and Groq availability and quotas depend on your account. No provider keys are included.

## Verification
The mock-provider tests passed: HTTP 429 failover, skipped unconfigured providers, cooldown, invalid output fallover, terminal BLOCK, and fail-closed behavior. The existing single-provider adapter test also passed. Real provider credentials and account quotas were not exercised.

The Spring Boot chat and grounded Q&A HTTP integration test also passed with the new router wired into the application context.
