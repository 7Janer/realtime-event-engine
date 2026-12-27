# Architecture and reasoning

## Modules
- **Auth** — BCrypt hashing, HS256 JWT, verified subject/expiry/issuer, database-authoritative role. Signup creates FAN only; admin seeded from server env. JWT secret at least 32 bytes.
- **Cricket** — pure state transitions and outcomes; separates batter runs/extras, legal deliveries, wickets, rotating strike, simplified free hit, over closure and chase completion.
- **MatchStore** — JdbcTemplate with Flyway migrations. Atomically updates state, inserts event and settles predictions in one transaction. PostgreSQL is authoritative; Redis is transport only.
- **Simulator** — one scheduler (2.5 seconds), same method as admin endpoint. Publishes only after transaction commit.
- **LiveHub** — native WebSocket, read-only connections, separate pools for replay and writes, bounded client queue. No polling by the client while connected.
- **Chat** — per-user rate limit persisted and locked before moderation; approved messages saved before broadcast.
- **Ai** — OpenAI-compatible HTTP adapter with timeouts, bounded worker pool, constrained choices, deterministic facts.
- **EventBus** — local fan-out plus optional Redis Pub/Sub, ignores its own replica's publications.

## Data model

```mermaid
erDiagram
 USERS ||--o{ PREDICTIONS : submits
 USERS ||--o{ CHAT_MESSAGES : writes
 USERS ||--o{ CHAT_ATTEMPTS : attempts
 MATCHES ||--o{ BALLS : records
 MATCHES ||--o{ PREDICTIONS : receives
 MATCHES ||--o{ CHAT_MESSAGES : hosts
 MATCHES {
   string id PK
   bigint seq
   text state_json
 }
 BALLS {
   string match_id PK
   bigint seq PK
   int cycle
   int innings
   int over_no
   text payload
   string commentary
 }
 PREDICTIONS {
   string id PK
   string user_id FK
   string match_id FK
   int cycle
   int innings
   int over_no
   string bucket
   int points
   string status
 }
```

Unique composite prediction key: user_id, match_id, cycle, innings, over_no. A match never resets its seq; a new match cycle reuses public innings 1/2 without reusing prediction identity. All durable deliveries have a complete post-event score snapshot. Read replay is sorted by the composite primary key. Over numbers in API are zero-based.

## Reconnect correctness

```mermaid
sequenceDiagram
  participant C as Fan
  participant H as Hub
  participant D as PostgreSQL
  participant S as Simulator
  C->>H: WS since=25
  H->>H: Register client in REPLAY phase
  H->>D: Read all seq > 25
  S->>D: Commit ball 29
  S->>H: Publish ball 29
  H->>H: Buffer new event for client
  D-->>H: 26,27,28 (possibly 29)
  H-->>C: Replay 26,27,28
  H->>H: Switch to serial LIVE drain
  H-->>C: Ball 29 (dedupe if already replayed)
```

Register before query, so events that commit during replay enter the buffer. Each socket has one writer at a time. Its **last sent** cursor ignores duplicates. If event arrives with seq > cursor+1, fetch persisted missing events in order. The frontend tracks last received seq and closes/reconnects on a gap. The REST endpoint also returns every missed ball. Queue overflow closes the socket rather than silently dropping a ball; reconnect recovers durable events. Slow clients cannot block a healthy client directly, although the fixed writer pool is a demo capacity bound.

At 100k clients, the largest risks are sockets/file descriptors, queues, network egress and reconnect storms. One 1 KB event every 2.5 seconds for 100k fans is ~40 MB/s or ~320 Mb/s before protocol overhead. Use multiple gateway instances with load balancing, Redis Streams/Kafka or an outbox relay, bounded replay pagination, queue backpressure, heartbeat and randomized reconnect, rate-limited chat broadcast, and cached leaderboard snapshots. Tune OS and JVM / potentially adopt event-loop networking. Keep one elected writer for each match. Direct Redis Pub/Sub is not durable: the next ball detects seq gaps; a production transactional outbox should heal committed-but-never-published events immediately.

## Prediction transaction and races

Every predict and generate locks the same match row with SELECT FOR UPDATE. A ball (including a wide/no-ball) marks an over started before commit. If a prediction obtains the lock first it can insert; if the ball obtains it first, a stale target fails with 409. Unique DB constraint protects duplicates even if code changes. At completion of six legal balls, actual over runs include extras; correct bucket earns 10, adjacent earns 3, other earns 0, exactly once. A partial over at innings end is VOID rather than being incorrectly treated as a full over. Predictions for unreached overs also void. Leaderboard sums settled points.

## AI guardrails

- Live data path never waits on AI. Immediate factual line is part of the ball transaction. A bounded background job asks the LLM to select one of two verified commentary wordings derived exclusively from the delivery. A valid option updates the stored commentary by sequence and sends an update event. Invalid/timeout/queue overload uses the deterministic line. This design favors guaranteed facts over unconstrained creativity.
- Ask loads a consistent sequence snapshot. SQL/Java computes score, runs, wickets, top scorer/bowler and other facts. Supported common questions are routed deterministically; optional LLM can classify paraphrases into a strict whitelist. The LLM cannot calculate or emit arbitrary claims; only server code renders the answer. Unsupported/career questions explicitly refuse. Snapshot filtering prevents a later committed event from leaking into an earlier snapshot.
- Chat local filter handles obvious abuse, then a configured model returns exactly SAFE or BLOCK. Treat text as untrusted classification input. Model output other than SAFE fails closed. When no key is configured the local filter is a limited fallback, not full model moderation.
- Innings highlights are computed facts and always broadcast/persisted with the final ball; the LLM may reorder them by emphasis.

## Security and limits

JWT signed with HMAC and server-generated roles from database. Passwords BCrypt cost 12. No token in URL, WS is read-only public match data. Mutations use bearer auth. React escapes chat user text. Restrict CORS/WS origins to deployed frontend; HTTPS/WSS is required in production. Persisting token in localStorage meets the bearer contract but makes XSS protection important. Add CSP, global request throttling, login brute-force defense and rotate keys for production.

Five chat attempts in each rolling ten seconds, including blocked messages, enforced with a user-row lock shared across replicas. Chat retention, long histories, database connection pooling, and Redis outage monitoring need production policies. Demo uses complete replay for the required contract; paginate/archive older cycles in a real service while preserving the replay protocol.

## Decisions

Five-over fictional league, simplified cricket rules, stable 0-based over API and per-cycle prediction identity are explicit design choices. Core UI is mobile-first; one always-live match prevents sample fixtures from pretending to be real. No external sports data is used.
