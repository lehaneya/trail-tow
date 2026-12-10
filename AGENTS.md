# TrailRescue Agent Guide

## Repository

TrailRescue is a safety-sensitive rescue marketplace implemented as:

- `apps/api`: Java 21, Spring Boot, Maven, PostgreSQL/PostGIS, Flyway.
- `apps/web`: React, TypeScript, Vite operator/admin portal.
- `apps/mobile`: Expo and React Native rider application.
- `infra`: local and deployment infrastructure.
- `docs`: architecture, API, product, security, and decision records.
- `plan.md`: current implementation status and active milestone.

Read `plan.md` first, then only the documents relevant to the current task. Treat the backend as the system of record for authorization, dispatch, payment, and state transitions.

## Working Rules

- Inspect `git status --short` before editing. Preserve unrelated user changes.
- Keep changes scoped to the requested outcome. Do not refactor adjacent code without a concrete need.
- Never commit secrets, tokens, credentials, private keys, production endpoints, or real personal/location data.
- Do not deploy, merge, commit, push, destroy infrastructure, or mutate shared/production systems unless the user explicitly requests it.
- Use Flyway migrations for schema changes. Do not edit an already-applied migration.
- Record audit events for safety-critical state changes and admin overrides.
- Make provider webhooks authenticated, idempotent, replay-safe, and observable.
- Update `plan.md` only when implementation and verification evidence support the status change.

## Verification Commands

Run the narrowest relevant checks first. Before release readiness, run all applicable checks:

```bash
npm run api:test
npm run api:package
npm run web:lint
npm run web:build
npm run mobile:typecheck
npm run mobile:config
docker compose -f infra/docker-compose.yml config
```

Do not claim a check passed unless it was run successfully. Report skipped checks and the reason.

## Definition of Done

A change is done only when:

- acceptance criteria are satisfied;
- authorization, validation, failure, and retry behavior are handled;
- automated tests cover the material behavior;
- relevant build, lint, type, and configuration checks pass;
- schema, rollout, observability, and rollback implications are documented;
- security and final code review have no unresolved release-blocking findings;
- `plan.md` and affected docs match the implemented behavior.

## Custom Agents

Project agents are defined in `.codex/agents/`. Codex spawns agents only when explicitly asked. Use the orchestration prompts in `codex-agents/README.md`.

Claude Code equivalents live in `.claude/agents/` (same names) and `.claude/skills/` (`/feature`, `/plan-milestone`, `/release-check`, `/incident`). Keep the Codex and Claude agent definitions in sync. Agents run only when the user asks.
