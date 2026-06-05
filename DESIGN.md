# Chase Service Recorder — Platform Tech Design

**Status:** Draft for senior leadership review
**Audience:** Engineering leadership, architecture, security, infra
**Last updated:** 2026-06-05

---

## 1. Executive Summary

The Chase Service Recorder today is a **single-user desktop tool** that lets one engineer record real pre-prod traffic and dump it as WireMock stubs to local disk. It works, but it cannot be shared, governed, or scaled.

This document proposes evolving it into a **multi-tenant recording & replay platform** that lets any authenticated engineer:

1. **Record** a journey through Chase pre-prod (existing capability, behind SSO).
2. **Save** the resulting WireMock stubs to a **centralized mock server**, where they become a versioned, shareable asset.
3. **Replay** any saved recording by opening the Chase static UI (private cloud) and having all its API calls served by the centralized mock store — no real backend traffic required.

The end-state benefits:

- **Reproducible UI testing** without hitting pre-prod every time.
- **Cross-team reuse** of recorded journeys (one engineer records, anyone replays).
- **Audit & governance** — every recording carries who, what, when.
- **Demo & onboarding** — replay a "golden path" against the real UI without backend dependencies.

---

## 2. Current State

```
┌──────────────┐    Playwright    ┌──────────────┐
│ One engineer │─────────────────▶│  Chase Pre-  │
│  (laptop)    │   (headed)       │  Prod (real) │
└──────┬───────┘                  └──────────────┘
       │                                  │
       │ Spring Boot                      │ XHR/fetch
       │ recorder app                     │ responses
       ▼                                  │
┌──────────────┐                          │
│  Local disk  │◀─────── stubs ───────────┘
│  recordings/ │
└──────────────┘
```

| Aspect | Today |
|---|---|
| Identity | None (localhost only) |
| Storage | Local filesystem (`./recordings/`) |
| Multi-user | One active session per process |
| Replay | Not implemented — stubs are copied manually into a WireMock server |
| Sharing | Manual file copy |
| Audit | None |

The single-active-session and single-Playwright-thread constraints are **inherent to driving one browser end-to-end**; they do not change in the target design. What changes is everything *around* the browser session — identity, storage, replay, and the topology.

---

## 3. Target State (Vision)

```mermaid
graph TB
  subgraph User["User"]
    B["Browser"]
  end

  subgraph Identity["Enterprise Identity"]
    IDP["IdP&nbsp;(OIDC&nbsp;or&nbsp;SAML)<br/>Okta&nbsp;/&nbsp;Azure&nbsp;AD&nbsp;/&nbsp;Ping"]
  end

  subgraph Platform["Recorder Platform (private cloud)"]
    APP["Recorder App<br/>(Spring Boot)"]
    PW["Playwright<br/>Chromium worker"]
    APP -.controls.-> PW
  end

  subgraph Storage["Central Recording Store"]
    MOCK["Centralized Mock Server<br/>(WireMock cluster or equivalent)"]
    META[("Recording metadata DB<br/>(Postgres)")]
  end

  subgraph Targets["Targets"]
    PRE["Chase Pre-Prod"]
    STATIC["Chase Static UI<br/>(private cloud)"]
  end

  B -- "1. SSO login" --> IDP
  IDP -- token --> APP
  B -- "2. Dashboard" --> APP

  PW -- "RECORD: real traffic" --> PRE
  APP -- "save stubs + metadata" --> MOCK
  APP -- writes --> META

  B -- "REPLAY: load UI" --> STATIC
  STATIC -- "API calls (with replay token)" --> APP
  APP -- "lookup by token + request" --> MOCK
  MOCK -- "stub response" --> APP
```

### High-level capabilities

| # | Capability | Status today | Target |
|---|---|---|---|
| C1 | SSO authentication | ❌ | ✅ OIDC via enterprise IdP |
| C2 | Personal dashboard (mine / shared) | ❌ | ✅ Landing page with Record / Replay / Browse |
| C3 | Record a journey | ✅ (local) | ✅ (behind SSO, identity-tagged) |
| C4 | Persist to central store | ❌ | ✅ Recordings written to centralized mock cluster |
| C5 | Browse / search recordings | ❌ (local fs only) | ✅ Filter by LOB, requester, label, date |
| C6 | Replay against real static UI | ❌ | ✅ Open static site, API calls served from central store |
| C7 | Authorization (who can see what) | ❌ | ✅ Per-recording visibility (private / team / org) |
| C8 | Audit trail | ❌ | ✅ Every record/replay logged |

---

## 4. User Workflows

### 4.1 Record a Journey

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant B as Browser
  participant A as Recorder App
  participant IDP as Enterprise IdP
  participant PW as Playwright (Chromium)
  participant C as Chase Pre-Prod
  participant M as Central Mock Server

  U->>B: open https://recorder/
  B->>A: GET /
  A-->>B: 302 → IdP
  B->>IDP: OIDC login
  IDP-->>B: id_token + redirect
  B->>A: /auth/callback (token)
  A-->>B: dashboard (Record · Replay · Browse)

  U->>A: POST /api/v1/session/start {lob, label}
  A->>PW: launch headed Chromium
  PW->>C: open Chase pre-prod login
  U->>C: log in manually + drive flow
  C-->>PW: XHR/fetch responses
  PW-->>A: capture
  U->>A: POST /api/v1/session/stop
  A->>A: generate WireMock stubs
  A->>M: PUT /recordings {meta, stubs}
  M-->>A: 201 Created (recording id)
  A-->>U: summary + recording id
```

**Key change vs today:** the Save step targets the **central server** instead of writing to local disk. The capture mechanics inside the browser don't change.

### 4.2 Replay a Journey

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant B as Browser
  participant A as Recorder App
  participant M as Central Mock Server
  participant S as Chase Static UI

  U->>A: GET /replay (after SSO)
  A->>M: GET /recordings?visible_to=U
  M-->>A: [recording summaries]
  A-->>U: list (filter by LOB / label / date)

  U->>A: POST /api/v1/replay/start {recording_id}
  A->>A: mint replay token T binding U → recording R
  A-->>U: redirect to Static UI with token T

  U->>B: load Chase Static UI (with token T)
  B->>S: GET / (static UI assets)
  S-->>B: JS bundle, HTML

  loop every API call the UI makes
    B->>A: /api-proxy/<path> (Authorization: Bearer T)
    A->>A: resolve T → recording R
    A->>M: GET stub matching (R, method, path, headers, body)
    M-->>A: stub mapping
    A-->>B: stub response (status, headers, body)
    B-->>U: UI renders
  end

  U->>A: end replay
  A->>A: invalidate token T
```

**The clever part:** the Chase static UI is unchanged in its own private cloud. It is configured (via env var) to send API calls to the **Recorder App's `/api-proxy`** endpoint when a replay token is present in the URL/session. The Recorder App is the "service layer" the static UI talks to — and it serves WireMock stubs from the central store rather than calling real backends.

### 4.3 Authorization (at a glance)

```mermaid
flowchart LR
  R[Recording] -->|owner| ME[Just me]
  R -->|team-visible| T[My team]
  R -->|org-visible| O[Anyone in org]
  R -->|tags| TAG[lob, project, environment]
```

Visibility is set at save time and enforceable at list/get/replay.

---

## 5. Component Breakdown

### 5.1 Recorder App (Spring Boot)
The same Spring Boot service we have today, with these additions:

| Module | Today | Target additions |
|---|---|---|
| `controller/` | Session, Navigation, Recording | + `AuthController`, `ReplayController`, `ApiProxyController` |
| `service/` | Session, Browser, Capture, WireMockGenerator | + `ReplaySession`, `ReplayTokenService` |
| `service/storage/` | (none — disk via WireMockGenerator) | **`RecordingStore` interface, `LocalRecordingStore`, `RemoteRecordingStore`** |
| `config/` | RecorderProperties, WebConfig | + `SecurityConfig` (OAuth2), `CentralStoreProperties`, `ReplayProperties` |
| `exception/`, `health/`, `model/` | as-is | minor additions for new responses |

A **single instance** of the recorder still runs **one Playwright Chromium**. To scale concurrent users, we run **N instances** behind a load balancer with session affinity (each user pinned to one instance for the duration of their record or replay).

### 5.2 Centralized Mock Server
Stores all recordings and serves stub lookups during replay. **Recommended:** a clustered **WireMock as a service** (open-source WireMock supports clustering via shared mappings storage), or an in-house equivalent over S3 + a thin API.

Responsibilities:
- Receive new recordings (`PUT /recordings`) with metadata and stub set.
- Serve metadata listings (`GET /recordings?filter=...`).
- Serve stub lookups for replay (`GET /stubs?recording=R&method=M&path=P` — or, equivalently, return the entire WireMock mapping set for `R` so the Recorder App caches in-process).

Note: We can run WireMock in two modes — as a **stub host** the recorder app *delegates to* (forwarding the API call and returning WireMock's response), or as **mapping storage** that the recorder app *reads from* and serves itself. The latter is simpler operationally; the former lets us reuse WireMock's matching engine without rewriting it.

### 5.3 Chase Static UI (private cloud)
**Unchanged in functionality.** Two small contracts it must accept:

1. **Configurable API base URL** — typically already env-driven; we point it at the Recorder App's `/api-proxy` endpoint in replay mode.
2. **Replay token propagation** — the URL/session token from the replay flow is included with each API call (header or cookie). The token tells the recorder which recording to serve.

If the static UI *cannot* be reconfigured, see §6.3 for alternatives.

### 5.4 Enterprise IdP
Whatever your org standardizes on (Okta, Azure AD, Ping, internal). The Recorder App is an **OIDC relying party** (preferred) or SAML SP. We don't store passwords or manage identity ourselves.

---

## 6. Architecture Decisions

### 6.1 Storage abstraction
We introduce a `RecordingStore` interface today (this commit) with two implementations:

- `LocalRecordingStore` — current behavior (disk under `recordings/`). Selected by `recorder.storage.mode=local` (default).
- `RemoteRecordingStore` — speaks to the central server over HTTPS. Selected by `recorder.storage.mode=remote`.

This means the migration to the central server is a **config flip + filling in one class**, not a rewrite.

### 6.2 SSO mechanism — **OIDC via `spring-boot-starter-oauth2-client`** (recommended)
Why OIDC: simpler integration, modern, supported by every enterprise IdP. Spring Boot's OAuth2 client gives us the entire login dance with ~10 lines of config. We protect every endpoint except `/actuator/health` and a public health page.

Alternative: SAML via `spring-security-saml2-service-provider`. Heavier, but if the org is SAML-only, equivalent in capability.

**Open decision for leadership:** which IdP, and is OIDC available there?

### 6.3 Replay routing — three options
How does the static UI's API call reach a stub? Pick one:

| Option | How it works | Pros | Cons |
|---|---|---|---|
| **A. Recorder-as-proxy** *(recommended)* | Static UI is configured to send API calls to Recorder App's `/api-proxy/...` endpoint. The app looks up the stub for the active replay token and returns it. | Clean separation; UI unchanged; works for any client. | Requires static UI to accept a configurable API base URL. |
| **B. Playwright `route.fulfill`** | Recorder App opens its own headed Chromium against the static UI and uses `page.route()` to intercept and fulfill API calls. Re-uses today's single-browser model. | No static-UI changes; reuses today's architecture; works inside the recorder process. | User watches their session via the recorder's window, not their own browser — UX is a screen-share-like model. |
| **C. Reverse proxy at infrastructure layer** | Nginx/Envoy fronts the static UI; on a replay path, it rewrites API calls to the central mock. | Decouples app from replay logic. | Heavy infra; harder per-user token mapping. |

**Recommendation:** Option A for v1 (cleanest). Option B as a fallback if the static UI cannot be reconfigured. Option C is a v2 optimization.

### 6.4 Concurrency model
- One **Playwright browser** per recorder-app instance (the single-thread constraint is inherent).
- One **active record-or-replay session** per instance at a time.
- Horizontal scale: **N instances behind a load balancer with sticky sessions**. Capacity = N concurrent users.
- Token-based routing means the LB can also map `replay-token=T` → instance hosting the browser for T.

---

## 7. Data Model

### 7.1 Recording metadata
```json
{
  "recording_id": "rec_2026-06-05_a7c1",
  "owner": "kiran.chintala@chase.com",
  "lob": "cards",
  "label": "credit-card-payment",
  "captured_at": "2026-06-05T14:30:00Z",
  "duration_seconds": 142.3,
  "stub_count": 87,
  "stubs_by_type": { "service": 61, "content": 22, "api": 4 },
  "visibility": "team",
  "tags": ["payments", "preprod"],
  "central_uri": "wiremock://central/recordings/rec_2026-06-05_a7c1"
}
```

### 7.2 Stub set
WireMock-compatible JSON mappings — **exactly today's output**. No schema change. This is the whole point of using WireMock: the format is already a stable, widely-adopted artifact.

---

## 8. Security

| Concern | Approach |
|---|---|
| User authentication | SSO via enterprise IdP (OIDC) |
| Session integrity | Spring Session, secure cookies, CSRF for state-changing requests |
| Authorization | Per-recording visibility (private / team / org) checked on list/get/replay |
| Service-to-service (Recorder ↔ Central) | mTLS or OAuth2 client-credentials with a dedicated service account |
| Replay tokens | Short-lived JWT, bound to (user, recording, instance), revocable |
| Audit | Every record-save and replay-start logged with user + recording id |
| Secrets | No credentials stored — the user logs into Chase pre-prod themselves; replay never touches real backends |

---

## 9. Deployment Topology

```mermaid
graph TB
  subgraph Public["Internet"]
    USR["User browser"]
  end

  subgraph PrivateCloud["Private cloud"]
    LB["Load balancer<br/>(sticky session)"]

    subgraph RecPool["Recorder App pool"]
      R1["Recorder #1<br/>+ Chromium"]
      R2["Recorder #2<br/>+ Chromium"]
      RN["Recorder #N<br/>+ Chromium"]
    end

    subgraph StaticPool["Static UI"]
      S1["Chase static UI"]
    end

    subgraph CentralStore["Central recording store"]
      WM["WireMock cluster"]
      DB[("Postgres metadata")]
      OBJ[("Object storage<br/>stub blobs")]
    end

    LB --> R1
    LB --> R2
    LB --> RN
    USR --> LB
    USR --> S1
    S1 --> LB
    R1 --> WM
    R2 --> WM
    RN --> WM
    WM --> OBJ
    WM --> DB
  end

  subgraph External["External"]
    IDP2["Enterprise IdP"]
    CHASE["Chase pre-prod"]
  end

  USR --> IDP2
  R1 --> CHASE
```

**Notes:**
- Sticky sessions on the LB matter because each recorder instance owns a Chromium browser tied to one user's session.
- Recorder app pool is the only thing that talks to Chase pre-prod (only during record).
- During replay, **no traffic leaves the private cloud** — the static UI talks to the recorder, the recorder talks to the central store.

---

## 10. Phased Delivery Plan

| Phase | Scope | Outcome | Effort (rough) |
|---|---|---|---|
| **P0 — Foundation** *(this PR)* | RecordingStore abstraction (local + remote stub), config contract for central/sso/replay/static-site | Existing recorder unchanged behaviorally; clean seam ready for remote impl. | 1–2 days |
| **P1 — Identity** | Wire SSO via OIDC with org IdP; protect endpoints; landing page with Record / Replay / Browse | Recorder is now multi-user behind SSO. Still local storage. | ~1 sprint |
| **P2 — Centralized storage** | Implement `RemoteRecordingStore` against chosen central server; migrate save/list/get | Recordings live centrally; shared between users. Replay not yet. | ~1 sprint |
| **P3 — Replay MVP** | `ReplayController`, replay token service, `/api-proxy` endpoint, static-UI integration | End-to-end replay working for one LOB. | ~2 sprints |
| **P4 — AuthZ & audit** | Per-recording visibility, audit log, search/filter UI | Production-ready governance. | ~1 sprint |
| **P5 — Scale & polish** | LB sticky sessions, multiple recorder instances, perf tuning, ops runbooks | Multi-user concurrent platform. | ~1 sprint |

Each phase is independently shippable and reverts cleanly.

---

## 11. Open Decisions for Leadership

These cannot be answered by the engineering team alone:

1. **Which IdP, and OIDC vs SAML?** (Affects P1 effort.)
2. **Central mock server: build vs adopt?** WireMock cluster (recommended) vs in-house service over S3+API. (Affects P2 effort.)
3. **Static UI ownership.** Who owns the Chase static UI, and can they accept a configurable API base URL for replay mode? (Affects which replay option in §6.3.)
4. **Recording visibility defaults.** Private-by-default, or team-by-default? (Affects P4 design and adoption.)
5. **Multi-LOB scope.** Roll out to one LOB first (cards?) and expand, or all LOBs at once?
6. **Operational ownership.** Which team operates the recorder pool and central store at steady state?

---

## 12. Risks & Mitigations

| Risk | Mitigation |
|---|---|
| Chase static UI cannot accept configurable API base URL | Fall back to replay Option B (Playwright `route.fulfill`) — still works, just different UX. |
| Recordings drift from real services and silently mislead | Add a "freshness" check: mark recordings older than N days; offer one-click re-record. |
| Central store outage blocks all users | Recorder falls back to local-store mode for record (saves locally, queues upload); replay is read-only. |
| Pre-prod auth flow changes break recording | Selectors live in one place (`RecordingSession.swapUser`); a probe utility (re-introduced internally) flags drift in CI. |
| Sensitive data captured in stubs | Add a redaction pass on save (configurable patterns); never persist `Authorization`, `Cookie`, `Set-Cookie` (already stripped today). |
| Multi-instance Playwright cost | Single-thread per instance is fine for tens of concurrent users; for hundreds, switch to one Chromium-per-container with a session orchestrator. |

---

## 13. What's in this commit

Real, foundational changes shipped with this design (Phase P0):

- New package `service.storage` with `RecordingStore` interface.
- `LocalRecordingStore` — the current disk behavior, refactored behind the interface.
- `RemoteRecordingStore` — Spring `RestClient`-based stub; will be filled in once §11.2 is decided.
- `WireMockGenerator` becomes a **pure generator** (no longer writes to disk). Persistence is the store's job.
- `RecordingSession.flushStubs` and `RecordingController` delegate to the store.
- New configuration properties (`recorder.storage.mode`, `recorder.central.*`, `recorder.replay.*`, `recorder.sso.*`, `recorder.static-site.*`) define the future contract.

Default mode is `local` — the existing app keeps working exactly as it does today. No external service is required.

Everything else in this document is **design**, not implementation.
