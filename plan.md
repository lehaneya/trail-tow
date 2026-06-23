# TrailRescue Build Plan And Progress Log

This file is the running implementation log for building TrailRescue from the planning docs.

## Current Status

Status: In progress

Started: 2026-06-20

## Active Goal

Continue Phase 1, Milestone 1:

- complete rider and operator profile APIs
- add rider vehicle management
- add operator capabilities and readiness checks
- add admin operator approval with audit events
- connect the web and mobile login/registration flows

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
- [ ] Add logout and refresh-session revocation.
- [ ] Add forgot/reset password flow.
- [ ] Add rider profile and vehicle APIs.
- [ ] Add operator profile, capability, and readiness APIs.
- [ ] Add admin operator approval/rejection with audit events.
- [ ] Add operator web registration/login/profile screens.
- [ ] Add rider mobile registration/login/profile/vehicle screens.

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

## Notes And Decisions

- Backend will start as a modular monolith under `apps/api`.
- Web operator/admin dashboard will live under `apps/web`.
- Rider mobile app will live under `apps/mobile`.
- Shared generated API client and design tokens can be added under `packages/` after the first OpenAPI contract exists in code.
