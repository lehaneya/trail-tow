# TrailRescue Build Plan And Progress Log

This file is the running implementation log for building TrailRescue from the planning docs.

## Current Status

Status: In progress

Started: 2026-06-20

## Active Goal

Start Phase 1, Milestone 2:

- add app-origin rescue request creation and the job state machine
- add operator service zones, capability matching, and candidate ranking
- add dispatch offers with accept, decline, timeout, and escalation behavior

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

- [ ] Add rescue request persistence and app-origin creation API.
- [ ] Add the rescue job state machine and guarded transitions.
- [ ] Add operator service zones and location data.
- [ ] Add capability/service-zone candidate matching and ranking.
- [ ] Add dispatch offers with accept, decline, and timeout behavior.
- [ ] Add no-operator escalation records.
- [ ] Add operator web offer and active-job screens.
- [ ] Add rider mobile rescue-request and job-status screens.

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

## Notes And Decisions

- Backend will start as a modular monolith under `apps/api`.
- Web operator/admin dashboard will live under `apps/web`.
- Rider mobile app will live under `apps/mobile`.
- Shared generated API client and design tokens can be added under `packages/` after the first OpenAPI contract exists in code.
- Password-reset delivery uses the logging notifier by default for local development. Set `TRAILRESCUE_EMAIL_PROVIDER=postmark` and configure the Postmark variables in `.env.example` for production delivery.
