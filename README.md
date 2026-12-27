# Krikbuzz Live

**A mobile-first, always-live cricket match centre.** Spring Boot + React + Tailwind CSS, PostgreSQL, native WebSockets, JWT, an OpenAI-compatible LLM adapter, and optional Redis Pub/Sub.

The demo simulates fictional Bengaluru Blazers and Mumbai Mavericks matches, five overs per innings, a ball every 2.5 seconds, forever. It is intentionally a short-format simulation rather than a real-world cricket data integration. The match ID remains `demo`; its sequence number never resets, including across match cycles, innings and service restarts.

## Quick start (Windows PowerShell / Docker Desktop)

Requirements: Docker Desktop with Compose v2 and an internet connection for the initial build.

```powershell
powershell -ExecutionPolicy Bypass -File scripts/setup.ps1
# Edit .env to add provider credentials and optional admin credentials.
notepad .env
docker compose up --build -d
docker compose ps
docker compose logs -f backend
```

Open **http://localhost:3000**. The first Docker build may take several minutes. The simulator starts automatically. Sign up as a fan; score, commentary and leaderboard are publicly readable. Predictions, chat and Ask require sign-in.

To seed an admin, set both `ADMIN_EMAIL` and `ADMIN_PASSWORD` in `.env` before deploying. Password must be at least 12 characters. Account creation never accepts a client-supplied admin role. There are no default admin credentials.

Stop with `docker compose down`. Data remains in the PostgreSQL volume. Only use `docker compose down -v` for an intentional destructive reset.

### Configure real AI

A working demo does not depend on an external provider: every ball has an immediate factual template; known match questions have deterministic answers and local abuse filtering protects chat. For **actual LLM commentary selection, semantic intent classification and model moderation**, set a valid OpenAI-compatible provider in `.env`, e.g.

| Provider | LLM_BASE_URL | LLM_MODEL |
|---|---|---|
| Groq | https://api.groq.com/openai/v1 | llama-3.3-70b-versatile |
| Gemini (OpenAI compatibility) | https://generativelanguage.googleapis.com/v1beta/openai | gemini-2.5-flash-lite |
| OpenRouter | https://openrouter.ai/api/v1 | choose an available model from your account |

Model availability and account quotas can change. Set `LLM_API_KEY` to your provider key privately, never in source or the frontend. Recreate backend after changing env: `docker compose up -d --force-recreate backend`. At 2.5 seconds per ball, API usage may be substantial. Model downtime does not prevent match updates; configured moderation fails closed (422) if the provider is unavailable or gives an ambiguous decision. Local-only moderation is a limited demonstration, not a production safety guarantee.

### Two-instance WebSocket mode (G1)

```powershell
docker compose -f compose.yml -f compose.scale.yml up --build -d
node scripts/load-test.mjs http://localhost:3000 50 5
```

The first backend generates balls; the second has its scheduler disabled. Both use the same database and signing key. Redis publishes committed events to both; nginx uses least-connections routing. This topology is supplied for deployment validation; it is not a multi-primary simulator. Do not set `SIMULATOR_ENABLED=true` on the replica.

### Developer run

Use Java 17+, Maven 3.9+, Node 22+, PostgreSQL 16. Configure `DATABASE_URL` as a JDBC URL, `DB_USER`, `DB_PASSWORD`, and `JWT_SECRET` in your shell. Launch:

```powershell
cd backend
mvn spring-boot:run
# in another terminal
cd frontend
npm ci
npm run dev
```

Open http://localhost:5173. The development proxy forwards API and WebSocket requests. To build the frontend use `npm run build`.

## Architecture

```mermaid
flowchart LR
  Fan[React / PWA] -->|REST and WS| Proxy[nginx]
  Proxy --> Backend[Spring Boot API + WS hub]
  Proxy -. scale mode .-> Replica[Spring Boot replica]
  Sim[Single simulator / every 2.5 s] --> Backend
  Backend -->|commit before broadcast| PG[(PostgreSQL)]
  Replica --> PG
  Backend <-->|Pub/Sub optional| Redis[(Redis)]
  Replica <-->|Pub/Sub optional| Redis
  Backend -->|bounded async commentary| AI[LLM adapter]
  Replica -->|ask / moderation| AI
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for data model, reconnection, lock ordering, AI grounding and scale analysis. See [docs/API.md](docs/API.md) for exact payloads and [docs/WALKTHROUGH.md](docs/WALKTHROUGH.md) for evaluation steps.

## Verify

```powershell
cd backend
mvn test
cd ../frontend
npm ci
npm test
npm run build
cd ..
node scripts/load-test.mjs http://localhost:3000 50 5
```

Backend unit tests cover extras, free hits, legal balls, run rate, chase and bucket scoring. Integration tests use H2 in PostgreSQL compatibility mode and a real embedded HTTP/WebSocket server. The load script targets a running deployment with 50 fans and checks sequential replay and delivery spread. Its timestamp-to-arrival metric requires synchronized clocks. Test against actual PostgreSQL/Redis using Compose before submitting a hosted link.

## Features

- JWT and BCrypt, server roles, idempotent admin seeding, validated inputs.
- Persisted balls, globally increasing match sequence, latest scorecard and exact missed-ball REST/WS replay.
- Predictions unique per fan/match cycle/innings/over; atomic locking and settlement.
- Public fan chat history, authenticated chat POST, persistent sliding-window rate limit and moderation.
- Grounded commentary, stored-stat Q&A, three factual innings highlights.
- Mobile-first interface, accessible controls, reconnect/error/loading states, offline scorecard PWA, optional browser voice input and **local** wicket alerts (not web push while the app is closed).
- Optional second WebSocket replica with Redis Pub/Sub.
- CI workflow, contract and unit tests, load-test script, Dockerfiles.

## Production boundaries

This is a deployable assignment reference, not a certified high-scale production service. Configure TLS, external secrets, authentication/ask abuse throttling, monitoring, database backups, persistent Redis or a transactional outbox for guaranteed event delivery, and load-balancer timeouts. Redis Pub/Sub is ephemeral; balls are durable and sequence replay repairs gaps after a subsequent event or reconnect. Chat/leaderboard REST refresh on reconnect. A highly delayed provider uses fallback commentary; model-generated text is deliberately bounded to verified alternatives. The cricket model omits detailed dismissal types, DLS, reviews, rain, super overs and other real-world edge rules; innings-ending partial overs are void for prediction scoring. See architecture notes for more.
