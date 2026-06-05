# Chase Service Recorder

**Self-service web app for recording WireMock stubs from pre-prod Chase environments.**

No coding, no JSON editing. Open the web app, log in to Chase yourself in the Chrome window that opens, navigate your flow, and the recorder saves WireMock stubs organized by LOB/requester.

Built with **Spring Boot 3.4 (Java 17)** and **Playwright for Java**.

> 🏛 **Looking at the bigger picture?** [`DESIGN.md`](DESIGN.md) covers the target-state
> multi-tenant platform — SSO, centralized recording store, and replay against the Chase
> static UI in private cloud — with architecture diagrams, sequence flows, a phased
> delivery plan, and the open decisions that need leadership input.

---

## How to Run

Prerequisites: **JDK 17+**, **Maven 3.9+**, and **Google Chrome** installed (the recorder launches your system Chrome via Playwright's `channel=chrome`).

```bash
# Run against pre-prod with a headed Chrome window (the normal way to record):
mvn spring-boot:run -Dspring-boot.run.profiles=preprod

# Or build a jar and run it with the same profile:
mvn -DskipTests package
java -jar target/chase-service-recorder-1.0.0.jar --spring.profiles.active=preprod
```

Without a profile the app uses the safe defaults in `application.yml` (prod URLs,
headless) — useful for smoke tests and CI.

**Then open your browser → [http://localhost:8000](http://localhost:8000)**

The dashboard loads automatically. No separate Playwright browser install is needed — the recorder uses your installed Chrome and tells Playwright to skip its bundled-browser download.

## API Usage

### 1. Start a Recording Session

The recorder does **not** take credentials — you log in yourself in the headed Chrome window it opens.

```bash
curl -X POST http://localhost:8000/api/v1/session/start \
  -H "Content-Type: application/json" \
  -d '{
    "requester": "kiran",
    "lob": "cards",
    "session_label": "credit-card-payment-flow"
  }'
```

### 2. Navigate and Record

```bash
# Navigate to account summary
curl -X POST http://localhost:8000/api/v1/navigate \
  -H "Content-Type: application/json" \
  -d '{
    "url": "/web/auth/dashboard#/dashboard/overviewAccounts/overview/multiProduct",
    "wait_after_ms": 5000
  }'

# Navigate to credit card details, clicking through
curl -X POST http://localhost:8000/api/v1/navigate \
  -H "Content-Type: application/json" \
  -d '{
    "url": "/web/auth/dashboard#/dashboard/accountDetails/card/XXXX",
    "wait_after_ms": 3000,
    "actions": [
      {"action": "click", "selector": "text=Make a Payment"},
      {"action": "wait", "wait_ms": 3000}
    ]
  }'
```

### 3. Override a Field (e.g. Payment Amount)

```bash
curl -X POST http://localhost:8000/api/v1/override \
  -H "Content-Type: application/json" \
  -d '{
    "selector": "#payment-amount-input",
    "new_value": "150.00",
    "submit_after": true,
    "submit_selector": "button[data-testid=submit-payment]"
  }'
```

### 4. Execute a Full Journey

```bash
curl -X POST http://localhost:8000/api/v1/journey \
  -H "Content-Type: application/json" \
  -d '{
    "journey_name": "credit-card-payment",
    "steps": [
      {"label": "Dashboard", "url": "/web/auth/dashboard", "wait_after_ms": 3000},
      {"label": "Open payment form",
       "actions": [{"action": "click", "selector": "text=Make a Payment"},
                   {"action": "wait", "wait_ms": 2000}],
       "wait_after_ms": 3000},
      {"label": "Fill and submit",
       "actions": [{"action": "fill", "selector": "#paymentAmount", "value": "50.00"},
                   {"action": "click", "selector": "#submitPayment"},
                   {"action": "wait", "wait_ms": 5000}],
       "wait_after_ms": 3000}
    ]
  }'
```

### 5. Swap User (Re-login with Different Credentials)

```bash
curl -X POST http://localhost:8000/api/v1/swap-user \
  -H "Content-Type: application/json" \
  -d '{"username": "testuser02", "password": "otherpass", "preserve_recordings": true}'
```

### 6. Flush or Stop

```bash
# Checkpoint — write stubs but keep recording
curl -X POST http://localhost:8000/api/v1/session/flush

# Stop — write stubs, close browser, end session
curl -X POST http://localhost:8000/api/v1/session/stop
```

### 7. Browse Recordings

```bash
# List all recordings by LOB/requester
curl http://localhost:8000/api/v1/recordings

# Get stubs for a specific session
curl http://localhost:8000/api/v1/recordings/cards/kiran/credit-card-payment-flow
```

## Output Structure

```
recordings/
├── cards/
│   └── kiran/
│       └── credit-card-payment-flow__20260524-143000/
│           ├── service/
│           │   ├── GET_svc_accounts_list_a1b2c3d4.json
│           │   └── POST_svc_payments_submit_e5f6g7h8.json
│           ├── content/
│           │   └── GET_content_dashboard_hero_m3n4o5.json
│           ├── split/
│           │   └── GET_split_experiment_flags_t0u1v2.json
│           └── _metadata.json
```

Each session directory is timestamped (`__yyyyMMdd-HHmmss`) so reruns never overwrite earlier captures.

## WireMock Stub Format (Generated)

```json
{
  "priority": 5,
  "request": {
    "method": "GET",
    "urlPathPattern": "/svc/rr/accounts/secure/v1/accounts/list",
    "headers": { "accept": { "equalTo": "application/json" } }
  },
  "response": {
    "status": 200,
    "headers": { "content-type": "application/json" },
    "jsonBody": { "accounts": [] }
  },
  "metadata": {
    "source": "chase-service-recorder",
    "captured_at": "2026-05-24T14:30:00Z",
    "call_type": "service",
    "original_url": "https://secure.chase.com/svc/rr/accounts/...",
    "lob": "cards",
    "requester": "kiran"
  }
}
```

## Configuration

Configuration is standard Spring Boot — no `.env` file. Defaults live in
`src/main/resources/application.yml` under the `recorder.*` prefix; environment-specific
overrides go in profile files like `application-preprod.yml`.

**Three ways to override a value (highest precedence first):**

1. Command-line arg — `--recorder.headless=false`
2. OS environment variable — `RECORDER_HEADLESS=false` (Spring relaxed binding)
3. Active profile file — `application-<profile>.yml`, e.g. the bundled `preprod` profile

| Property (`recorder.*`) | Env var | Default | `preprod` |
|---|---|---|---|
| `base-url` | `RECORDER_BASE_URL` | `https://secure.chase.com` | `https://secure01ea.chase.com` |
| `login-url` | `RECORDER_LOGIN_URL` | `…/web/auth/dashboard` | pre-prod dashboard URL |
| `headless` | `RECORDER_HEADLESS` | `true` | `false` (headed) |
| `slow-mo` | `RECORDER_SLOW_MO` | `100` | — |
| `recordings-root` | `RECORDER_RECORDINGS_ROOT` | `./recordings` | — |
| `navigation-timeout` | `RECORDER_NAVIGATION_TIMEOUT` | `60000` | — |
| `default-wait` | `RECORDER_DEFAULT_WAIT` | `5000` | — |

To add another environment, drop in an `application-<name>.yml` and activate it with
`--spring.profiles.active=<name>`. Capture/ignore URL regexes
(`recorder.capture-patterns`, `recorder.ignore-patterns`) are configured in `application.yml`.

## Health & Operability

Spring Boot Actuator is enabled:

```bash
curl http://localhost:8000/actuator/health   # UP only once Chromium has launched
curl http://localhost:8000/actuator/metrics
```

The custom `recorder` health component reports `browserReady` and the current
`activeSession` state, and Kubernetes-style `liveness`/`readiness` probes are exposed
under `/actuator/health/{liveness,readiness}`. The server shuts down gracefully
(in-flight requests drain, then the browser context is closed).

Request bodies are validated (Jakarta Bean Validation); invalid or malformed payloads
return HTTP `422` with a `{"detail": "..."}` body, e.g. `{"detail":"requester is required"}`.

## Project Layout

```
src/main/java/com/chase/recorder/
├── ChaseRecorderApplication.java   # Spring Boot entrypoint
├── controller/                     # REST controllers (session, navigation, recordings)
├── service/                        # business/orchestration layer
│   ├── SessionManager.java         #   single-active-session manager (@Service)
│   ├── RecordingSession.java       #   per-session lifecycle orchestration
│   ├── NoActiveSessionException.java
│   ├── browser/                    #   BrowserManager — Playwright lifecycle (single thread)
│   ├── capture/                    #   NetworkInterceptor — passive XHR/fetch capture
│   └── wiremock/                   #   WireMockGenerator — CapturedCall -> WireMock JSON stubs
├── model/                          # request/response records + enums
├── exception/                      # ApiException + GlobalExceptionHandler ({"detail": ...})
├── health/                         # RecorderHealthIndicator (actuator)
└── config/                         # RecorderProperties (@ConfigurationProperties), WebConfig (CORS)
```

> **Note on threading:** Playwright for Java is synchronous and not thread-safe, so every
> Playwright operation is funnelled onto a single dedicated thread owned by `BrowserManager`,
> which serializes all Playwright access onto one thread.

## Extending

- **Add a call-type classification** — edit `NetworkInterceptor.classifyCall()`.
- **Add capture patterns** — edit `recorder.capture-patterns` in `application.yml`.
- **Custom login flow** — adjust selectors in `RecordingSession.swapUser()`.
- **Post-processing** — stubs in `recordings/` are standard WireMock JSON; copy a `service/`
  folder straight into your WireMock `mappings/` directory.
