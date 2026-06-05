---
name: record-chase-flow
description: Drive the Chase Service Recorder end-to-end via its HTTP API — start a session, hand off to the user for manual Chrome navigation, then stop and save WireMock stubs. Use when the user asks to record, capture, or save a new flow without going through the web UI at localhost:8000.
---

# Record a Chase flow via the API

This skill mirrors the four-step UI at `http://localhost:8000/` over the JSON API so the workflow can be driven from a Claude Code conversation.

Credentials never enter this skill or the recorder — the user logs into the headed Chrome window themselves.

## 0. Preflight

Before anything else, confirm the recorder service is up:

```
curl -sf -o /dev/null -w "%{http_code}" http://localhost:8000/api/v1/recordings
```

If this is not `200`, tell the user to start it in another terminal:

```
mvn spring-boot:run -Dspring-boot.run.profiles=preprod
```

and stop. Do not try to start it yourself — the server needs to own the terminal.
(The `preprod` profile points at pre-prod and opens a headed Chrome window for login.)

## 1. Gather inputs

Ask the user, in one combined message, for:

- **requester** — their name (required; used for the output directory)
- **lob** — one of: `cards`, `banking`, `mortgage`, `auto`, `investments`, `business`, `other` (defaults to `cards` if unsure)
- **session_label** — short slug for this recording (optional but recommended, e.g. `account-overview`)

Do not ask for username, password, or any credentials. The recorder no longer accepts them.

## 2. Start the session

```
curl -s -X POST http://localhost:8000/api/v1/session/start \
  -H "Content-Type: application/json" \
  -d '{"requester":"<requester>","lob":"<lob>","session_label":"<label>"}'
```

- On `"status":"recording"` → tell the user a Chrome window has opened on the Chase pre-prod login page; they should log in and navigate through their flow.
- On error → surface the `detail` field verbatim and stop. Common failures: another session is still active (advise `curl -X POST http://localhost:8000/api/v1/session/stop` to clear), or the iframe selectors changed (update the selectors in `RecordingSession.swapUser()`).

## 3. Wait for the user

The user drives the browser manually. Stay quiet — don't poll on a timer.

If the user asks for progress, run:

```
curl -s http://localhost:8000/api/v1/session/status
```

and report `total_captured` and `calls_by_type` plainly.

## 4. Stop and save

When the user signals they are done (phrases like "stop", "save", "done", "I'm finished"):

```
curl -s -X POST http://localhost:8000/api/v1/session/stop
```

Report back:

- `total_calls`, `stubs_generated`
- `output_directory` — resolve it to an absolute path under the project root so the user can `cd` there directly
- A one-line summary of `calls_by_type`

## Don'ts

- Don't use `/api/v1/navigate` or `/api/v1/journey` — those exist but are not part of this manual-driving flow.
- Don't reuse a `session_label` for a second recording in the same minute. The backend timestamps the dir to prevent overwrites, but two simultaneous starts in the same UTC second would collide.
- Don't proceed if `/session/start` returned an active session error — stop the prior one first, ask the user whether the prior recording was theirs before clobbering it.
