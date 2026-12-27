# API contract

Base URL: http://localhost:3000 (nginx forwards REST + native WS). Content-Type JSON. Authenticated endpoints accept `Authorization: Bearer <token>`. Example endpoints use the permanent match ID `demo`.

| Method | Path | Auth | Successful response |
|---|---|---|---|
| GET | /api/health | public | 200 {"status":"ok"} |
| POST | /api/auth/signup | public | 201 {"token":"…","user":{"id":"…","name":"Fan","email":"…","role":"FAN"}} |
| POST | /api/auth/login | public | 200 same auth envelope |
| GET | /api/matches | public | 200 array of match snapshots |
| GET | /api/matches/demo | public | 200 match snapshot |
| GET | /api/matches/demo/balls?since=23 | public | 200 {"balls":[…]} ordered seq > 23 |
| WS | /ws?matchId=demo&since=23 | public read-only | replay + JSON events |
| POST | /api/matches/demo/predictions | fan/admin | 201 prediction |
| GET | /api/matches/demo/predictions/me | fan/admin | {"predictions":[…]} |
| GET | /api/matches/demo/leaderboard | public | {"leaderboard":[…]} |
| GET | /api/matches/demo/chat | public | {"messages":[…]} latest 100 |
| POST | /api/matches/demo/chat | fan/admin | 201 message |
| POST | /api/matches/demo/ask | fan/admin | 200 {"answer":"…"} |
| POST | /api/matches/demo/simulate | admin | 200 newly committed ball |

### Request bodies

```json
{"email":"fan@example.com","password":"StrongPassword123","name":"Fan"}
```
Login: email + password only.

Prediction: innings are 1 or 2; over is **zero-based** (first over = 0, UI labels first over = 1). The current acceptable prediction tuple is exposed in `score.nextPrediction`; optional `cycle` adds stale-client protection. No direct points mutation.

```json
{"innings":1,"over":1,"bucket":"6-10","cycle":1}
```

Chat: `{"text":"Go Blazers!"}`. Ask: `{"question":"Who is the top scorer?"}`. Simulate: empty body or `{}`.

### Ball event example

```json
{
  "type":"ball","matchId":"demo","seq":25,"cycle":1,"innings":1,"over":3,"ball":5,
  "batter":"Aarav Mehta","batsman":"Aarav Mehta","bowler":"Yash Thakur",
  "runs":4,"batterRuns":4,"extras":0,"legal":true,"wicket":false,"outcome":"FOUR",
  "timestamp":1760000000000,"overComplete":false,"inningsComplete":false,"overRuns":7,
  "commentary":"FOUR! Aarav Mehta adds four runs.",
  "score":{"cycle":1,"innings":1,"battingTeam":"Bengaluru Blazers","bowlingTeam":"Mumbai Mavericks","runs":42,"wickets":1,"legalBalls":23,"overs":"3.5","runRate":10.96,"maxOvers":5,"target":0,"firstInningsRuns":0,"inningsEnded":false,"matchEnded":false,"result":"","nextPrediction":{"cycle":1,"innings":1,"over":4}}
}
```

Wide/no-ball: `extra` = wide/no-ball, `legal=false`, `extras=1`, legal-ball number does not advance. `runs` includes extras. Only `type:ball` events advance replay cursor. `seq` on commentary or innings_summary refers to an existing delivery.

Other WebSocket events:
- `{"type":"ready","seq":25}` — replay phase finished; live drain follows.
- `{"type":"commentary","seq":25,"commentary":"..."}` — asynchronous factual wording update.
- `{"type":"leaderboard","leaderboard":[...]}`
- `{"type":"chat","message":{"id":"…","name":"…","text":"…","timestamp":1760000000000}}`
- `{"type":"innings_summary","seq":30,"highlights":["...","...","..."]}`

Errors use `{"error":"human-readable message"}`: 400 invalid request, 401 missing/invalid auth, 403 forbidden role, 404 missing match, 409 duplicate/locked/stale prediction or unavailable email, 422 moderation block, 429 too many chat attempts. Validation never trusts user-supplied roles or timestamps.
