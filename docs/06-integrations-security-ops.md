# 06 Integrations Security Ops

## Integration Principles

- Validate provider signatures on every webhook.
- Store raw inbound events before parsing or side effects.
- Make webhook handlers idempotent.
- Convert provider events into internal commands/events.
- Expose failures in admin tools.
- Use test adapters locally so developers can run the product without paid external services.

## Garmin inReach / MapShare

MVP assumption:
- Garmin inReach sends a MapShare-style message to a TrailRescue-controlled SMS number or email endpoint.
- TrailRescue receives the message through Twilio SMS or an inbound email provider.
- Backend parses coordinates from the message body or URL.

Required validation:
- Collect real message samples from Garmin inReach Mini 2 and inReach Messenger.
- Test messages with different coordinate formats, locales, timestamps, and MapShare links.
- Confirm reply behavior from Twilio SMS back to the inReach device.

Parser requirements:
- Extract coordinates from known URL formats.
- Fall back to text coordinate parsing.
- Validate latitude/longitude ranges.
- Validate supported service regions.
- Record parse confidence.
- Never drop raw message data silently.

Admin requirements:
- Failed parse queue.
- Manual coordinate entry.
- Manual job creation.
- Mark ignored/spam.

## Twilio

Inbound SMS endpoint:

```text
POST /v1/webhooks/twilio/inbound-sms
Content-Type: application/x-www-form-urlencoded
```

Security:
- Validate `X-Twilio-Signature`.
- Reject invalid signatures.
- Allow replay-safe deduplication using `MessageSid` when present.
- Configure `TRAILRESCUE_TWILIO_AUTH_TOKEN`; missing or blank tokens cause
  inbound webhook requests to fail signature validation.

Current backend support:
- Stores full form payloads in `satellite_messages.raw_payload`.
- Parses coordinate URL query parameters, decimal coordinate pairs, and simple
  directional coordinate pairs.
- Creates a `SATELLITE_SMS` job for valid coordinates using `OTHER` vehicle and
  situation values until real message fixtures support safe inference.
- Records failed parse audit events and exposes failed messages through the
  admin satellite message API.

Outbound SMS:
- satellite confirmation on operator acceptance
- no-operator message
- admin escalation
- optional operator fallback alert

Current outbound implementation:
- Local and test environments use a logging SMS sender by default.
- Real Twilio outbound is enabled with `TRAILRESCUE_TWILIO_SMS_PROVIDER=twilio`
  plus `TRAILRESCUE_TWILIO_ACCOUNT_SID`,
  `TRAILRESCUE_TWILIO_AUTH_TOKEN`, and `TRAILRESCUE_TWILIO_FROM_NUMBER`.
- Satellite operator-accepted confirmations are recorded in `notifications`,
  constrained to 160 characters, and deduplicated by job/template.
- Failed confirmation delivery leaves the job accepted, marks the notification
  failed, writes an audit event, and creates a `SATELLITE_CONFIRMATION_SMS_FAILED`
  admin escalation.

Operational rule:
- If outbound SMS to a satellite-origin rider fails, create an admin escalation.

## Stripe

Use Stripe for:
- rider saved payment methods
- job payment authorization/capture
- Stripe Connect Express onboarding for operators
- platform fee
- payout visibility

Recommended flow:
1. Rider adds payment method through Stripe setup intent.
2. App-origin paid job creates or confirms a payment intent.
3. On completion, final amount is captured or adjusted where legally/payment-flow appropriate.
4. Platform fee and operator transfer are recorded.
5. Stripe webhooks update internal payment status.

Satellite-origin exception:
- A satellite rider may not have an account/payment method linked.
- MVP should support post-rescue payment link by email/SMS/admin follow-up.
- Operators need clear expectation for satellite jobs where payment collection is deferred.

Webhook handling:
- Validate Stripe signature.
- Store event ID.
- Idempotently process events.
- Never advance payment state from client-only confirmation.

## Maps

Use maps for:
- rider GPS display
- manual pin adjustment
- operator service-zone drawing
- ETA/routing
- active job tracking

MVP requirements:
- Store original GPS coordinate and manual override coordinate if changed.
- Store accuracy when mobile OS provides it.
- Use PostGIS for matching, not only maps-provider APIs.
- Cache or rate-limit ETA requests.

## Push Notifications

Use Firebase Cloud Messaging for:
- operator job offers
- rider job status changes
- admin urgent alerts as a secondary channel

Rules:
- Push is not the only notification path for critical operations.
- Operator offers must also appear in the web dashboard if open.
- Delivery failures should be logged, but push delivery is not guaranteed.

## Authentication And Authorization

Roles:

```text
RIDER
OPERATOR
ADMIN
```

Rules:
- Users can hold multiple roles, but UI should present one active workspace at a time.
- Operators cannot see jobs unless assigned, offered, or allowed by admin permissions.
- Riders cannot see other riders or operator private business documents.
- Admin actions require audit events.

Session model:
- Short-lived JWT access token.
- Rotating refresh token stored securely.
- Mobile uses secure storage/keychain.
- Web currently persists the operator session in browser storage so active
  offer/job polling survives reloads; move the refresh token to a secure,
  httpOnly cookie when the backend cookie flow is added.
- API startup must fail closed outside explicit local/test profiles unless
  `TRAILRESCUE_JWT_SECRET` is set to a high-entropy value.

## Sensitive Data

Protect:
- payment identifiers
- operator documents
- rider phone/email
- location history
- raw satellite messages
- emergency contacts

Location visibility:
- Offered operators can see the current rescue location needed to decide
  whether to accept.
- Rider contact details stay withheld until an operator accepts the job.
- Operators cannot retrieve jobs unless currently offered, assigned, or
  explicitly allowed by admin permissions.

Never store:
- raw credit card data
- provider secret keys in source code
- unredacted webhook secrets in logs

## Observability

Minimum production telemetry:
- structured logs with request ID
- health endpoint
- readiness endpoint
- error tracking
- audit events
- webhook processing metrics
- dispatch metrics

Important metrics:

```text
jobs_created_total
jobs_satellite_created_total
satellite_parse_failed_total
dispatch_first_offer_latency_seconds
dispatch_no_operator_total
dispatch_offer_acceptance_rate
sms_delivery_failed_total
payment_failed_total
operator_online_count
```

## Alerts

Page or urgently notify admin/operator support for:
- no operator accepted after 5 minutes
- satellite parse failure
- satellite confirmation SMS failed
- payment capture failed after completed job
- Stripe webhook repeated failures
- Twilio webhook repeated signature failures
- production API health check failure

## Incident Runbooks

### Satellite Message Failed To Parse

1. Open admin satellite failed-parse queue.
2. Inspect raw message.
3. Manually extract coordinates if possible.
4. Create job manually.
5. Send confirmation or no-operator message.
6. Add parser fixture for the failed format.

### No Operator Available

1. Confirm job location and region.
2. Check online operators and service zones.
3. Contact known operators manually.
4. Send rider/inReach update.
5. Keep job in manual dispatch until resolved or cancelled.

### Payment Failed After Completion

1. Check Stripe payment status.
2. Send payment link if supported.
3. Notify admin and operator of pending payment.
4. Do not mark payout complete until provider confirms funds.
5. Record notes in job timeline.

## Compliance And Legal Work

Required before production pilot:
- Terms of service.
- Privacy policy.
- Operator agreement.
- Liability disclaimer that TrailRescue is not emergency services.
- Insurance requirement policy.
- Document retention policy.
- Payment dispute and cancellation policy.

Legal review is not optional because the product touches safety, location, payments, and third-party recovery work.
