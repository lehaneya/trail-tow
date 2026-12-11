# 04 API Contract

This is a first-pass API shape. Developers should convert it into an OpenAPI spec as controllers are implemented.

## Conventions

- Base path: `/v1`
- JSON request/response except provider webhooks.
- Timestamps: ISO 8601 UTC.
- IDs: UUID unless provider-specific.
- Auth: `Authorization: Bearer <access_token>`.
- Errors use stable `code` values.

## Auth

### POST /v1/auth/register

Creates a user and role-specific profile.

```json
{
  "role": "RIDER",
  "email": "rider@example.com",
  "password": "correct horse battery staple",
  "fullName": "Jamie Rider",
  "phone": "+15195550123"
}
```

### POST /v1/auth/login

```json
{
  "email": "rider@example.com",
  "password": "correct horse battery staple"
}
```

Response:

```json
{
  "accessToken": "jwt",
  "refreshToken": "opaque-refresh-token",
  "expiresInSeconds": 900,
  "user": {
    "id": "uuid",
    "email": "rider@example.com",
    "roles": ["RIDER"]
  }
}
```

### POST /v1/auth/refresh

Rotates refresh token and returns a new access token.

### POST /v1/auth/forgot-password

Sends reset email.

## Rider

### GET /v1/rider/profile

Returns rider profile, vehicles, and satellite contacts.

### PUT /v1/rider/profile

Updates rider profile.

### POST /v1/rider/vehicles

Creates a rider vehicle.

```json
{
  "type": "MOTORCYCLE",
  "make": "Honda",
  "model": "CRF300L",
  "year": 2024,
  "color": "Red"
}
```

### POST /v1/rider/satellite-contacts

Adds an inReach sender identifier.

```json
{
  "provider": "GARMIN_INREACH",
  "senderIdentifier": "+15551234567",
  "label": "inReach Mini 2"
}
```

## Rescue Jobs

### POST /v1/rescue-requests

Creates an app-origin rescue request. Clients must send an `Idempotency-Key`
header. The backend validates that the selected vehicle belongs to the rider
and that `vehicleType` matches that vehicle.

```json
{
  "vehicleId": "uuid",
  "vehicleType": "MOTORCYCLE",
  "situationType": "MECHANICAL_BREAKDOWN",
  "notes": "Bike will not start. Safe, not injured.",
  "location": {
    "latitude": 43.4516,
    "longitude": -80.4925,
    "accuracyMeters": 12
  }
}
```

Response:

```json
{
  "jobId": "uuid",
  "publicReference": "TR-20260619-1234",
  "status": "REQUESTED",
  "message": "Looking for an operator."
}
```

### GET /v1/jobs/{jobId}

Returns job details visible to the authenticated actor. Jobs the caller cannot
see return `404 JOB_NOT_FOUND`.

Milestone 4A `JobView` fields (in addition to the request fields):
`enRouteAt`, `arrivedAt`, `completedAt`, `completionNotes`, and `tracking`.

`tracking` is returned only to the job's own rider and only while the status is
`ACCEPTED`, `EN_ROUTE`, or `ARRIVED`; it is `null` everywhere else, including
every operator view and completed or cancelled jobs.

```json
"tracking": {
  "operatorDisplayName": "Trail Recovery",
  "operatorPhone": "+15195550222",
  "latestLocation": {"latitude": 43.457, "longitude": -80.491, "accuracyMeters": null, "capturedAt": "2026-06-19T16:30:00Z"},
  "stale": false,
  "etaMinutes": 15,
  "etaApproximate": true
}
```

- `latestLocation` is present only when the operator location is fresh
  (`trailrescue.dispatch.location-max-age`) and captured at or after
  `acceptedAt`; otherwise it is `null`, `stale` is `true`, and `etaMinutes` is
  `null`. Coordinates are rounded to 3 decimals (about 100 m) and
  `accuracyMeters` is always `null`.
- `etaMinutes` is a straight-line estimate: haversine distance divided by
  `trailrescue.tracking.assumed-speed-kmh` (default 30), rounded up to a
  multiple of 5, minimum 5.
- In the operator view, `riderContact` is populated only while the job is
  `ACCEPTED`, `EN_ROUTE`, or `ARRIVED`.

### GET /v1/jobs/{jobId}/status

Lightweight polling fallback for clients that cannot hold a realtime connection.

### GET /v1/rider/jobs/active

Returns the rider's active rescue job, or `ACTIVE_JOB_NOT_FOUND`.

### GET /v1/operator/jobs/active

Returns the operator's active job (`ACCEPTED`, `EN_ROUTE`, or `ARRIVED`), or
`ACTIVE_JOB_NOT_FOUND`. The rider active-job endpoint uses the same active
statuses plus `REQUESTED`, `DISPATCHING`, and `OFFERED`.

### POST /v1/jobs/{jobId}/cancel

```json
{
  "reason": "RIDER_SELF_RECOVERED"
}
```

Allowed for the job's rider or the assigned operator from `REQUESTED`,
`DISPATCHING`, `OFFERED`, `ACCEPTED`, `EN_ROUTE`, `ARRIVED`, and
`NO_OPERATOR_AVAILABLE`. Side effects: revokes sent offers, cancels the active
dispatch attempt, and returns a `BUSY` assigned operator to `ONLINE` once.
Repeat calls on a cancelled job return `200` with no further effect. When the
operator cancels an accepted satellite-origin job, the system opens an
`OPERATOR_CANCELLED_SATELLITE` escalation and texts the original sender.

Pricing, photos, and final price capture on completion are planned for a later
milestone.

## Operator

### GET /v1/operator/profile

Returns operator profile and readiness checklist.

### PUT /v1/operator/profile

Updates business profile.

### PUT /v1/operator/capabilities

```json
{
  "capabilities": [
    "RECOVER_MOTORCYCLE",
    "RECOVER_ATV",
    "HAS_WINCH",
    "HAS_TRAILER"
  ],
  "maxRecoveryDistanceKmFromTrailhead": 50,
  "baseRateCentsPerHour": 15000,
  "currency": "CAD"
}
```

### POST /v1/operator/service-zones

GeoJSON polygon or multipolygon.

```json
{
  "name": "Kitchener Waterloo Trails",
  "geoJson": {
    "type": "MultiPolygon",
    "coordinates": []
  }
}
```

### GET /v1/operator/service-zones

Lists the authenticated operator's service zones.

### PUT /v1/operator/service-zones/{zoneId}

Updates a service zone owned by the authenticated operator.

### DELETE /v1/operator/service-zones/{zoneId}

Deletes a service zone owned by the authenticated operator.

### PUT /v1/operator/availability

```json
{
  "status": "ONLINE"
}
```

### PUT /v1/operator/location

Operator app/dashboard sends latest location during active jobs or while online if allowed.

```json
{
  "latitude": 43.4516,
  "longitude": -80.4925,
  "accuracyMeters": 20,
  "capturedAt": "2026-06-19T16:30:00Z"
}
```

The response echoes the location plus `"applied": true|false`; an update is
applied only when its `capturedAt` is strictly newer than the stored one, so
`false` means an equal or newer location is already stored. Rider tracking uses
the server receipt time (`updated_at`) to decide whether a location was
captured after acceptance.
The operator web portal sends a location every 30 seconds while its active job
is `ACCEPTED` or `EN_ROUTE`.

### GET /v1/operator/job-offers/current

Returns the active offer, if any. A `204` response means there is currently no
offer.

### POST /v1/operator/job-offers/{offerId}/accept

Accepts a dispatch offer. Acceptance is guarded by offer ownership, expiry, and
job-state locks.

### POST /v1/operator/job-offers/{offerId}/decline

```json
{
  "reason": "TOO_FAR"
}
```

### POST /v1/operator/jobs/{jobId}/en-route

No body. `ACCEPTED -> EN_ROUTE`.

### POST /v1/operator/jobs/{jobId}/arrived

No body. `ACCEPTED` or `EN_ROUTE -> ARRIVED`.

### POST /v1/operator/jobs/{jobId}/complete

`ARRIVED -> COMPLETED`. Optional body:

```json
{
  "notes": "Recovered to trailhead."
}
```

`notes` is optional, at most 500 characters, trimmed, and blank becomes `null`.
Completion atomically sets `completed_at`, stores the notes, and returns a
`BUSY` operator to `ONLINE` with an `OPERATOR_RELEASED` audit event.

Shared rules for the three progress endpoints:

- Assigned operator only. A missing or unassigned job returns
  `404 JOB_NOT_FOUND`; an operator who is not `APPROVED` gets
  `403 OPERATOR_NOT_APPROVED`.
- Same-state retries return `200` with the current job and record nothing new.
- Skipped or backward transitions return `409 JOB_INVALID_STATE`.
- Each transition records `job_status_history` and a `JOB_STATUS_CHANGED`
  audit event.
- Responses are the operator `JobView` (`tracking` is always `null`).

## Payments

### POST /v1/payments/setup-intent

Creates a Stripe setup intent for saving rider payment method.

### GET /v1/jobs/{jobId}/price-estimate

Returns estimated job cost before confirmation where possible.

### POST /v1/operator/stripe/onboarding-link

Creates or refreshes a Stripe Connect Express onboarding link.

### GET /v1/operator/earnings

Returns completed jobs and payout status.

## Admin

### GET /v1/admin/operators

Lists operator applications by status. Defaults to pending operators.

```text
?status=PENDING
```

### POST /v1/admin/operators/{operatorId}/decision

Approves or rejects an operator and records an audit event.

```json
{
  "decision": "REJECT",
  "reason": "Insurance document unreadable."
}
```

### GET /v1/admin/satellite-messages

Filter parameters:

```text
?status=FAILED&limit=50
```

Returns raw satellite message metadata, parse status, parse confidence,
parsed coordinates when available, and linked job ID when a job has been
created. Message bodies and payloads are admin-only sensitive data.

### POST /v1/admin/satellite-messages/{messageId}/create-job

Creates a job after manual parse/review. The job is created in `REQUESTED`
and waits for admin dispatch confirmation; it is not dispatched automatically.
Also allowed when the message's linked job is `CANCELLED` (for example after an
operator cancelled a satellite rescue): a new job is created and the message is
relinked to it (`SATELLITE_JOB_RECREATED` audit). Any other linked job returns
`409 SATELLITE_MESSAGE_JOB_EXISTS`.

```json
{
  "latitude": 43.4516,
  "longitude": -80.4925,
  "vehicleType": "OTHER",
  "situationType": "OTHER",
  "notes": "Created manually from failed satellite message."
}
```

### GET /v1/admin/escalations

```text
?status=OPEN&limit=50
```

`status` is `OPEN` (default) or `RESOLVED`; `limit` defaults to 50, clamped to
1-200; newest first.

```json
[{
  "escalationId": "uuid",
  "jobId": "uuid",
  "publicReference": "TR-20261211-ABCDEF12",
  "jobStatus": "CANCELLED",
  "escalationType": "OPERATOR_CANCELLED_SATELLITE",
  "status": "OPEN",
  "createdAt": "2026-12-11T16:30:00Z",
  "resolvedAt": null,
  "satelliteMessageId": "uuid"
}]
```

Escalation types: `NO_OPERATOR_AVAILABLE`, `OPERATOR_CANCELLED_SATELLITE`,
`SATELLITE_CONFIRMATION_SMS_FAILED`, `SATELLITE_CANCELLATION_SMS_FAILED`,
`SATELLITE_CLOSURE_SMS_FAILED`.

### POST /v1/admin/escalations/{escalationId}/resolve

Optional body `{"note": "..."}` (max 200 characters, stored but not returned or
audited). Returns the escalation with `status: "RESOLVED"`. Idempotent. Records
`ADMIN_ESCALATION_RESOLVED`. Unknown IDs return `404 ESCALATION_NOT_FOUND`.

### GET /v1/admin/jobs

```text
?status=REQUESTED&awaitingDispatch=true&limit=50
```

Newest first; `limit` defaults to 50 and is clamped to 1-200. Each item has
`jobId`, `publicReference`, `status`, `origin`, `vehicleType`,
`situationType`, progress timestamps, `operator` (`operatorId`,
`displayName`, or `null`), and `awaitingDispatchConfirmation` (true when the
job is `REQUESTED` and has no dispatch attempt).

### GET /v1/admin/jobs/{jobId}

Returns job fields, job location, progress timestamps, `completionNotes`,
`cancellationReason`, `operator`, `operatorLocation` (`capturedAt`, `stale`
only, no coordinates), `awaitingDispatchConfirmation`, and `timeline` from
`job_status_history` (`fromStatus`, `toStatus`, `actorType`, `reasonCode`,
`createdAt`). `ADMIN_JOB_VIEWED` is audited at most once per admin and job every 10 minutes.

### POST /v1/admin/jobs/{jobId}/dispatch

Confirms dispatch for a job awaiting confirmation (satellite-origin and
admin-created jobs). Optional body overrides dispatch attributes:

```json
{
  "vehicleType": "OTHER",
  "situationType": "OTHER"
}
```

An `OTHER` vehicle is offered only to fully equipped operators (all four
recovery capabilities plus `HAS_WINCH`). Returns the admin job detail. A repeat
call while an attempt is active returns `200` with no change when the body is
empty or matches the stored attributes, and `409 JOB_INVALID_STATE` when it
asks for different attributes; a job that is not
`REQUESTED` or whose attempt has finished returns `409 JOB_INVALID_STATE`.
Records `ADMIN_DISPATCH_CONFIRMED`.

### POST /v1/admin/jobs/{jobId}/cancel

```json
{
  "reason": "DUPLICATE_REQUEST"
}
```

Cancels any cancellable job with the same side effects as rider/operator
cancel. History actor is `ADMIN`; the first call records
`ADMIN_JOB_CANCELLED`. Cancelling an accepted satellite job texts the sender
that dispatch closed the request (`SATELLITE_REQUEST_CLOSED`).

### POST /v1/admin/jobs/{jobId}/assign-operator

Manual dispatch override. Planned; not implemented.

## Webhooks

### POST /v1/webhooks/twilio/inbound-sms

Consumes Twilio form-encoded inbound SMS payloads.

Requirements:
- Validate `X-Twilio-Signature`.
- Store raw payload before parsing.
- Return 2xx for accepted processing, even if parse fails and creates admin work.
- Deduplicate by provider message SID when available.
- Valid coordinate fixtures create `SATELLITE_SMS` jobs with `OTHER` vehicle and
  situation type until the parser can reliably infer more dispatch attributes.
- Satellite jobs are not dispatched automatically. They wait in the admin
  awaiting-dispatch queue until an admin calls
  `POST /v1/admin/jobs/{jobId}/dispatch`, because the inbound sender is not
  verified (sender verification is planned for Milestone 4B).
- Per-sender limits: a sender with an open job
  (`trailrescue.satellite.max-open-jobs-per-sender`, default 1) or over
  `trailrescue.satellite.max-messages-per-sender-per-hour` (default 10) has the
  message stored with parse status `HELD` and parse error
  `SENDER_HAS_OPEN_JOB` or `RATE_LIMITED`, and no job is created.
- Outbound SMS (accept confirmation, operator-cancel notice, admin closure
  notice) is queued as a `PENDING` notification inside the business
  transaction and sent only after commit, so a rolled-back change never texts
  the sender and retries never send twice. Delivery failures open an
  escalation. Twilio calls use `trailrescue.twilio.connect-timeout` (5s) and
  `read-timeout` (10s).

### POST /v1/webhooks/stripe

Consumes Stripe webhook events.

Requirements:
- Validate Stripe signature.
- Store provider event ID.
- Make handlers idempotent.
- Never trust client-side payment status.

## Realtime Events

Use WebSocket topic naming that makes authorization straightforward.

```text
/topic/jobs/{jobId}
/topic/operators/{operatorId}/offers
/topic/admin/escalations
```

Example job event:

```json
{
  "type": "JOB_STATUS_CHANGED",
  "jobId": "uuid",
  "status": "ACCEPTED",
  "occurredAt": "2026-06-19T16:30:00Z",
  "operator": {
    "name": "Mike's Recovery",
    "phone": "+15195550123",
    "etaMinutes": 45
  }
}
```

Example location event:

```json
{
  "type": "OPERATOR_LOCATION_UPDATED",
  "jobId": "uuid",
  "operatorId": "uuid",
  "latitude": 43.4516,
  "longitude": -80.4925,
  "etaMinutes": 32,
  "occurredAt": "2026-06-19T16:30:00Z"
}
```

## Error Codes

Initial stable codes:

```text
AUTH_INVALID_CREDENTIALS
AUTH_EMAIL_NOT_VERIFIED
VALIDATION_FAILED
LOCATION_UNSUPPORTED_REGION
PAYMENT_METHOD_REQUIRED
OPERATOR_PROFILE_INCOMPLETE
OPERATOR_NOT_APPROVED
NO_OPERATOR_AVAILABLE
JOB_INVALID_STATE
JOB_NOT_FOUND
JOB_ACCESS_DENIED
ACTIVE_JOB_NOT_FOUND
CONCURRENT_UPDATE
ESCALATION_NOT_FOUND
SATELLITE_MESSAGE_JOB_EXISTS
OFFER_EXPIRED
SATELLITE_PARSE_FAILED
WEBHOOK_SIGNATURE_INVALID
PROVIDER_TEMPORARILY_UNAVAILABLE
```
