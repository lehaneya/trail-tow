# 02 Implementation Roadmap

## Delivery Strategy

Build the smallest complete marketplace loop first:

```text
rider request -> dispatch -> operator accept -> rider confirmation -> completion -> payment/admin record
```

Avoid building broad feature lists before the loop works with real operators, real locations, and real satellite-message samples.

## Team Assumptions

Minimum effective team for the MVP:

| Role | Allocation | Notes |
|---|---:|---|
| Backend engineer | 1.0 | Java/Spring, PostGIS, integrations. |
| Frontend engineer | 1.0 | React web plus Expo mobile. |
| Product/design | 0.5 | Flow definition, UI states, copy, acceptance testing. |
| QA/ops | 0.25 | Manual testing, webhook/payment test cases, pilot support. |

With one developer, expect the MVP to take materially longer than the original 3-month estimate.

## Phase 0: Foundation And Validation

Target: 2 weeks

### Goals

- Confirm third-party integration assumptions.
- Create repo structure and local development environment.
- Reduce uncertainty around satellite intake and dispatch feasibility.

### Work

- Create Spring Boot API skeleton with health check, OpenAPI, Flyway, Postgres/PostGIS.
- Create React web app skeleton and Expo mobile skeleton.
- Create local Docker Compose for database.
- Set up auth model, roles, and user table migrations.
- Collect at least 10 real Garmin MapShare/inReach message samples from target devices.
- Build throwaway parser spike for MapShare coordinate extraction.
- Create Stripe test account and Connect Express sandbox flow.
- Create Twilio test number and verify inbound webhook payload shape.
- Decide object storage provider for documents/photos.

### Exit Criteria

- Backend, web, and mobile run locally from documented commands.
- Database migrations run from scratch.
- Team has real satellite message fixtures.
- Technical risk list updated with parser findings.

## Phase 1: MVP Pilot

Target: 8 to 12 weeks after Phase 0

### Milestone 1: Identity, Profiles, And Admin Basics

Backend:
- Email/password registration and login.
- Roles: rider, operator, admin.
- Refresh-token session model.
- Rider profile with vehicles and optional inReach sender identifiers.
- Operator profile, capabilities, verification status.
- Admin operator approval queue.

Web:
- Operator registration and profile setup.
- Admin login and approval queue.

Mobile:
- Rider registration, login, profile, vehicle setup.

Definition of done:
- Approved operators can go online only after required profile fields are complete.
- Admin decisions are audited.
- Auth is covered with integration tests.

### Milestone 2: Rescue Request And Dispatch

Backend:
- Job creation from app-origin request.
- Job state machine.
- Operator online/offline status.
- Service zone and capability matching.
- Candidate ranking with PostGIS.
- Dispatch offers, accept, decline, timeout.
- No-operator escalation record.

Web:
- Operator dashboard home.
- Online/offline toggle.
- Job alert with accept/decline countdown.
- Active job detail view.

Mobile:
- Request rescue flow.
- Location permission and GPS capture.
- Vehicle/situation selectors.
- Job status screen.

Definition of done:
- A rider can create a job and an operator can accept it in staging.
- Timeout moves to the next candidate.
- No available operator creates admin escalation.

### Milestone 3: Satellite Intake

Backend:
- Twilio inbound SMS webhook.
- Signature validation.
- Raw satellite message log.
- Coordinate parser with fixtures.
- Satellite job creation.
- SMS confirmation on operator acceptance.
- Admin failed-parse review.

Web:
- Admin satellite message log.
- Failed parse detail view.
- Manual job creation from failed message.

Definition of done:
- Valid fixture messages create jobs.
- Invalid messages never crash request handling.
- Confirmation SMS is under 160 characters.
- Failed parse creates admin-visible work item.

### Milestone 4: Maps, Tracking, And Completion

Backend:
- Operator location update endpoint.
- Realtime status updates over WebSocket.
- ETA integration through maps provider.
- Arrival and completion transitions.

Web:
- Operator navigation link.
- Active job map.
- Complete job action.

Mobile:
- Rider map with rider and operator pins.
- ETA and operator details.
- Call operator action.

Definition of done:
- Rider sees operator progress in staging.
- Completion can only happen from valid accepted/in-progress states.
- Location update permissions and failures are handled clearly.

### Milestone 5: Payments

Backend:
- Stripe customer creation.
- Payment method setup.
- Payment intent lifecycle.
- Stripe Connect Express operator onboarding.
- Platform fee calculation.
- Invoice record and email.
- Stripe webhook event processing.

Web:
- Operator payout setup link.
- Earnings summary placeholder.

Mobile:
- Add/update payment method.
- Estimated price before request confirmation.

Definition of done:
- Test payment succeeds end to end.
- Stripe webhooks are idempotent.
- Failed payment leaves job in an admin-actionable state.

## Phase 2: Pilot Hardening

Target: 4 to 8 weeks

Work:
- Ratings and reviews.
- Better admin manual dispatch.
- Job history for rider and operator.
- Pre-trip plans.
- More robust notification preferences.
- Operator document expiry alerts.
- Regional launch flags.
- Improved dispatch scoring.
- Incident runbooks and operational metrics.

Exit criteria:
- Production pilot supports 5 to 10 operators in one Ontario launch region.
- Admin can resolve common failure modes without developer database access.

## Phase 3: Scale

Target: after pilot validation

Work:
- Multi-region expansion.
- Subscription/season pass.
- Operator mobile app or responsive PWA improvements.
- Advanced analytics.
- Surge pricing controls.
- Community rescue layer only after legal review.
- Native Garmin/Bluetooth integration only after official API feasibility is confirmed.

## MVP Scope Control

Do include:
- Admin dashboard.
- Satellite logs.
- No-operator escalation.
- Operator verification.
- Stripe Connect readiness checks.
- Terms/disclaimer surfaces.

Do not include in MVP:
- Ratings.
- Subscriptions.
- Surge pricing.
- Community volunteer network.
- Native Bluetooth Garmin pairing.
- Complex route optimization.
- Multi-language support.

## Testing Plan

| Layer | Required Tests |
|---|---|
| Backend unit | Coordinate parser, pricing, state machines, dispatch filtering/ranking. |
| Backend integration | Auth, job creation, dispatch accept/timeout, Stripe webhook idempotency, Twilio webhook signature. |
| Database | Migration from empty database, PostGIS query behavior, constraints. |
| Web | Operator registration, online toggle, accept/decline, admin approval. |
| Mobile | Rider request flow, permissions denied, active job status. |
| End to end | App job loop, satellite fixture loop, no-operator escalation, payment success/failure. |

## Definition Of Done For Production Pilot

- All MVP acceptance criteria pass in staging.
- At least 10 Garmin message fixtures are covered by tests.
- Every external webhook stores raw event data and deduplicates by provider event/message ID where available.
- Admin can see all failed satellite, dispatch, and payment cases.
- Database backups are enabled and restore has been tested once.
- Terms, privacy policy, emergency disclaimer, and operator agreement have legal review.
- Operators have been manually onboarded and test jobs have been run in the launch area.

