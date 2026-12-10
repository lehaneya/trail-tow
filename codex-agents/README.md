# TrailRescue Codex Agents

The executable project-scoped agent definitions are stored in `.codex/agents/`, which is the location Codex loads from the repository. This directory contains the reusable operating playbook.

Claude Code versions of these agents and workflows live in `.claude/agents/` and `.claude/skills/` (`/feature`, `/plan-milestone`, `/release-check`, `/incident`).

## Agent Team

| Agent | Responsibility | Default behavior |
|---|---|---|
| `delivery-lead` | Coordinates a change across the full lifecycle | Plans and consolidates evidence |
| `product-manager` | Scope, flows, priorities, acceptance criteria | Read-only |
| `project-manager` | Milestones, dependencies, status, risks | Read-only |
| `solution-architect` | Cross-stack design, APIs, data, rollout | Read-only |
| `backend-engineer` | Spring Boot, Postgres/PostGIS, Flyway | Can implement |
| `web-engineer` | React/Vite operator and admin portal | Can implement |
| `mobile-engineer` | Expo rider application | Can implement |
| `qa-engineer` | Automated and end-to-end verification | Can implement tests |
| `security-reviewer` | Security and privacy review | Read-only |
| `code-reviewer` | Correctness and regression review | Read-only |
| `release-engineer` | CI/CD, environments, observability, rollback | Can implement; no implicit deploy |

## Feature Workflow

Use this prompt from the repository root:

```text
Manage this feature with the TrailRescue agent team: <feature>.

First spawn product-manager and solution-architect in parallel to define acceptance criteria and the technical design. Wait for both. Then have delivery-lead consolidate a task plan.

Spawn only the required backend-engineer, web-engineer, and mobile-engineer agents. Keep overlapping file ownership sequential. After implementation, spawn qa-engineer and security-reviewer in parallel. Give confirmed defects back to the owning engineer, rerun verification, then spawn code-reviewer.

Finish with one consolidated report: delivered scope, changed files, commands and results, unresolved risks, documentation updates, and release readiness. Do not deploy.
```

## Planning Workflow

```text
Plan the next TrailRescue milestone with subagents. Spawn product-manager, project-manager, and solution-architect in parallel. Have them inspect plan.md and the relevant docs and code. Wait for all three, then use delivery-lead to consolidate a prioritized milestone with acceptance criteria, dependencies, risks, owners, and verification gates. Do not implement.
```

## Release Workflow

```text
Assess this TrailRescue revision for release. Spawn qa-engineer, security-reviewer, code-reviewer, and release-engineer in parallel. Do not edit or deploy during the first pass. Wait for all agents, consolidate release blockers and non-blockers, and propose the smallest remediation plan. Only implement fixes after I approve them. Production deployment always requires a separate explicit instruction.
```

## Incident Workflow

```text
Investigate this TrailRescue incident with parallel subagents: <incident details>.

Spawn one backend-engineer for logs and server behavior, one qa-engineer for reproduction, one security-reviewer for abuse or data-exposure risk, and one release-engineer for environment and rollback evidence. Keep all work read-only. Wait for all results, then have delivery-lead produce a timeline, likely cause, confidence level, containment options, recovery plan, and follow-up actions. Do not change production.
```

## Operating Constraints

- Parallelize read-heavy analysis and reviews.
- Avoid concurrent edits to the same files or API contract.
- Keep production actions behind explicit user approval.
- Close completed agent threads before starting a large new batch.
- Treat agent output as evidence to verify, not as automatic approval.
