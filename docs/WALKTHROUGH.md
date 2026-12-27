# Evaluation walkthrough

1. Start from README; configure a real LLM key before showing model features. The demo otherwise uses deterministic factual fallbacks.
2. Open the browser at :3000 and a second tab. Watch the same delivery appear in both without refresh. Confirm extra deliveries do not advance the legal ball count.
3. Open DevTools Network → WS → /ws. Show type=ball, seq increasing. Disable the network for 10 seconds, enable it, observe reconnect; show missing sequences in order. For direct replay GET /api/matches/demo/balls?since=<last>.
4. Register as fan. Predict next over. Try submitting twice via API (409). Once that over starts, stale prediction gets 409. After completion points appear on the live leaderboard. Tick interval gives time to predict upcoming over while current is in progress.
5. In fan chat send a respectful message in one tab; observe in second. Submit an abusive request (422), then exceed five attempts in ten seconds (429).
6. Ask top scorer, current run rate, target and career stats; show calculated answer vs refusal. Explain model sees bounded alternatives/intent labels and cannot invent the numerical answer.
7. Log in using the configured admin credentials and simulate a delivery. Show fan receives 403 calling the same API directly.
8. Watch the innings end. Three highlights appear; the chase target is first innings total+1. Sequence continues through chase and new match cycles.
9. Test mobile viewport and offline PWA: load production site once, then go offline and refresh; previously cached match scorecard is available. Voice input requires browser support/permission. Wicket alerts require Notification permission and running app.
10. Run `node scripts/load-test.mjs http://localhost:3000 50 5`. Run against the two-instance Compose setup too.

## Three likely interview questions

**How do you get missed balls?** Register the socket before reading durable events, buffer concurrent live deliveries, replay seq > last received, drain in order and deduplicate. If a gap appears after a Redis delivery, repair using PostgreSQL. Client stores the last received seq.

**How do you prevent invented stats?** Deterministic aggregation of the stored balls/state; model classifier picks a whitelisted intent only. Server renders facts and refuses unsupported intents. Commentary selects from verified outcome-specific wordings. The slow model never blocks a ball.

**What breaks first at 100k fans?** Network egress, connection memory/file descriptors and reconnect storms, rather than a single indexed database insert every 2.5 seconds. Partition fan-out across WebSocket gateways, publish once to a broker, bound queues and replay, cache aggregated stats and use a single elected simulator per match. Measure latency under real load rather than assuming the 50-client test generalizes.

## Deployment

Use a long-running VM/container host that supports WebSocket upgrades and does not sleep. Deploy nginx frontend, API, PostgreSQL (managed or Docker volume) and optional Redis. Set strong secrets and exact HTTPS frontend origins; proxy /api and /ws to the API; enable TLS and a health probe. A free hosting service that suspends inactive containers is not a true always-live environment. Never commit .env or expose provider keys. Deploy and validate the public URL with the included load script before sharing it.
