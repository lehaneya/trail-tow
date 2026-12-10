---
name: release-check
description: Assess the current TrailRescue revision for release readiness with QA, security, code review, and release engineering agents.
argument-hint: [optional revision, branch, or scope]
disable-model-invocation: true
---

Assess this TrailRescue revision for release. Scope from the user, if any: $ARGUMENTS

1. Run the `qa-engineer`, `security-reviewer`, `code-reviewer`, and `release-engineer` agents in parallel. Tell each this first pass is read-only: no edits, no deploys.
2. Wait for all four. Consolidate release blockers and non-blockers, and propose the smallest remediation plan.
3. Implement fixes only after the user approves them.

Production deployment always needs a separate, explicit instruction from the user.

## Operating constraints

- Run read-heavy analysis and reviews in parallel (several Agent calls in one message).
- Never let two agents edit the same files or API contract at the same time.
- Keep production actions behind explicit user approval.
- Treat agent output as evidence to verify, not as automatic approval.
- Follow AGENTS.md: report every check run with its result, and every check skipped with the reason.
