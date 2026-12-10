# 03 Domain And Data Model

## Core Domain Concepts

| Concept | Meaning |
|---|---|
| User | Login identity with one or more roles. |
| Rider | Person requesting help. |
| Rider Vehicle | Vehicle metadata used to pre-fill jobs and match operator capability. |
| Operator | Recovery business or individual provider. |
| Operator Capability | Vehicle classes and equipment an operator can handle. |
| Service Zone | Geographic area where an operator accepts jobs. |
| Job | Rescue request from app, satellite, admin, or future support channel. |
| Dispatch Offer | Time-boxed offer sent to one operator for one job. |
| Payment | Money movement for a job. |
| Satellite Message | Raw inbound message and parse result. |
| Notification | Outbound SMS, email, or push message and delivery state. |
| Audit Event | Append-only record of important business actions. |

## Job Origins

```text
APP
SATELLITE_SMS
SATELLITE_EMAIL
ADMIN
```

## Job State Machine

```text
DRAFT
  -> REQUESTED
REQUESTED
  -> DISPATCHING
  -> CANCELLED
DISPATCHING
  -> OFFERED
  -> NO_OPERATOR_AVAILABLE
  -> CANCELLED
OFFERED
  -> ACCEPTED
  -> DISPATCHING
  -> NO_OPERATOR_AVAILABLE
ACCEPTED
  -> EN_ROUTE
  -> CANCELLED
EN_ROUTE
  -> ARRIVED
  -> CANCELLED
ARRIVED
  -> COMPLETED
  -> CANCELLED
COMPLETED
  -> PAYMENT_PENDING
  -> PAID
PAYMENT_PENDING
  -> PAID
  -> PAYMENT_FAILED
PAYMENT_FAILED
  -> PAID
  -> DISPUTED
NO_OPERATOR_AVAILABLE
  -> MANUAL_DISPATCH
  -> CANCELLED
MANUAL_DISPATCH
  -> ACCEPTED
  -> CANCELLED
```

Notes:
- Satellite jobs should enter `REQUESTED` after a valid parse.
- Failed parse should not create a normal job unless an admin manually converts it.
- Cancellations require reason codes.
- State transitions must be validated in one backend service, not scattered across controllers.

## Dispatch Offer State Machine

```text
CREATED
  -> SENT
SENT
  -> ACCEPTED
  -> DECLINED
  -> EXPIRED
  -> REVOKED
```

Only one offer can be `SENT` for a job in MVP. Later versions may fan out to multiple operators.

## Suggested Tables

### users

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| email | text | Unique, normalized lowercase. |
| password_hash | text | Null only for future social auth. |
| phone | text | E.164 format when possible. |
| full_name | text | Display name. |
| status | text | ACTIVE, LOCKED, PENDING_EMAIL_VERIFICATION. |
| created_at | timestamptz | Required. |
| updated_at | timestamptz | Required. |

### user_roles

| Column | Type | Notes |
|---|---|---|
| user_id | uuid | FK users. |
| role | text | RIDER, OPERATOR, ADMIN. |

### riders

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| user_id | uuid | Unique FK users. |
| default_vehicle_id | uuid | Nullable. |
| emergency_contact_name | text | Optional. |
| emergency_contact_phone | text | Optional. |

### rider_vehicles

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| rider_id | uuid | FK riders. |
| type | text | MOTORCYCLE, ATV, UTV, FOUR_BY_FOUR, DIRT_BIKE, OTHER. |
| make | text | Optional. |
| model | text | Optional. |
| year | integer | Optional. |
| color | text | Optional. |
| notes | text | Optional. |

### rider_satellite_contacts

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| rider_id | uuid | FK riders. |
| provider | text | GARMIN_INREACH initially. |
| sender_identifier | text | Phone number, email, IMEI, or MapShare identifier. |
| verified_at | timestamptz | Nullable. |
| label | text | Example: inReach Mini 2. |

### operators

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| user_id | uuid | Owner login. |
| business_name | text | Required. |
| contact_name | text | Required. |
| phone | text | Required. |
| region_code | text | Example: CA-ON. |
| verification_status | text | PENDING, APPROVED, REJECTED, SUSPENDED. |
| availability_status | text | ONLINE, OFFLINE, BUSY. |
| stripe_account_id | text | Nullable until onboarding starts. |
| stripe_charges_enabled | boolean | From Stripe account status. |
| stripe_payouts_enabled | boolean | From Stripe account status. |

### operator_capabilities

| Column | Type | Notes |
|---|---|---|
| operator_id | uuid | FK operators. |
| capability | text | RECOVER_MOTORCYCLE, HAS_WINCH, HAS_FLATBED, etc. |

### operator_service_zones

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| operator_id | uuid | FK operators. |
| name | text | Zone label. |
| zone | geometry(MultiPolygon, 4326) | Use PostGIS. |
| active | boolean | Required. |

### jobs

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| public_reference | text | Human-safe support reference. |
| rider_id | uuid | Nullable for unlinked satellite jobs. |
| operator_id | uuid | Nullable until accepted. |
| origin | text | APP, SATELLITE_SMS, SATELLITE_EMAIL, ADMIN. |
| status | text | Job state machine value. |
| location | geography(Point, 4326) | Rescue location. |
| location_accuracy_m | numeric | Nullable. |
| vehicle_type | text | Required. |
| situation_type | text | Required. |
| notes | varchar(255) | From rider or satellite message. |
| estimated_price_cents | integer | Nullable until priced. |
| final_price_cents | integer | Nullable until completed. |
| currency | char(3) | CAD or USD. |
| requested_at | timestamptz | Required. |
| accepted_at | timestamptz | Nullable. |
| completed_at | timestamptz | Nullable. |
| cancellation_reason | text | Nullable. |

### job_status_history

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| job_id | uuid | FK jobs. |
| from_status | text | Nullable for initial state. |
| to_status | text | Required. |
| actor_type | text | SYSTEM, RIDER, OPERATOR, ADMIN, WEBHOOK. |
| actor_id | uuid | Nullable for system. |
| reason | text | Optional. |
| created_at | timestamptz | Required. |

### dispatch_offers

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| job_id | uuid | FK jobs. |
| operator_id | uuid | FK operators. |
| status | text | CREATED, SENT, ACCEPTED, DECLINED, EXPIRED, REVOKED. |
| rank | integer | Candidate rank at time of offer. |
| distance_m | integer | Snapshot. |
| eta_seconds | integer | Snapshot if available. |
| sent_at | timestamptz | Required. |
| expires_at | timestamptz | Required. |
| responded_at | timestamptz | Nullable. |

### satellite_messages

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| provider | text | TWILIO_SMS, EMAIL. |
| provider_message_id | text | Unique when provider supplies it. |
| sender | text | Phone/email. |
| recipient | text | TrailRescue endpoint number/email. |
| raw_body | text | Store for debugging with retention policy. |
| raw_payload | jsonb | Full webhook payload after secret scrubbing. |
| parse_status | text | PARSED, FAILED, IGNORED. |
| parse_error | text | Nullable. |
| parsed_location | geography(Point, 4326) | Nullable. |
| parse_confidence | numeric | Nullable parser confidence from 0 to 1. |
| parsed_at | timestamptz | Nullable. |
| job_id | uuid | Nullable FK jobs. |
| created_at | timestamptz | Required. |

### payments

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| job_id | uuid | FK jobs. |
| rider_id | uuid | FK riders. |
| operator_id | uuid | FK operators. |
| status | text | REQUIRES_PAYMENT_METHOD, AUTHORIZED, CAPTURED, FAILED, REFUNDED, DISPUTED. |
| amount_cents | integer | Required. |
| platform_fee_cents | integer | Required. |
| operator_amount_cents | integer | Required. |
| currency | char(3) | CAD or USD. |
| stripe_payment_intent_id | text | Nullable before creation. |
| stripe_transfer_id | text | Nullable. |
| created_at | timestamptz | Required. |
| updated_at | timestamptz | Required. |

### notifications

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| channel | text | SMS, EMAIL, PUSH. |
| recipient | text | Phone/email/device token reference. |
| body | text | Rendered outbound message body where applicable. |
| template | text | Template key. |
| status | text | QUEUED, SENT, DELIVERED, FAILED. |
| provider_message_id | text | Nullable. |
| job_id | uuid | Nullable. |
| error | text | Nullable. |
| created_at | timestamptz | Required. |
| updated_at | timestamptz | Required. |

### audit_events

| Column | Type | Notes |
|---|---|---|
| id | uuid | Primary key. |
| event_type | text | Example: JOB_ACCEPTED, OPERATOR_APPROVED. |
| actor_type | text | SYSTEM, USER, ADMIN, WEBHOOK. |
| actor_id | uuid | Nullable. |
| entity_type | text | JOB, OPERATOR, PAYMENT, etc. |
| entity_id | uuid | Required. |
| metadata | jsonb | Structured details. |
| created_at | timestamptz | Required. |

## Important Indexes

```sql
create unique index ux_users_email on users (lower(email));
create index ix_jobs_status_requested_at on jobs (status, requested_at);
create index ix_jobs_location_gist on jobs using gist (location);
create index ix_operator_service_zones_zone_gist on operator_service_zones using gist (zone);
create index ix_satellite_messages_created_at on satellite_messages (created_at);
create index ix_satellite_messages_parse_status_created on satellite_messages (parse_status, created_at);
create unique index ux_satellite_provider_message on satellite_messages (provider, provider_message_id)
  where provider_message_id is not null;
create index ix_dispatch_offers_job_status on dispatch_offers (job_id, status);
create index ix_notifications_status_created_at on notifications (status, created_at);
```

## Geospatial Query Guidance

Candidate query should combine service-zone containment with nearest-neighbor ordering. Exact SQL will depend on whether the team uses `geometry` or `geography` for operator points and jobs, but the intent is:

```sql
select o.id
from operators o
join operator_service_zones z on z.operator_id = o.id
where o.verification_status = 'APPROVED'
  and o.availability_status = 'ONLINE'
  and z.active = true
  and st_covers(z.zone, cast(:job_point as geometry))
order by st_distance(z.zone, cast(:job_point as geometry)) asc
limit 10;
```

For operator current-location ranking, keep an `operator_locations` table or cache with a spatial index and order by distance from the job point.

## Data Retention

| Data | Recommended MVP Retention |
|---|---|
| Raw satellite payloads | 180 days, then scrub raw body but keep parse metadata. |
| Job records | Keep indefinitely for financial/legal history unless legal review says otherwise. |
| Operator documents | Keep while active and for required legal period after deactivation. |
| Location updates | Keep detailed points for 30 to 90 days, then reduce to job status timestamps. |
| Audit events | Keep indefinitely. |
