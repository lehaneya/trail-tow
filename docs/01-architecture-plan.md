# 01 Architecture Plan

## Product Goal

TrailRescue is a two-sided off-road recovery marketplace. Riders request help from a mobile app or a satellite-origin Garmin inReach message. Operators receive jobs, accept or decline, navigate to the rider, complete the recovery, and receive payouts. Admins supervise operator approval, failed satellite messages, no-operator situations, disputes, and manual dispatch.

## Architectural Principles

- Reliability beats elegance for rescue workflows. Every incoming request must have an auditable state, even if parsing or dispatch fails.
- The backend is the system of record. Clients display state and collect input, but do not make dispatch, payout, or eligibility decisions.
- Satellite-origin requests are first-class jobs, not a separate side flow.
- Human operations are part of MVP. Admin escalation, manual dispatch, and message logs are required.
- Start as a modular monolith. Split services only when scale, team ownership, or operational pressure makes the boundary obvious.

## Recommended Stack

| Area | Recommendation | Notes |
|---|---|---|
| Backend | Java 21, Spring Boot 4.1.x | New app can start on the current Spring Boot line while keeping Java 21 as the stable LTS runtime. |
| Build | Maven initially | Lower cognitive load for a small Java/Spring team. Gradle is fine if the team strongly prefers it. |
| API | Spring MVC REST + OpenAPI | REST is enough for the MVP. Generate TypeScript clients from OpenAPI. |
| Realtime | Spring WebSocket or SSE | Use WebSocket for live job/operator updates. SSE is acceptable for web-only admin dashboards. |
| Database | PostgreSQL + PostGIS | Needed for service zones, nearest-operator search, and geospatial filtering. |
| Migrations | Flyway | Keep schema changes reviewable and deterministic. |
| Auth | Spring Security, JWT access tokens, refresh tokens | Add role-based authorization for rider, operator, admin. |
| Mobile | Expo React Native, TypeScript, Expo Router | Fastest path to Android and iOS with a single mobile codebase. |
| Web | React, TypeScript, Vite, TanStack Query, Tailwind CSS | Best fit for operator/admin dashboard tables, forms, maps, and authenticated workflows. |
| Payments | Stripe Payments + Stripe Connect Express | Marketplace payment flow with operator onboarding and payouts. |
| SMS/Webhooks | Twilio | Inbound satellite messages and outbound confirmations/escalations. |
| Email | Postmark, SendGrid, or Mailgun | Account verification, invoices, admin alerts, satellite email fallback if needed. |
| Maps | Google Maps Platform | Mobile maps, routing, ETA, and web polygon drawing. |
| Push | Firebase Cloud Messaging | Cross-platform push messaging for mobile and web. |
| Hosting | Start simple: managed Postgres plus container platform | Railway/Render/Fly.io are acceptable for MVP. Move to AWS/GCP later if operational needs justify it. |

## System Context

```text
Rider Mobile App          Operator Web Dashboard       Admin Web Dashboard
      |                           |                            |
      | REST/WebSocket            | REST/WebSocket             | REST/WebSocket
      v                           v                            v
                         Spring Boot API
      ---------------------------------------------------------------
      Auth | Rider | Operator | Job | Dispatch | Payment | Webhook
      Notification | Admin | Audit | File/Document | Pricing
      ---------------------------------------------------------------
          |              |              |             |          |
          v              v              v             v          v
     PostgreSQL      Object Store     Twilio       Stripe     Maps/FCM
      + PostGIS       documents       SMS hooks    Connect    ETA/push
```

## Backend Module Boundaries

Keep a single deployable Spring Boot application for MVP, with package-level modules:

```text
com.trailrescue
  auth
  users
  riders
  operators
  jobs
  dispatch
  payments
  notifications
  webhooks
  admin
  audit
  common
```

### Module Responsibilities

| Module | Owns |
|---|---|
| `auth` | Registration, login, refresh tokens, password reset, email verification, roles. |
| `riders` | Rider profiles, vehicles, inReach sender identifiers, saved preferences. |
| `operators` | Operator business profile, service zones, capabilities, availability, verification status. |
| `jobs` | Rescue request lifecycle, job state, status history, rider/operator assignment. |
| `dispatch` | Candidate ranking, offer timeouts, accept/decline, fallback escalation. |
| `payments` | Payment intents, invoices, platform fee, Connect account linkage, payout tracking. |
| `notifications` | SMS, email, push, notification templates, delivery logs. |
| `webhooks` | Twilio inbound messages, Stripe webhooks, email inbound fallback. |
| `admin` | Approval queue, manual dispatch, failed parse review, incident operations. |
| `audit` | Append-only audit events for safety-critical and financial actions. |

## Critical Workflows

### Cell-Coverage Rider Request

```text
Mobile app -> POST /v1/rescue-requests
API validates profile, location, vehicle, payment readiness
Job created as REQUESTED
Dispatch engine finds eligible operators
Dispatch offers job to nearest eligible online operator
Operator accepts
Job moves to ACCEPTED
Rider sees ETA and operator details
Operator location updates stream to rider
Operator marks arrived and completed
Payment capture/finalization runs
Invoice sent, payout tracked
```

### Satellite-Origin Request

```text
Twilio -> POST /v1/webhooks/twilio/inbound-sms
Signature validated
Raw message stored before parsing
Parser extracts coordinates and sender identifier
System links sender to rider profile when possible
Job created as REQUESTED with origin SATELLITE
Dispatch follows same candidate flow as app-origin jobs
On operator acceptance, SMS confirmation sent to originating number
If parsing or dispatch fails, admin escalation is created immediately
```

### Operator Onboarding

```text
Operator registers
Uploads business and insurance documents
Creates capability profile and service zones
Stripe Connect Express onboarding starts
Admin reviews documents
Approved operator can go online only when:
  profile complete
  service zone active
  required documents approved
  Stripe account charges/payouts enabled
```

## Dispatch Model

Dispatch should be an explicit state machine.

1. Filter operators:
   - account approved
   - online
   - inside or near service zone
   - supports rider vehicle type and situation
   - not currently busy beyond configured capacity
   - Stripe payout-ready for paid jobs
2. Rank candidates:
   - distance to rider
   - estimated travel time
   - capability match score
   - recent acceptance rate
   - admin priority override
3. Send offer:
   - one operator at a time for MVP
   - 2-minute accept window
   - move to next candidate on decline or timeout
4. Escalate:
   - no candidate available
   - no acceptance within 5 minutes
   - satellite parsing confidence below threshold
   - outbound confirmation fails

## Data Storage

Use PostgreSQL as the source of truth. Store geospatial points and polygons with PostGIS:

- rider/job location as `geography(Point, 4326)` or `geometry(Point, 4326)` depending on query needs
- operator service zones as `geometry(Polygon, 4326)` or `MultiPolygon`
- indexes for nearest-neighbor and zone containment queries

Use object storage for uploaded documents and job photos. Store only metadata, verification status, and object keys in PostgreSQL.

## API Style

- Version all public endpoints under `/v1`.
- Use JSON for application APIs.
- Use form-urlencoded parsing for Twilio webhook endpoints because Twilio commonly sends webhook parameters that way.
- Generate an OpenAPI spec from Spring controllers and use it to generate frontend API clients.
- Return stable error codes, not only free-form messages.

Example error:

```json
{
  "code": "NO_OPERATOR_AVAILABLE",
  "message": "No operator is currently available in this area.",
  "requestId": "req_01J...",
  "details": {
    "serviceRegion": "ON_KW"
  }
}
```

## Deployment Environments

| Environment | Purpose |
|---|---|
| Local | Docker Compose for Postgres/PostGIS, mail test sink, fake Twilio/Stripe adapters. |
| Dev | Shared integration environment for frontend/backend work. |
| Staging | Production-like data shape, test credentials, webhook tunnel or stable staging URLs. |
| Production | Real payments, SMS, email, push, admin alerting, backups. |

## Non-Functional Requirements

| Requirement | MVP Target |
|---|---|
| API availability | 99.5% during pilot, improve after product-market validation. |
| Webhook processing | Store raw inbound message before parsing; retry async side effects. |
| Dispatch latency | First operator notified within 10 seconds of valid job creation. |
| Location update cadence | 30 seconds for MVP, configurable per job. |
| Auditability | Every job state transition, payment event, and admin override logged. |
| Backups | Daily database backup for MVP, point-in-time recovery before wider launch. |
| Privacy | Encrypt secrets, minimize retained raw satellite payloads, protect documents. |

## Major Technical Risks

| Risk | Impact | Architecture Response |
|---|---|---|
| Garmin message format changes | High | Store raw payloads, parser fixtures, admin failed-parse queue, fallback parser. |
| No operator accepts | Critical | Mandatory escalation path, admin manual dispatch, rider/satellite notification. |
| Payment disputes | High | Job status history, operator completion evidence, invoice records, Stripe event logs. |
| Poor GPS accuracy | High | Manual pin override, accuracy metadata, coordinate validation, rider/operator confirmation. |
| Sparse coverage | High | Region launch flags, service zone checks, clear unavailable-state messaging. |
| Liability confusion | Critical | UI and SMS copy must state TrailRescue is not emergency services. |

