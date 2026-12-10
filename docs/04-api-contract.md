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

Returns job details visible to the authenticated actor.

### GET /v1/jobs/{jobId}/status

Lightweight polling fallback for clients that cannot hold a realtime connection.

### GET /v1/rider/jobs/active

Returns the rider's active rescue job, or `ACTIVE_JOB_NOT_FOUND`.

### GET /v1/operator/jobs/active

Returns the operator's accepted active job, or `ACTIVE_JOB_NOT_FOUND`.

### POST /v1/jobs/{jobId}/cancel

```json
{
  "reason": "RIDER_SELF_RECOVERED"
}
```

### POST /v1/jobs/{jobId}/complete

Planned for a later milestone. Operator completion is not implemented in
Phase 1, Milestone 2.

```json
{
  "finalPriceCents": 25000,
  "completionNotes": "Recovered to trailhead.",
  "photoKeys": ["object-key-1"]
}
```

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

### POST /v1/operator/jobs/{jobId}/arrived

Planned for a later milestone. Operator progress transitions are not implemented
in Phase 1, Milestone 2.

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

Creates a job after manual parse/review.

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

Lists no-operator, failed-parse, failed-payment, and failed-notification escalations.

### POST /v1/admin/jobs/{jobId}/assign-operator

Manual dispatch override.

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
OFFER_EXPIRED
SATELLITE_PARSE_FAILED
WEBHOOK_SIGNATURE_INVALID
PROVIDER_TEMPORARILY_UNAVAILABLE
```
