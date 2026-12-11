# TrailRescue Build Plan And Progress Log

This file is the running implementation log for building TrailRescue from the planning docs.

## Current Status

Status: In progress

Started: 2026-06-20

## Active Goal

Finish Phase 1, Milestone 4A sign-off, then plan Milestone 4B:

- Milestone 3 closeout verified on 2026-12-10 and committed as the baseline (`5a3b9a8`).
- Milestone 4A is implemented and passes every automated gate (2026-12-11); the manual end-to-end run-through (below) is still outstanding.
- Milestone 4B candidate: verified rider satellite devices (`rider_satellite_contacts`) so verified senders can auto-dispatch, after collecting real Garmin inReach samples (ADR-0010).

## Next Milestone Plan

### Phase 1, Milestone 4A: Accepted Job Operations, Tracking, And Completion

Status: Implemented 2026-12-11; all automated gates pass; manual end-to-end run-through pending. TrailRescue has never been deployed, so rollout notes below apply to the first deployment.

Decisions made 2026-12-10/11 (ADR-0010): operator returns to `ONLINE` on completion; polling only; straight-line approximate ETA (no maps provider); `ACCEPTED -> ARRIVED` is allowed; satellite jobs wait for admin dispatch confirmation (no unattended auto-dispatch) and `OTHER` vehicles go only to fully equipped operators; rider sees operator location only when fresh, post-acceptance, rounded to about 100 m; operator sees rider contact only while the job is active; completion evidence/photos deferred.

User outcome:

- After an operator accepts a rescue, the rider can see operator progress, contact details, and latest location; the operator can move the job through en route, arrived, and completed; and admin/support can inspect the operational timeline. The marketplace loop must no longer stop at `ACCEPTED`.

Scope:

- Backend job lifecycle: `ACCEPTED -> EN_ROUTE -> ARRIVED -> COMPLETED`.
- Active job semantics include `EN_ROUTE` and `ARRIVED`; `COMPLETED` is not active.
- Assigned-operator-only progress and completion endpoints.
- Completion fields, status history, audit events, and atomic operator release behavior.
- Latest operator location surfaced to the assigned rider, assigned operator, and admin/support with stale-location handling.
- Rider mobile active-job states for accepted, en route, arrived, and completed, including operator contact, latest location freshness, retry states, and emergency-services copy.
- Operator web active-job navigation, progress actions, completion flow, and retry/error states.
- Admin/support job visibility for status timeline, assigned operator, latest location freshness, and completion data.
- Polling-first tracking and status updates unless WebSocket/SSE can be added without destabilizing the slice.

Non-goals:

- Stripe payment authorization/capture, payouts, invoices, refunds, or disputes.
- Route optimization, turn-by-turn navigation, and full historical route sharing.
- Operator mobile app.
- Ratings, subscriptions, surge pricing, community rescue, or dispatch fanout.
- Photos or completion evidence unless product/legal explicitly require them for this slice.
- Microservice extraction.

Assumptions:

- Backend remains the system of record for lifecycle, authorization, audit, dispatch, and operator availability.
- The current dirty worktree is not a release baseline; Milestone 3 must be reverified before Milestone 4A starts.
- Polling is acceptable for Milestone 4A if realtime transport adds risk.
- ETA is optional and only included if a maps provider, credentials, and rate-limit behavior are confirmed.
- Proposed default operator release rule: operator stays `BUSY` through accepted, en route, and arrived states, then returns to `ONLINE` on completion if still `BUSY`; product must confirm before implementation.

Acceptance criteria:

- Assigned operator can idempotently mark accepted jobs `EN_ROUTE`, `ARRIVED`, then `COMPLETED`.
- Backward or skipped invalid transitions return stable `409` errors (`ACCEPTED -> ARRIVED` is an allowed shortcut for nearby operators).
- Non-assigned operators and unrelated riders cannot read tracking or mutate job progress.
- Rider can cancel through accepted, en route, and arrived states with audited status history.
- Every progress and completion transition records status history and an audit event.
- Completion persists `completed_at` and completion notes; completed jobs disappear from rider/operator active-job APIs.
- Active-job queries and partial unique indexes include `EN_ROUTE` and `ARRIVED`.
- Operator latest location rejects invalid/future payloads and ignores stale updates without overwriting newer location.
- Rider mobile shows accepted, en route, arrived, and completed states with operator contact, latest location freshness, emergency-services copy, and retry states.
- Operator web shows navigation/contact/progress actions and completion form with retry/error states.
- Admin/support can inspect timeline, assigned operator, latest location freshness, and completion fields.
- ETA/provider failures, if ETA is included, do not fail lifecycle transitions.
- Backend tests cover authorization, lifecycle, idempotency, cancellation, active-job semantics, stale location, and completion release behavior.
- Release gate commands pass before claiming milestone completion.

Dependencies and decisions:

- Milestone 3 closeout gate: refresh `api:test`, `api:package`, Milestone 3 PostGIS satellite tests, web lint/build, mobile typecheck/config, and compose config.
- Product decision: whether valid satellite messages auto-dispatch with `OTHER` vehicle/situation values, require admin/manual recovery, or wait for real Garmin fixtures to support inference.
- Product/legal decision: completion evidence requirements and rider/operator copy.
- Architecture decision: polling-only versus WebSocket/SSE for Milestone 4A.
- Maps decision: provider/key availability and whether ETA belongs in Milestone 4A or a later Milestone 4B.

Prioritized tasks and owners:

1. M3 closeout and baseline decision - `project-manager`, `qa-engineer`, `release-engineer`
   - Verify the current worktree, refresh Milestone 3 evidence, identify stale docs/API claims, and decide whether Milestone 3 is closed or needs cleanup before Milestone 4A.
2. M4A product/API contract finalization - `product-manager`, `solution-architect`
   - Lock state labels, completion fields, operator availability rule, polling/realtime decision, tracking response shape, and admin visibility.
3. Backend lifecycle/schema slice - `backend-engineer`, reviewed by `solution-architect`
   - Add Flyway `V8` only; do not edit prior migrations.
   - Add `en_route_at`, `arrived_at`, `completed_at`, and completion notes as needed.
   - Recreate the active-job partial unique index to include `EN_ROUTE` and `ARRIVED`.
   - Extend transition handling with row locks, idempotent same-state retries, audit/history, cancellation rules, and completion atomicity.
4. Backend tracking/API slice - `backend-engineer`
   - Add `POST /v1/operator/jobs/{jobId}/en-route`, `/arrived`, and `/complete`.
   - Add tracking fields via `JobView` or `GET /v1/jobs/{jobId}/tracking`.
   - Enforce assigned-rider/operator visibility and non-assigned denial.
   - Surface latest operator location freshness and optional ETA safely.
5. Operator web slice - `web-engineer`
   - Add active-job navigation link, mark en route, mark arrived, complete, completion form, retry/error states, and timeline/status display.
6. Rider mobile slice - `mobile-engineer`
   - Add active-job states through completion, operator contact, latest operator location/freshness, and polling retry states.
7. Admin/support visibility slice - `web-engineer`, `backend-engineer`
   - Add admin job detail/timeline, assigned operator, latest location freshness, and completion fields. Keep admin override actions out unless separately scoped and audited.
8. QA/security/release review - `qa-engineer`, `security-reviewer`, `code-reviewer`, `release-engineer`
   - Validate state machine, auth boundaries, privacy, stale location behavior, migration rollout, observability, and release readiness.

Sequencing:

- Sequential: Milestone 3 closeout, product/API decisions, backend schema/lifecycle, frontend/mobile integration, QA/security/code review.
- Parallel after API contract is stable: operator web, rider mobile, and admin visibility can proceed against agreed API shapes.
- Parallel review: QA and security can review after implementation evidence is available; code review follows confirmed fixes.

High-risk decisions and mitigations:

- Expanding active-job indexes requires careful migration from existing active jobs; add an existing-data guard in Flyway.
- Completion release behavior affects operator availability and dispatch capacity; confirm product rule before implementation.
- Location privacy risk is high; expose latest assigned-operator point only by default and avoid full route history in Milestone 4A.
- Realtime can distract from lifecycle correctness; prefer polling unless implementation is low-risk.
- Satellite jobs currently default to `OTHER` values and may not auto-dispatch safely; decide manual/admin recovery versus inference before claiming closed-loop satellite dispatch.
- Docs currently describe APIs not implemented; docs must be corrected alongside the implemented contract.

Verification gates:

- `npm run api:test`
- `npm run api:package`
- Milestone 2 PostGIS dispatch tests with `TRAILRESCUE_POSTGIS_TEST_URL`
- Milestone 3 satellite PostGIS tests with `TRAILRESCUE_POSTGIS_TEST_URL`
- New Milestone 4A PostGIS/lifecycle/tracking integration tests
- `npm run web:lint`
- `npm run web:build`
- `npm run mobile:typecheck`
- `npm run mobile:config`
- `docker compose -f infra/docker-compose.yml config`
- Staging app-origin loop: rider request -> dispatch -> accept -> en route -> arrived -> complete.
- Staging satellite manual recovery loop remains operational.

Implementation evidence required before marking complete:

- Changed files list.
- Migrations added and migration validation result.
- Tests and commands run with pass/fail/skipped counts.
- Manual staging scenarios executed with dates and environment.
- Security/privacy review result.
- Remaining risks, or explicit none.
- `plan.md` and affected docs updated to match implemented behavior.

## Progress Log

### 2026-06-20

- Created architecture and developer planning docs under `docs/`.
- Confirmed local toolchain:
  - Java 25
  - Maven 3.9.11
  - Node 22
  - npm 10
- Started application scaffolding.

### 2026-06-23

- Added the backend authentication foundation:
  - rider and operator self-service registration
  - BCrypt password hashing
  - login with normalized case-insensitive email lookup
  - signed 15-minute JWT access tokens with role claims
  - persisted 30-day opaque refresh tokens
  - refresh-token rotation, reuse rejection, and row locking for concurrent refresh attempts
  - stateless bearer-token security for protected API routes
- Added JPA mappings and repositories for users, roles, riders, operators, and refresh tokens.
- Added Flyway migration `V2__refresh_tokens.sql`.
- Added stable validation and authentication error responses.
- Added backend integration coverage for registration, login, JWT authorization, refresh rotation, duplicate email, invalid credentials, and incomplete operator registration.
- Added logout with idempotent refresh-session revocation.
- Added one-time, one-hour password-reset tokens:
  - forgot-password responses do not disclose whether an account exists
  - reset tokens are hashed at rest and cannot be reused
  - a successful password reset revokes every active refresh session
  - reset delivery is behind a notifier interface; production email delivery remains to be connected
- Added rider profile and vehicle APIs:
  - retrieve and update rider contact/emergency-contact details
  - create, list, update, and delete rider vehicles
  - role isolation prevents operators from accessing rider endpoints
- Added operator profile, capability, and readiness APIs:
  - business profile updates
  - equipment/recovery capabilities, service distance, hourly rate, and currency
  - explicit readiness requirements for profile, capabilities, admin approval, and payments
  - operators cannot go online until every readiness requirement is met
- Added admin operator review APIs:
  - pending operator queue
  - approval and rejection decisions
  - rejection-reason validation
  - append-only audit events recording the admin actor, decision, reason, and operator
- Added Flyway migrations:
  - `V3__password_reset_tokens.sql`
  - `V4__operator_capability_details.sql`
- Expanded backend integration coverage to 12 tests across authentication, rider profiles/vehicles, operator readiness, authorization boundaries, and audited admin approval.

### 2026-06-24

- Connected password-reset delivery to Postmark:
  - production delivery is enabled through environment configuration
  - local development retains the explicit logging notifier
  - reset-link open and click tracking are disabled to avoid exposing reset tokens
  - provider failures preserve account-enumeration protection and remove undelivered tokens
- Connected the operator web portal:
  - operator registration, login, logout, forgot-password, and reset-password screens
  - persisted access/refresh session with automatic refresh-token rotation
  - business profile and recovery capability setup forms
  - readiness and approval status with guarded online/offline availability
  - local Vite API proxy for browser-to-API development
- Connected the rider mobile app:
  - rider registration, login, logout, and forgot-password screens
  - access and refresh tokens stored through Expo SecureStore
  - automatic refresh-token rotation for authenticated API requests
  - rider contact and emergency-contact profile setup
  - vehicle create, list, edit, and delete screens

### 2026-06-29

- Added Phase 1, Milestone 2 rescue dispatch loop:
  - app-origin rider rescue request creation with idempotency keys
  - persisted job state, status history, audit events, cancellation, and no-operator escalation
  - operator service zones, latest location, dispatch readiness, and PostGIS candidate matching
  - sequential dispatch offers with accept, decline, timeout, and dispatch-deadline behavior
  - operator web service-zone, location/readiness, offer, and active-job screens
  - rider mobile rescue request, location/manual fallback, active-job restore, status polling, and cancellation screens
- Removed the production JWT default secret; the API now fails closed without `TRAILRESCUE_JWT_SECRET` outside explicit local/test profiles.
- Restored durable operator web session persistence so refresh-token rotation survives browser reloads during active offers/jobs.

### 2026-08-04

- Started Phase 1, Milestone 3 satellite intake backend:
  - authenticated Twilio inbound SMS webhook using `X-Twilio-Signature`
  - replay-safe `MessageSid` deduplication
  - raw satellite message payload logging
  - coordinate parsing for URL query parameters, decimal coordinate pairs, and simple directional coordinate pairs
  - valid satellite SMS job creation linked to the raw message
  - failed-parse audit events and admin-visible satellite message list
  - admin manual job creation from failed satellite messages
  - satellite confirmation SMS on operator acceptance, with 160-character body limit
  - notification persistence and admin escalation on SMS delivery failure
- Added Flyway migration `V6__satellite_intake_parse_metadata.sql` for parse confidence and failed-parse queue indexing.
- Added Flyway migration `V7__notifications.sql` for outbound SMS delivery records.

### 2026-08-05

- Added the Phase 1, Milestone 3 admin satellite intake web screens:
  - ADMIN users now route to an admin console after login.
  - Admins can view failed or all inbound satellite SMS messages.
  - Admins can inspect raw message bodies, provider metadata, parse errors, parse confidence, parsed coordinates, and linked job IDs.
  - Admins can create manual rescue jobs from unlinked satellite messages with reviewed coordinates, vehicle type, situation type, and notes.

## Implementation Checklist

- [x] Create monorepo folder structure.
- [x] Create Spring Boot API project.
- [x] Add API health endpoint.
- [x] Add baseline domain packages.
- [x] Add Flyway baseline migration.
- [x] Add Docker Compose for Postgres/PostGIS.
- [x] Create React web dashboard shell.
- [x] Create Expo mobile shell.
- [x] Add root developer commands.
- [x] Run backend tests/build.
- [x] Run frontend install/build checks if dependencies are available.

### Phase 1, Milestone 1

- [x] Add rider and operator registration.
- [x] Add email/password login.
- [x] Add JWT access tokens and role claims.
- [x] Add persisted rotating refresh-token sessions.
- [x] Protect non-public API routes with bearer authentication.
- [x] Add auth integration tests.
- [x] Add logout and refresh-session revocation.
- [x] Add forgot/reset password flow.
- [x] Add rider profile and vehicle APIs.
- [x] Add operator profile, capability, and readiness APIs.
- [x] Add admin operator approval/rejection with audit events.
- [x] Add operator web registration/login/profile screens.
- [x] Add rider mobile registration/login/profile/vehicle screens.

### Phase 1, Milestone 2

- [x] Add rescue request persistence and app-origin creation API.
- [x] Add the rescue job state machine and guarded transitions.
- [x] Add operator service zones and location data.
- [x] Add capability/service-zone candidate matching and ranking.
- [x] Add dispatch offers with accept, decline, and timeout behavior.
- [x] Add no-operator escalation records.
- [x] Add operator web offer and active-job screens.
- [x] Add rider mobile rescue-request and job-status screens.

### Phase 1, Milestone 3

- [x] Add Twilio inbound SMS webhook.
- [x] Add Twilio signature validation.
- [x] Add raw satellite message log.
- [x] Add coordinate parser with fixtures.
- [x] Add satellite job creation for valid coordinate messages.
- [x] Add SMS confirmation on operator acceptance.
- [x] Add admin failed-parse review API.
- [x] Add admin satellite message log web screen.
- [x] Add failed parse detail and manual job creation web screen.

### Phase 1, Milestone 4A

- [x] Add Flyway `V8` (progress timestamps, completion notes, active-job index), `V9` (sender index), `V10` (escalation resolution).
- [x] Add `EN_ROUTE`, `ARRIVED`, `COMPLETED` transitions with idempotent retries, history, and audit.
- [x] Add operator en-route, arrived, and complete endpoints; release operator to `ONLINE` on completion/cancel.
- [x] Extend rider/operator cancellation through `ARRIVED`.
- [x] Add rider tracking (operator name, phone, approximate location, freshness, straight-line ETA) with privacy limits.
- [x] Add admin job list/detail with timeline, dispatch confirmation, and cancel.
- [x] Add admin escalation list/resolve and satellite job recreation after operator cancel.
- [x] Add per-sender satellite limits (`HELD` messages) and SMS-after-commit delivery with Twilio timeouts.
- [x] Fix accept/cancel lock-order deadlock; map lock failures to `409 CONCURRENT_UPDATE`.
- [x] Add operator web progress, completion, cancel, and 30-second location sharing.
- [x] Add admin web escalations, awaiting-dispatch queue, job detail/timeline, dispatch, and cancel.
- [x] Add rider mobile en route/arrived/completed states, operator contact, approximate location, ETA, and cancel.
- [ ] Manual end-to-end run-through: rider request -> dispatch -> accept -> en route -> arrived -> complete; satellite SMS -> admin dispatch -> accept -> operator cancel -> escalation -> recreate.
- [ ] Device checks on iOS/Android (call and map links, banner layout, background/foreground polling).

## Verification Log

### 2026-06-20

- `npm install` completed for the workspace.
- `npm --workspace apps/web run build` passed.
- `npm --workspace apps/mobile exec tsc -- --noEmit` passed.
- `mvn -f apps/api/pom.xml test` passed after correcting the Spring Boot parent version from the generated `4.1.0.RELEASE` value to the Maven Central artifact version `4.1.0`.
- PostGIS compose config is valid.
- Local PostGIS startup initially collided with an existing service on host port `5432`; compose was changed to publish Postgres on host port `55432`.
- Web dashboard dev server started at `http://localhost:5173/`.
- PostGIS container started successfully on host port `55432`.
- Spring API started successfully at `http://localhost:8080/`.
- `GET http://localhost:8080/v1/health` returned `UP`.
- `GET http://localhost:8080/actuator/health` returned `UP`.
- npm reported 10 moderate vulnerabilities from the generated dependency tree. These were not auto-fixed because `npm audit fix --force` may introduce breaking changes; review them before release hardening.

### 2026-06-23

- `mvn -f apps/api/pom.xml test` passed: 5 tests, 0 failures.
- Flyway validated and migrated the local PostgreSQL 17/PostGIS database from schema version 1 to version 2.
- Hibernate schema validation passed against PostgreSQL after aligning fixed-length refresh-token hash mappings.
- The API started successfully with PostgreSQL at `http://localhost:8080/`.
- A real `POST /v1/auth/register` rider request returned access and refresh tokens.
- `GET http://localhost:8080/v1/health` returned `UP`.
- The API process was stopped after verification; the local PostGIS container remains running on host port `55432`.
- `mvn -f apps/api/pom.xml test` passed after the profile/admin additions: 12 tests, 0 failures.
- Flyway validated all four migrations and migrated the local PostgreSQL 17/PostGIS schema from version 2 to version 4.
- Hibernate schema validation passed against PostgreSQL after aligning the fixed-length operator currency mapping.
- The API started successfully against PostgreSQL at `http://localhost:8080/`.
- A real rider registration followed by authenticated `GET /v1/rider/profile` returned the persisted rider profile and an empty vehicle list.
- The verification API process was configured with a timeout and stopped automatically; the local PostGIS container remains running on host port `55432`.

### 2026-06-24

- `mvn -f apps/api/pom.xml test` passed: 15 tests, 0 failures.
- Postmark request construction, token-link tracking protection, API rejection handling, and non-disclosing delivery failures are covered by tests.
- `npm --workspace apps/web run build` passed.
- `npm --workspace apps/web run lint` passed.
- `npm --workspace apps/mobile exec tsc -- --noEmit` passed.
- `npx expo config --type public` resolved the Expo SDK 56 configuration and `expo-secure-store` plugin.
- The Expo SecureStore package install completed, but Expo's automatic plugin step failed because its bundled CLI could not load `autoAddConfigPlugins.js`; the standard plugin entry was added manually and validated by `expo config`.
- The web production build passed again after npm re-hoisted the workspace dependencies.

### 2026-06-29

- `npm run api:test` passed: 24 tests, 0 failures, 4 skipped PostGIS tests when `TRAILRESCUE_POSTGIS_TEST_URL` is not set.
- `npm run api:package` passed: 24 tests, 0 failures, 4 skipped PostGIS tests, and the API jar was built.
- `TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_m2_verify mvn -f apps/api/pom.xml -Dtest=Milestone2PostgisIntegrationTests test` passed: 4 tests, 0 failures, 0 skipped, and migrated an empty PostGIS database to Flyway version 5.
- `npm run web:lint` passed.
- `npm run web:build` passed.
- `npm run mobile:typecheck` passed.
- `npm run mobile:config` passed.
- `docker compose -f infra/docker-compose.yml config` passed.
- `git diff --check` passed.
- QA review found one release-blocking web session persistence defect; it was fixed and reverified.
- Security review found one release-blocking backend JWT default-secret defect; it was fixed and reverified.

### 2026-08-04

- `npm run api:test` passed: 31 tests, 0 failures, 8 skipped PostGIS-gated tests when `TRAILRESCUE_POSTGIS_TEST_URL` is not set.
- `TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_m3_verify mvn -f apps/api/pom.xml -Dtest=SatelliteIntakePostgisIntegrationTests test` passed: 4 tests, 0 failures, 0 skipped, and Flyway validated schema version 6.
- `npm run api:package` passed: 31 tests, 0 failures, 8 skipped PostGIS-gated tests, and the API jar was built.
- `npm run api:test` passed after SMS confirmation additions: 34 tests, 0 failures, 10 skipped PostGIS-gated tests when `TRAILRESCUE_POSTGIS_TEST_URL` is not set.
- `TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_m3_verify mvn -f apps/api/pom.xml -Dtest=SatelliteIntakePostgisIntegrationTests test` passed after notification additions: 6 tests, 0 failures, 0 skipped, and Flyway validated schema version 7.
- `npm run api:package` passed after notification additions: 34 tests, 0 failures, 10 skipped PostGIS-gated tests, and the API jar was built.

### 2026-08-05

- `npm run web:lint` passed.
- `npm run web:build` passed.
- `git diff --check` passed.

### 2026-12-10 (Milestone 3 closeout refresh)

- `docker compose -f infra/docker-compose.yml config` passed.
- `TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_test npm run api:test` passed: 34 tests, 0 failures, 0 skipped (includes Milestone 2 dispatch PostGIS suite: 4 tests, and Milestone 3 satellite PostGIS suite: 6 tests).
- `npm run api:package` with the same PostGIS URL passed: 34 tests, 0 failures, 0 skipped, jar built.
- `npm run web:lint` and `npm run web:build` passed.
- `npm run mobile:typecheck` and `npm run mobile:config` passed.
- Local JDK is 25; the project targets Java 21 and built without issue.

### 2026-12-11 (Milestone 4A)

- `TRAILRESCUE_POSTGIS_TEST_URL=jdbc:postgresql://localhost:55432/trailrescue_test npm run api:package` passed: 76 tests, 0 failures, 0 skipped (Milestone 4A suite 11, Milestone 4A concurrency suite 6, satellite suite 18, Milestone 2 suite 4, ETA tests 9, plus existing suites).
- `npm run web:lint`, `npm run web:build`, `npm run mobile:typecheck`, `npm run mobile:config`, `docker compose -f infra/docker-compose.yml config`, and `git diff --check` passed.
- QA, security, and final code reviews ran on 2026-12-10/11; all confirmed findings were fixed and reverified. Web and mobile have no automated test harness, so client behavior is covered only by type/lint/build checks until the manual run-through.
- V8 was migrated over seeded Milestone 3 data and its duplicate-active-job guard was exercised in a scratch database by QA.

## Notes And Decisions

- Backend will start as a modular monolith under `apps/api`.
- Web operator/admin dashboard will live under `apps/web`.
- Rider mobile app will live under `apps/mobile`.
- Shared generated API client and design tokens can be added under `packages/` after the first OpenAPI contract exists in code.
- Password-reset delivery uses the logging notifier by default for local development. Set `TRAILRESCUE_EMAIL_PROVIDER=postmark` and configure the Postmark variables in `.env.example` for production delivery.
- Local API development runs with the explicit `local` Spring profile; staging and production must set a high-entropy `TRAILRESCUE_JWT_SECRET`.
- Phase 1, Milestone 2 PostGIS dispatch tests require `TRAILRESCUE_POSTGIS_TEST_URL`; CI/release gates should provision PostGIS so these tests do not silently skip.
- Phase 1, Milestone 3 satellite PostGIS tests also require `TRAILRESCUE_POSTGIS_TEST_URL`.
- Satellite-origin valid-coordinate jobs use `OTHER` vehicle and situation values and wait in the admin awaiting-dispatch queue (`POST /v1/admin/jobs/{jobId}/dispatch`); an `OTHER` vehicle is offered only to fully equipped operators. Inbound senders are limited per sender (`trailrescue.satellite.*`). Verified-sender auto-dispatch is planned for Milestone 4B (ADR-0010).
- Twilio inbound SMS requires `TRAILRESCUE_TWILIO_AUTH_TOKEN`; a missing token causes signature validation to reject webhook requests.
- Milestone 4A open follow-ups (not blockers while undeployed): no outbox sweeper for SMS left `PENDING`/`SENDING` after a crash; after-commit Twilio sends run on the request thread (up to about 15 s when Twilio is slow); held follow-up messages from a sender with an open job raise no alert; jobs waiting for admin dispatch have no deadline or alert; `LoggingSatelliteSmsSender` logs phone numbers and bodies and must never be the production provider; no web/mobile automated tests.
- Twilio outbound SMS uses the logging sender by default. Set `TRAILRESCUE_TWILIO_SMS_PROVIDER=twilio`, `TRAILRESCUE_TWILIO_ACCOUNT_SID`, `TRAILRESCUE_TWILIO_AUTH_TOKEN`, and `TRAILRESCUE_TWILIO_FROM_NUMBER` for real delivery.
