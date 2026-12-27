# Verification record

The backend and frontend were compiled in a Linux workspace on 27 December 2026. Backend tests used Java 21 with Java 17 source/target flags because the workspace's installed runtime lacked the full JDK release-symbol archive; the Dockerfile and CI use a full Java 17 JDK. The application was exercised with both H2 (test profile) and PostgreSQL 16.6.

## Completed runtime checks

- Frontend: 2 Node tests passed for ordered/deduplicated ball and chat merges; Vite production build passed.
- Backend: 9 automated tests passed, including the strict mock-provider moderation adapter test. Integration suite: real HTTP server, auth and role enforcement, duplicate/concurrent predictions, prediction locking and points, chat moderation/rate limits, deterministic grounded Q&A, ordered replay and 50 WebSocket clients.
- Cricket rule unit tests: legal balls/extras, simplified free hit, run rate, innings completion, match chase and prediction buckets.
- Headless Chromium: rendered desktop match centre against a running backend, registered a fan, submitted a prediction, posted chat, and asked the top scorer question. The answer contained the actual stored match statistics. A separate mobile viewport test confirmed 390px viewport = 390px document width; no horizontal overflow, and the mobile layout was visually inspected. A browser offline reload loaded the independent cached scorecard HTML and preserved the last saved score (7/0) without any network connectivity.
- PostgreSQL 16.6: Flyway migration applied successfully; continuously running simulator load test; stored seq was 24 before backend shutdown and 24 immediately after restart. New deliveries continued with the same database.
- The optional Redis replica and full Docker Compose deployment are provided but were not run in this workspace (Docker/Redis executables unavailable). Verify on Docker Desktop using the supplied compose files before submitting a hosted URL.
- No real external LLM credential was supplied. Offline fallback and constrained adapter behavior are covered; provider availability, quota and live model quality must be verified with your own API key.

## Local 50-client test: PostgreSQL 16.6

All 50 WebSocket clients received every measured delivery in order.

| Ball sequence | First-to-last client | Timestamp-to-last client |
|---|---:|---:|
| 17 | 8 ms | 86 ms |
| 18 | 32 ms | 48 ms |
| 19 | 25 ms | 37 ms |
| 20 | 25 ms | 42 ms |
| 21 | 22 ms | 49 ms |

After deliberately disconnecting a client, it received three missed deliveries in order after reconnecting. No gaps or duplicates were detected. A separate run using H2 also passed (maximum observed timestamp-to-last 477 ms). These are **local measurements with synchronized clocks**, not a production SLA or a guarantee across Internet connections.

Reproduce: `node scripts/load-test.mjs http://localhost:3000 50 5` (or replace URL with the deployed site). Run `mvn test` and `npm test` for automated suites.
