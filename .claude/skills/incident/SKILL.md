---
name: incident
description: Investigate a TrailRescue incident read-only with parallel engineering, QA, security, and release agents.
argument-hint: <incident details>
disable-model-invocation: true
---

Investigate this TrailRescue incident: $ARGUMENTS

1. Run these agents in parallel, all read-only (tell each not to edit files or touch any environment):
   - `backend-engineer`: logs and server behavior
   - `qa-engineer`: reproduction
   - `security-reviewer`: abuse or data-exposure risk
   - `release-engineer`: environment and rollback evidence
2. Wait for all four, then give their results to the `delivery-lead` agent to produce a timeline, likely cause, confidence level, containment options, recovery plan, and follow-up actions.

Do not change production.

## Operating constraints

- Run read-heavy analysis and reviews in parallel (several Agent calls in one message).
- Never let two agents edit the same files or API contract at the same time.
- Keep production actions behind explicit user approval.
- Treat agent output as evidence to verify, not as automatic approval.
- Follow AGENTS.md: report every check run with its result, and every check skipped with the reason.
