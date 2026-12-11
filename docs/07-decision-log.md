# 07 Decision Log

## ADR-0001: Start With A Modular Monolith

Status: Accepted

Decision:
- Build one Spring Boot backend with internal modules instead of separate microservices.

Rationale:
- MVP complexity is in business workflow and integrations, not independent service scaling.
- A modular monolith is easier to test, deploy, observe, and change for a small team.
- Module boundaries can become services later if volume or ownership requires it.

## ADR-0002: Use Java 21 And Current Spring Boot

Status: Accepted

Decision:
- Use Java 21 as the runtime baseline.
- Start on the current Spring Boot 4.1.x line for a new app unless a required dependency blocks it.

Rationale:
- Java 21 is a stable LTS choice.
- Current Spring Boot supports modern Spring Framework, security, observability, and Java compatibility.
- Starting a new app on an older major version creates upgrade work before launch.

## ADR-0003: Use PostgreSQL With PostGIS

Status: Accepted

Decision:
- Use PostgreSQL as the primary database and PostGIS for geospatial storage and search.

Rationale:
- Dispatch depends on points, service polygons, containment, and nearest-neighbor lookup.
- Keeping geospatial matching in the database makes results auditable and testable.

## ADR-0004: Use Expo React Native For Mobile

Status: Accepted

Decision:
- Build the rider mobile app with Expo React Native and TypeScript.

Rationale:
- The product needs iOS and Android.
- Expo reduces native setup burden and supports app-store deployment workflows.
- React Native keeps the mobile stack close to the React web dashboard skill set.

## ADR-0005: Use A Dedicated React Web Dashboard

Status: Accepted

Decision:
- Build operator/admin dashboards as a React + Vite web app, not only as Expo web output.

Rationale:
- Operator/admin workflows need dense tables, document review, maps, forms, and triage queues.
- A web-first React app is simpler for dashboard ergonomics.
- Shared TypeScript API clients still reduce duplicate work.

## ADR-0006: Treat Satellite Intake As A First-Class Job Origin

Status: Accepted

Decision:
- Satellite-origin requests create normal jobs after parsing and enter the same dispatch engine as app-origin jobs.

Rationale:
- Separate flows would duplicate dispatch, notification, and admin logic.
- A unified job model makes reporting and operations clearer.

## ADR-0007: Include Admin Operations In MVP

Status: Accepted

Decision:
- Build admin tools for operator approval, satellite logs, failed parse review, no-operator escalation, and manual dispatch in MVP.

Rationale:
- The system will fail in real-world edge cases.
- A safety-adjacent marketplace cannot silently drop requests.
- Manual operations let the pilot work before every automation is perfect.

## ADR-0008: Use Stripe Connect Express For Operator Payouts

Status: Accepted

Decision:
- Use Stripe Connect Express for operator onboarding and payouts.

Rationale:
- TrailRescue is a marketplace with money moving from riders to operators.
- Express reduces the amount of payout onboarding and identity tooling TrailRescue must build.

## ADR-0009: One Operator Offer At A Time For MVP

Status: Accepted

Decision:
- Dispatch offers one job to one operator at a time with a short timeout.

Rationale:
- Easier to reason about acceptance, cancellation, and rider messaging.
- Avoids double-acceptance race conditions during the pilot.
- Can evolve to batched or broadcast offers later.


## ADR-0010: Milestone 4A Job Progress, Tracking, And Satellite Dispatch

Status: Accepted (2026-12-10)

Decision:
- Job lifecycle after acceptance is `ACCEPTED -> EN_ROUTE -> ARRIVED -> COMPLETED`; `ACCEPTED -> ARRIVED` is allowed for operators who are already nearby.
- On completion or cancellation, a `BUSY` assigned operator returns to `ONLINE` automatically.
- Clients poll for status and tracking; realtime transport is deferred.
- Rider ETA is a straight-line estimate (haversine distance / configurable assumed speed), labelled approximate. No maps provider in Milestone 4A.
- Riders see the operator's latest location only while the job is active, only when fresh and captured after acceptance, rounded to about 100 m. Operators see rider contact details only while the job is active.
- Satellite-origin jobs with `OTHER` vehicle/situation are dispatched only after an admin confirms, and an `OTHER` vehicle is offered only to fully equipped operators. Inbound senders are rate limited per sender.

Rationale:
- Security review showed the Twilio signature proves Twilio relayed a message, not who sent it, so unattended auto-dispatch would let anyone send operators to an arbitrary location.
- Verified rider satellite devices (`rider_satellite_contacts`) are planned for Milestone 4B, after real Garmin samples confirm that the sending number is stable per device; verified senders can then auto-dispatch.
