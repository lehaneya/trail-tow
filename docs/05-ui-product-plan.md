# 05 UI Product Plan

## UI Recommendation

Use two React/TypeScript clients:

1. `apps/mobile`: Expo React Native for the rider app on iOS and Android.
2. `apps/web`: React + Vite for operator and admin web dashboards.

This is better than forcing one UI to serve every workflow. The rider experience is mobile-first, urgent, location-heavy, and permission-heavy. The operator/admin experience is desktop-friendly, table/form-heavy, and needs efficient review tools.

Use shared API clients, validation schemas where practical, and design tokens. Do not force shared visual components across native and web until there is a clear payoff.

## Product UX Principles

- In distress flows, reduce decisions. Show one primary action per screen.
- Use plain status language: looking, offered, accepted, en route, arrived, completed.
- Never imply TrailRescue is emergency services.
- Make location confidence visible when it matters.
- Give operators enough context before accepting: distance, vehicle, situation, notes, map, countdown.
- Admin screens should optimize for triage, not beauty.

## Design System Direction

Visual tone:
- outdoors-capable and operational, not playful or luxury
- high contrast
- strong map presence
- restrained color palette
- clear danger/warning/success states

Suggested tokens:

```text
primary: trail green
accent: rescue orange
danger: red
warning: amber
success: green
neutral: slate/gray
background: near-white for web, white/dark map overlays for mobile
```

Typography:
- Web: system UI or Inter.
- Mobile: platform default or Inter through Expo if desired.
- Avoid tiny text in rescue flows.

Iconography:
- Use lucide-react on web.
- Use lucide-react-native or Expo vector icons on mobile.
- Use icons for map, phone, navigation, payment, alert, documents, and status.

## Mobile App Screen Inventory

### Public/Auth

- Welcome/sign in
- Create account
- Email verification required
- Forgot password

### Rider Home

Primary content:
- current location card or map preview
- large `Request Rescue` button
- active job banner if a job is open
- profile/payment readiness indicators

### Request Rescue

Steps:
1. Location confirm
   - GPS detected
   - accuracy shown
   - drag pin/manual coordinates
2. Vehicle
   - use saved vehicle or quick type selector
3. Situation
   - stuck, mechanical, crash/rollover, flat, fuel, other
   - optional notes
   - optional photos
4. Payment/estimate
   - show estimate if operator/rate can be determined
   - show clear note for satellite/post-rescue payment exception
5. Confirm request

### Active Job

States:
- Looking for operator
- Operator offered/awaiting acceptance
- Accepted
- En route
- Arrived
- Completed/payment
- No operator available
- Cancelled

Content:
- map with rider/operator pins
- ETA
- operator name and phone once accepted
- status timeline
- call operator
- cancel job with reason

### Profile

- personal info
- vehicles
- payment method
- inReach setup
- emergency contact
- job history
- legal/disclaimer links

### inReach Setup Guide

Keep this as a practical checklist:
- add TrailRescue SMS number/email as contact
- save preset message
- send a test message before trip
- show expected confirmation format
- explain TrailRescue is not 911

## Operator Web Screen Inventory

### Operator Onboarding

- Create business account
- Business details
- Upload business/insurance documents
- Capabilities
- Service zone map drawing
- Stripe Connect onboarding
- Approval pending state

### Operator Dashboard

Primary layout:
- top bar with online/offline toggle
- readiness checklist
- active job panel
- incoming offer modal/panel
- map and recent jobs

Incoming offer must show:
- 2-minute countdown
- rider location map
- distance/ETA
- vehicle type
- situation
- notes/photo thumbnails
- accept and decline actions

### Active Job

- map with route/navigation link
- rider contact
- satellite-origin marker if applicable
- job timeline
- mark en route, arrived, complete
- completion price/notes/photos

### Earnings

- completed jobs
- gross fee
- platform fee
- payout status
- Stripe dashboard link

### Settings

- profile
- capabilities
- service zones
- documents
- notification preferences

## Admin Web Screen Inventory

### Admin Home

Triage queues:
- pending operators
- failed satellite parses
- no-operator escalations
- failed payment cases
- failed notification cases

### Operator Approval

- document viewer
- profile/capability summary
- service-zone map
- approve/reject with reason
- audit history

### Satellite Message Log

- raw message
- sender/recipient
- parsed coordinates
- parse confidence/status
- linked rider/job
- create job manually
- mark ignored

### Job Operations

- search jobs by reference/rider/operator/status
- view timeline
- manual assign operator
- send rider/operator message
- cancel with reason

### Payments Operations

- payment status
- Stripe IDs
- retry/collect payment link
- refund/dispute notes

## Responsive Behavior

Operator web should be usable on tablets and phones but optimized for desktop. The operator may be in a truck using a phone, so the active job page and incoming offer page must work well at mobile widths.

Admin can be desktop-first.

## Frontend Libraries

Recommended:

| Area | Web | Mobile |
|---|---|---|
| Framework | React + Vite | Expo React Native |
| Language | TypeScript | TypeScript |
| Routing | TanStack Router or React Router | Expo Router |
| Data fetching | TanStack Query | TanStack Query |
| Forms | React Hook Form | React Hook Form |
| Validation | Zod | Zod |
| Styling | Tailwind CSS | StyleSheet or NativeWind after spike |
| Maps | Google Maps JS API | react-native-maps or Expo-compatible maps provider |
| API client | Generated from OpenAPI | Generated from OpenAPI |

Avoid complex animation and custom component frameworks in MVP. The highest-value UI work is state clarity, maps, forms, and error handling.

## Copy And Safety Requirements

Required copy surfaces:
- onboarding disclaimer
- request confirmation disclaimer
- satellite setup disclaimer
- no-operator message
- cancellation reason prompts

Example no-operator copy:

```text
No operator is currently available in your area. If this is an emergency or anyone is injured, call 911. TrailRescue support has been alerted and will continue trying to find help.
```

Example satellite confirmation under 160 chars:

```text
TrailRescue: Mike's Recovery accepted. ETA 45 min. If injured or in danger call 911. Ref TR-1234.
```

## Design And Build Order

1. Wireframes for all stateful rescue screens.
2. Clickable prototype for rider request and operator accept.
3. Component inventory for forms, status chips, map panels, countdowns, alerts.
4. Implement web/admin basics first because they unblock operations.
5. Implement mobile request flow with real device permission testing.
6. Add polish only after state handling and failure cases are correct.

