---
name: feature
description: Deliver a TrailRescue feature end to end with the project agent team (product, architecture, engineering, QA, security, review).
argument-hint: <feature description>
disable-model-invocation: true
---

Manage this feature with the TrailRescue agent team: $ARGUMENTS

1. Run the `product-manager` and `solution-architect` agents in parallel to define acceptance criteria and the technical design. Wait for both.
2. Give both results to the `delivery-lead` agent to consolidate a task plan with owners.
3. Run only the engineers the plan needs (`backend-engineer`, `web-engineer`, `mobile-engineer`). Run them one after another when their files overlap; the backend contract usually comes first.
4. After implementation, run `qa-engineer` and `security-reviewer` in parallel.
5. Send confirmed defects back to the owning engineer, then rerun verification.
6. Run `code-reviewer` on the final diff.

Finish with one consolidated report: delivered scope, changed files, commands and results, unresolved risks, documentation updates, and release readiness. Do not deploy, commit, or push.

## Operating constraints

- Run read-heavy analysis and reviews in parallel (several Agent calls in one message).
- Never let two agents edit the same files or API contract at the same time.
- Keep production actions behind explicit user approval.
- Treat agent output as evidence to verify, not as automatic approval.
- Follow AGENTS.md: report every check run with its result, and every check skipped with the reason.
