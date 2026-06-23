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

Outbound SMS:
- satellite confirmation
- no-operator message
- admin escalation
- optional operator fallback alert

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
- Web uses secure, httpOnly cookies for refresh token if practical.

## Sensitive Data

Protect:
- payment identifiers
- operator documents
- rider phone/email
- location history
- raw satellite messages
- emergency contacts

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

