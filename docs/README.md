# TrailRescue Developer Planning Docs

This folder turns `trail-rescue-app-plan.md` into an implementation-ready plan for the first engineering team.

## Document Map

- [01 Architecture Plan](01-architecture-plan.md): target system architecture, service boundaries, technology decisions, deployment model, and core workflows.
- [02 Implementation Roadmap](02-implementation-roadmap.md): phased delivery plan, milestones, staffing assumptions, and definition of done.
- [03 Domain And Data Model](03-domain-and-data-model.md): domain entities, state machines, database guidance, and indexing strategy.
- [04 API Contract](04-api-contract.md): initial REST, webhook, and realtime API shape for backend and frontend developers.
- [05 UI Product Plan](05-ui-product-plan.md): recommended web and mobile UI approach, screen inventory, design system, and usability rules.
- [06 Integrations Security Ops](06-integrations-security-ops.md): Twilio, Garmin MapShare, Stripe, maps, notifications, security, observability, and incident handling.
- [07 Decision Log](07-decision-log.md): architectural decisions and rationale.
- [08 Reference Links](08-reference-links.md): official documentation links for the recommended stack.

## Recommended Build Shape

Use a single repository with separate apps:

```text
trail-rescue/
  apps/
    api/                 Spring Boot backend
    web/                 React operator/admin dashboard
    mobile/              Expo React Native rider app
  packages/
    api-client/          Generated TypeScript client from OpenAPI
    shared-types/        Shared DTO schemas if useful
    design-tokens/       Colors, spacing, typography, icon rules
  infra/
    docker-compose.yml
    db/
      migrations/
  docs/
```

The backend should own business rules, dispatch, payment state, authorization, and integration reliability. The clients should be thin, predictable interfaces over backend APIs.

## First Engineering Priorities

1. Prove the rescue loop end to end before polishing secondary features.
2. Validate Garmin MapShare message formats with real device samples before promising satellite reliability.
3. Build dispatch and payment state machines explicitly. Do not hide them in controller logic.
4. Treat operator onboarding, document approval, and no-operator escalation as MVP requirements because they control trust and liability.
5. Keep admin tools in the first release. A human fallback is required for failed satellite parses, missing operators, and payment exceptions.
