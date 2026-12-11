# TrailRescue

TrailRescue is an off-road recovery marketplace. A rider who is stuck, broken down, or rolled over on a trail requests help from the mobile app or by sending a satellite text from a Garmin® inReach® device. The backend matches the job to a nearby recovery operator with the right equipment, tracks the rescue from acceptance to completion, and gives admins the tools to step in when automation can't.

> **TrailRescue is not an emergency service.** Riders in danger should contact emergency services (911 or SOS) first. The apps show this on every rescue screen.

**Status:** Phase 1, Milestone 4A is implemented (job progress, tracking, completion). Nothing has been deployed. Payments, payouts, and verified satellite devices are planned for later milestones. See [`plan.md`](plan.md) for current status and the verification log.

## Repository

| Path | What it is |
|---|---|
| `apps/api` | Java 21, Spring Boot, PostgreSQL/PostGIS, Flyway. The system of record for authorization, dispatch, job state, and audit. |
| `apps/web` | React, TypeScript, and Vite portal for operators and admins. |
| `apps/mobile` | Expo and React Native rider app. |
| `infra` | Local Docker Compose (PostGIS). |
| `docs` | Architecture, roadmap, data model, API contract, UI plan, integrations and security, and decision log. Start at [`docs/README.md`](docs/README.md). |
| `plan.md` | Implementation status, milestone plans, and verification log. |
| `.claude/`, `.codex/` | AI agent team definitions and workflows (see [`AGENTS.md`](AGENTS.md)). |

## System overview

```mermaid
flowchart LR
    subgraph Clients
        R["Rider mobile app<br/>(Expo)"]
        O["Operator web portal<br/>(React)"]
        A["Admin web portal<br/>(React)"]
    end
    G["Garmin® inReach®<br/>satellite device"] -->|satellite SMS| T["Twilio"]
    T -->|signed webhook| API
    API -->|confirmations and notices| T
    T -->|SMS| G

    R -->|REST, polling| API
    O -->|REST, polling, location every 30 s| API
    A -->|REST, polling| API

    subgraph API["Spring Boot API (modular monolith)"]
        AUTH["auth"]
        JOBS["jobs"]
        DISP["dispatch"]
        SAT["satellite"]
        OPS["operators / riders"]
        AUD["audit"]
    end
    API --> DB[("PostgreSQL + PostGIS")]
```

Clients only display state and collect input. All decisions are made in the backend: authorization, matching, state transitions, operator availability, and notifications. Every safety-critical change writes job status history and an audit event.

## Rider rescue flow (app)

```mermaid
sequenceDiagram
    autonumber
    actor Rider as Rider (mobile)
    participant API
    participant Disp as Dispatcher
    actor Op as Operator (web)

    Rider->>API: POST /v1/rescue-requests (location, vehicle, situation)
    API-->>Rider: Job REQUESTED
    API->>Disp: create dispatch attempt
    loop Until an operator accepts or the deadline passes
        Disp->>Disp: find nearest online, approved operator<br/>in a service zone with the required equipment
        Disp->>Op: offer (one operator at a time, short timeout)
        alt Operator declines or the offer expires
            Op-->>Disp: decline / timeout
        end
    end
    Op->>API: accept offer
    API-->>Op: Job ACCEPTED with rider contact; operator BUSY
    loop Rider polls every 5 s
        Rider->>API: GET /v1/rider/jobs/active
        API-->>Rider: status, operator name and phone,<br/>approximate location, ETA estimate
    end
    loop Every 30 s while ACCEPTED or EN_ROUTE
        Op->>API: PUT /v1/operator/location
    end
    Op->>API: POST /operator/jobs/{id}/en-route
    Op->>API: POST /operator/jobs/{id}/arrived
    Op->>API: POST /operator/jobs/{id}/complete (notes)
    API-->>Op: Job COMPLETED; operator back ONLINE
    Rider->>API: poll
    API-->>Rider: COMPLETED
```

If no operator accepts before the dispatch deadline, the job becomes `NO_OPERATOR_AVAILABLE` and an escalation opens for admins.

## Satellite rescue flow

Satellite messages arrive from devices that haven't been verified yet: the Twilio signature proves that Twilio relayed the message, not who sent it. For that reason a human confirms every satellite job before any operator is sent (see [ADR-0010](docs/07-decision-log.md)).

```mermaid
flowchart TD
    SMS["inReach® SMS via Twilio webhook"] --> SIG{"Valid Twilio signature?"}
    SIG -- no --> REJ["Reject (403)"]
    SIG -- yes --> DUP{"Already seen this MessageSid?"}
    DUP -- yes --> OK["Return existing result"]
    DUP -- no --> STORE["Store raw message"]
    STORE --> PARSE{"Coordinates parsed?"}
    PARSE -- no --> FAILED["FAILED message<br/>admin can create a job manually"]
    PARSE -- yes --> LIMIT{"Sender has an open job<br/>or exceeds the hourly limit?"}
    LIMIT -- yes --> HELD["HELD message<br/>visible to admins"]
    LIMIT -- no --> JOB["Job REQUESTED<br/>vehicle and situation OTHER"]
    FAILED -.-> JOB
    HELD -.-> JOB
    JOB --> QUEUE["Admin 'Awaiting dispatch' queue"]
    QUEUE --> CONFIRM["Admin: Confirm & dispatch<br/>(may set vehicle and situation)"]
    CONFIRM --> MATCH["Dispatch<br/>OTHER vehicle: fully equipped operators only"]
    MATCH --> ACC["Operator accepts"]
    ACC --> TXT["SMS to sender: operator accepted<br/>(sent after commit)"]
    ACC --> PROG["En route, arrived, completed"]
    ACC --> OCAN["Operator cancels"]
    OCAN --> ESC["Escalation opens and SMS to sender:<br/>dispatch is arranging other help"]
    ESC --> RECREATE["Admin creates a new job<br/>from the same message"]
    RECREATE --> QUEUE
```

All outbound SMS is queued in the same database transaction as the change that triggers it and sent only after that transaction commits, so a rolled-back change never texts the sender. Failed deliveries open an escalation.

## Job lifecycle

```mermaid
stateDiagram-v2
    [*] --> REQUESTED
    REQUESTED --> DISPATCHING: dispatch starts (app jobs automatically, satellite jobs after admin confirms)
    DISPATCHING --> OFFERED: operator found
    DISPATCHING --> NO_OPERATOR_AVAILABLE: deadline passed
    OFFERED --> ACCEPTED: operator accepts
    OFFERED --> DISPATCHING: declined or expired
    OFFERED --> NO_OPERATOR_AVAILABLE
    ACCEPTED --> EN_ROUTE
    ACCEPTED --> ARRIVED: operator already nearby
    EN_ROUTE --> ARRIVED
    ARRIVED --> COMPLETED
    REQUESTED --> CANCELLED
    DISPATCHING --> CANCELLED
    OFFERED --> CANCELLED
    ACCEPTED --> CANCELLED
    EN_ROUTE --> CANCELLED
    ARRIVED --> CANCELLED
    NO_OPERATOR_AVAILABLE --> CANCELLED
    COMPLETED --> [*]
    CANCELLED --> [*]
```

- **Cancel:** riders, the assigned operator, and admins can cancel. Cancelling revokes open offers, stops dispatch, and returns a busy operator to `ONLINE`.
- **Retries:** repeating a request that's already been applied returns the current state without side effects. Skipped or backward transitions return `409 JOB_INVALID_STATE`. Concurrent changes are serialized by locking the job row first, and a lock conflict returns `409 CONCURRENT_UPDATE`.
- **Operator availability:** `ONLINE`, then `BUSY` on accept, then back to `ONLINE` on complete or cancel.
- **Planned:** payment states (`PAYMENT_PENDING`, `PAID`, `PAYMENT_FAILED`, `DISPUTED`) exist in the schema for the payments milestone.

## Privacy rules

| Data | Who sees it | When |
|---|---|---|
| Rider name, phone, and emergency contact | Assigned operator | Only while the job is `ACCEPTED`, `EN_ROUTE`, or `ARRIVED` |
| Operator name and phone | The job's rider | Only while the job is active |
| Operator location | The job's rider | Only when fresh and received after acceptance, rounded to about 100 m; never after the job ends |
| Raw satellite messages | Admins | Always (sensitive, admin-only) |
| Admin job detail views | (audited) | At most one audit event per admin per job every 10 minutes |

## Running locally

Prerequisites: Java 21 or newer, Maven, Node.js and npm, and Docker.

```bash
npm install
docker compose -f infra/docker-compose.yml up -d  # PostGIS on localhost:55432
npm run api:dev                                   # API on :8080 (local Spring profile)
npm run web:dev                                   # operator and admin portal
npm run mobile:start                              # rider app (Expo); or: npm run mobile:web
```

The `local` profile has development defaults, so no environment variables are needed to start. `.env.example` lists the `TRAILRESCUE_*` variables for other environments; export them in your shell or deployment platform (the API does not read `.env` files), and never commit real values.

Locally, outbound SMS and email are written to the API log instead of being sent. The [integrations doc](docs/06-integrations-security-ops.md) and [`plan.md`](plan.md) notes list the Twilio and Postmark settings for real delivery.

## Checks

```bash
npm run api:test        # add the PostGIS URL below to run the geospatial suites
npm run api:package
npm run web:lint
npm run web:build
npm run mobile:typecheck
npm run mobile:config
docker compose -f infra/docker-compose.yml config
```

The dispatch, satellite, and Milestone 4A integration suites need a real PostGIS database and are skipped without one. They truncate tables, so point them at a separate test database, never your dev database:

```bash
docker exec trailrescue-postgres psql -U trailrescue -d trailrescue -c "create database trailrescue_test"
docker exec trailrescue-postgres psql -U trailrescue -d trailrescue_test -c "create extension postgis"
TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_test npm run api:test
```

## Contributing with AI agents

[`AGENTS.md`](AGENTS.md) holds the project rules for both Codex and Claude Code: scope, migrations, audit, verification, and the definition of done. The project agent team lives in `.claude/agents/` and `.codex/agents/`. In Claude Code, the team workflows are `/feature`, `/plan-milestone`, `/release-check`, and `/incident`.

## Trademarks

Garmin® and inReach® are registered trademarks of Garmin Ltd. or its subsidiaries. TrailRescue is not affiliated with, sponsored by, or endorsed by Garmin.
