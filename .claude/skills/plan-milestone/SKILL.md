---
name: plan-milestone
description: Plan the next TrailRescue milestone with the product, project, and architecture agents. Planning only, no implementation.
argument-hint: [optional focus or milestone name]
disable-model-invocation: true
---

Plan the next TrailRescue milestone. Extra focus from the user, if any: $ARGUMENTS

1. Run the `product-manager`, `project-manager`, and `solution-architect` agents in parallel. Have each inspect plan.md and the relevant docs and code.
2. Wait for all three, then give their results to the `delivery-lead` agent to consolidate a prioritized milestone with acceptance criteria, dependencies, risks, owners, and verification gates.

Present the consolidated plan. Do not implement anything, and do not edit plan.md unless the user asks.

## Operating constraints

- Run read-heavy analysis and reviews in parallel (several Agent calls in one message).
- Never let two agents edit the same files or API contract at the same time.
- Keep production actions behind explicit user approval.
- Treat agent output as evidence to verify, not as automatic approval.
- Follow AGENTS.md: report every check run with its result, and every check skipped with the reason.
