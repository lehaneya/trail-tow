# TrailRescue — Product Plan

**Tagline:** *Stranded on the trail? Help is one satellite message away.*

---

## Table of Contents

1. [Product Overview](#1-product-overview)
2. [Problem & Opportunity](#2-problem--opportunity)
3. [How It Works](#3-how-it-works)
4. [Architecture Overview](#4-architecture-overview)
5. [User Personas](#5-user-personas)
6. [Feature Set](#6-feature-set)
7. [Roadmap](#7-roadmap)
8. [Jira-Style Stories](#8-jira-style-stories)
9. [Tech Stack](#9-tech-stack)
10. [Business Model](#10-business-model)
11. [Risks & Mitigations](#11-risks--mitigations)

---

## 1. Product Overview

TrailRescue is a two-sided marketplace connecting stranded off-road riders and drivers with vetted local recovery operators. The core innovation is **satellite-first distress signaling** — a rider with a Garmin inReach can request a tow even with zero cell coverage, by sending a MapShare message to the TrailRescue backend. The platform dispatches the nearest available recovery operator automatically, and sends an ETA confirmation back to the rider's device.

**Platforms:** iOS, Android (rider app) + Web dashboard (operator app)
**Backend:** Java / Spring Boot
**Target markets:** Canada and USA (Ontario/BC/Alberta launch, then US expansion)

---

## 2. Problem & Opportunity

### The Problem

Off-road riders — motorcyclists, ATV/UTV riders, overlanders, dirt bikers — regularly get stranded on trails with no idea that specialized off-road tow services exist. Standard roadside apps (Honk, Urgently, CAA/AAA) cannot help:

- They don't cover trail/off-road terrain
- Their trucks can't access remote areas
- Motorcycles and ATVs are often excluded entirely
- There is no app to discover or dispatch off-road recovery services

### The Opportunity

- Millions of off-road enthusiasts in North America
- Off-road recovery companies exist regionally but operate entirely by phone with no digital presence
- No marketplace or dispatch app exists specifically for this use case
- inReach / satellite integration creates a defensible moat that on-road apps cannot replicate
- Growing overlanding and adventure riding communities = expanding TAM

---

## 3. How It Works

### Rider Flow (Cell Coverage Available)

```
1. Rider opens TrailRescue app
2. Taps "Request Rescue"
3. GPS location auto-populated
4. Selects vehicle type (motorcycle, ATV, UTV, 4x4, etc.)
5. Describes situation (stuck, mechanical, crash, flat)
6. Submits request
7. Nearest available operator notified
8. Rider sees operator name, ETA, live tracking
9. Job completed, payment processed in-app
```

### Rider Flow (No Cell — inReach / Satellite)

```
1. Rider is stranded with no cell signal
2. Opens Garmin inReach device
3. Sends pre-saved MapShare message to TrailRescue's dedicated number/email
   → Message auto-includes GPS coordinates and timestamp
4. TrailRescue backend receives message via webhook (Twilio/Mailgun)
5. Backend parses coordinates, identifies nearest operator
6. Operator dispatched via push notification / SMS
7. Confirmation sent back to rider's inReach: "Help is coming. ETA: 45 min. Operator: Mike's Recovery"
8. Job tracked; payment collected post-rescue
```

### Operator Flow

```
1. Operator registers on TrailRescue web dashboard
2. Sets service area, vehicle capabilities, hourly rate
3. Goes "online" when available
4. Receives job alerts with GPS pin, vehicle type, situation description
5. Accepts or declines within 2 minutes
6. Navigates to rider via in-app directions
7. Marks job complete; payment released
```

---

## 4. Architecture Overview

```
┌─────────────────────────────────────────────────────────┐
│                    CLIENT LAYER                          │
│  Rider Mobile App (iOS/Android)  |  Operator Web Dashboard │
└────────────────────┬────────────────────────────────────┘
                     │ REST / WebSocket
┌────────────────────▼────────────────────────────────────┐
│              SPRING BOOT BACKEND (Railway/Render)        │
│                                                          │
│  ┌──────────────┐  ┌──────────────┐  ┌───────────────┐  │
│  │ Auth Service │  │ Dispatch Eng.│  │ Webhook Handler│  │
│  └──────────────┘  └──────────────┘  └───────────────┘  │
│  ┌──────────────┐  ┌──────────────┐  ┌───────────────┐  │
│  │ Job Service  │  │ Payment Svc  │  │ Notification  │  │
│  └──────────────┘  └──────────────┘  └───────────────┘  │
└───────────┬──────────────┬──────────────────────────────┘
            │              │
   ┌─────────▼──┐    ┌─────▼──────────────────────────────┐
   │ PostgreSQL │    │ External Services                    │
   │ (primary)  │    │  - Twilio (SMS/inReach webhook)     │
   └────────────┘    │  - Stripe (payments)                │
                     │  - Firebase (push notifications)    │
                     │  - Google Maps API (routing/ETA)    │
                     │  - Mailgun (email webhook fallback)  │
                     └─────────────────────────────────────┘
```

### inReach Integration Detail

```
Garmin inReach Device
       │
       │ Iridium Satellite
       ▼
Garmin MapShare / inReach Cloud
       │
       │ Email/SMS with embedded GPS coords
       ▼
Twilio Inbound Webhook  ──►  TrailRescue Backend
  (POST /webhooks/inreach)       │
                                 │ Parse coords
                                 │ Lookup nearest operator
                                 │ Create job
                                 ▼
                           Operator Notified
                                 │
                           Confirmation reply
                                 │
                                 ▼
                        Twilio SMS → Garmin Cloud
                                 │
                        Iridium Satellite
                                 │
                                 ▼
                        Rider's inReach Screen
```

---

## 5. User Personas

### Persona 1 — The Trail Rider (Primary Rider)
- Rides motorcycle or ATV on backcountry trails 2–4 weekends/month
- Owns or is considering a Garmin inReach for safety
- Has been stranded before and had no idea who to call
- Values speed of rescue and peace of mind over cost
- Pays per use; might subscribe for frequent riding seasons

### Persona 2 — The Overlander
- Takes 4x4 or truck-based rig on multi-day backcountry trips
- Travels remote routes regularly, deep wilderness
- Already has inReach or SPOT device
- High willingness to pay for premium satellite coverage tier
- Values professional, gear-appropriate recovery (won't trust a random stranger)

### Persona 3 — The Recovery Operator
- Runs a small regional off-road tow/recovery business
- Currently takes jobs only via phone; no digital booking
- Struggles with discovery — customers don't know they exist
- Would pay commission per job or a monthly listing fee
- Needs simple dispatch UI; not tech-savvy

---

## 6. Feature Set

### Rider App

| Feature | MVP | Phase 2 | Phase 3 |
|---|---|---|---|
| GPS-based rescue request | ✅ | | |
| Vehicle type & situation selector | ✅ | | |
| Operator ETA + live tracking | ✅ | | |
| In-app payment (Stripe) | ✅ | | |
| inReach MapShare webhook intake | ✅ | | |
| inReach confirmation reply | ✅ | | |
| Operator ratings & reviews | | ✅ | |
| Job history | | ✅ | |
| Pre-trip registration (file trip plan) | | ✅ | |
| Subscription / season pass | | ✅ | |
| Bluetooth inReach pairing (Garmin BT API) | | | ✅ |
| Community rescue (peer volunteer network) | | | ✅ |

### Operator Dashboard (Web)

| Feature | MVP | Phase 2 | Phase 3 |
|---|---|---|---|
| Registration & profile setup | ✅ | | |
| Service area polygon (map draw) | ✅ | | |
| Vehicle/equipment capabilities | ✅ | | |
| Online/offline toggle | ✅ | | |
| Job alert + accept/decline | ✅ | | |
| In-app navigation to rider | ✅ | | |
| Job history & earnings summary | | ✅ | |
| Payout management (Stripe Connect) | ✅ | | |
| Rating management | | ✅ | |
| Surge pricing controls | | | ✅ |

---

## 7. Roadmap

### Phase 1 — MVP (Months 1–3)
**Goal:** Core rescue loop working end-to-end, cell + satellite, single test market (Kitchener-Waterloo / Ontario)

- Backend: auth, job creation, dispatch engine, webhook handler
- Rider app: request flow, GPS, job status, payment
- Operator dashboard: registration, job alerts, accept/complete
- inReach: MapShare webhook intake + SMS reply
- Stripe: payments + Connect for operator payouts
- 5–10 recovery operators onboarded manually in Ontario

### Phase 2 — Growth (Months 4–6)
**Goal:** Improve reliability, expand operator supply, add retention features

- Ratings & reviews
- Push notifications (Firebase)
- Job history for riders and operators
- Pre-trip filing ("I'm heading into [area], expected return [time]")
- Expand to BC, Alberta
- Marketing: partner with off-road clubs, ATV dealers, trail associations

### Phase 3 — Scale (Months 7–12)
**Goal:** US expansion, premium features, community layer

- US market launch (Pacific Northwest, Colorado, Arizona — high off-road density)
- Bluetooth inReach API integration (no manual MapShare setup needed)
- Season pass / subscription for frequent riders
- Community rescue network (volunteer peer-to-peer, Trillium-style)
- Surge pricing and demand analytics
- Operator mobile app (replace web dashboard)

---

## 8. Jira-Style Stories

> Format: `[EPIC] Story Title`
> Each story includes: **As a** / **I want** / **So that** + Acceptance Criteria + Estimate

---

### EPIC: TR-1 — Rider Authentication

---

**TR-101 — Rider Account Creation**
- **As a** rider, **I want** to create an account with email and password, **so that** my rescue history and payment info are saved.
- **Acceptance Criteria:**
  - User can register with email, password, name, and phone number
  - Email verification sent on signup
  - Duplicate email returns a clear error
  - Password minimum 8 characters enforced
- **Estimate:** 3 points

---

**TR-102 — Rider Login / Session Management**
- **As a** rider, **I want** to log in and stay logged in, **so that** I don't have to re-authenticate on every use.
- **Acceptance Criteria:**
  - JWT issued on login, stored securely on device
  - Session expires after 30 days of inactivity
  - "Forgot password" flow sends reset email
- **Estimate:** 2 points

---

**TR-103 — Rider Profile Setup**
- **As a** rider, **I want** to save my vehicle types and inReach contact info, **so that** rescue requests are pre-populated.
- **Acceptance Criteria:**
  - Rider can add one or more vehicles (type, make, year, color)
  - Optional: save inReach email address for satellite linking
  - Profile editable at any time
- **Estimate:** 2 points

---

### EPIC: TR-2 — Rescue Request (Cell Coverage)

---

**TR-201 — GPS Location Detection**
- **As a** rider, **I want** the app to automatically detect my GPS location, **so that** I don't have to type it in when I'm stressed.
- **Acceptance Criteria:**
  - App requests location permission on first launch
  - Location auto-populates on "Request Rescue" screen
  - Manual override (drag pin) available if GPS is inaccurate
  - Location displayed as coordinates + nearest trail name if resolvable
- **Estimate:** 3 points

---

**TR-202 — Vehicle & Situation Selection**
- **As a** rider, **I want** to specify my vehicle type and situation, **so that** the operator knows what equipment to bring.
- **Acceptance Criteria:**
  - Vehicle type picker: Motorcycle, ATV, UTV/SxS, 4x4 Truck/SUV, Dirt Bike, Other
  - Situation picker: Stuck (mud/sand/snow), Mechanical breakdown, Crash/rollover, Flat tire, Ran out of fuel, Other
  - Free-text notes field (255 char max)
  - Photo upload (optional, max 3 photos)
- **Estimate:** 3 points

---

**TR-203 — Submit Rescue Request**
- **As a** rider, **I want** to submit my request and see confirmation, **so that** I know help has been notified.
- **Acceptance Criteria:**
  - Tapping "Request Rescue" triggers job creation in backend
  - Rider sees "Looking for operator..." loading state
  - On operator match: name, photo, ETA, phone number displayed
  - If no operator found in 5 min: rider notified with fallback contact options
- **Estimate:** 5 points

---

**TR-204 — Live Operator Tracking**
- **As a** rider, **I want** to see the operator's location on a map as they approach, **so that** I know help is actually coming.
- **Acceptance Criteria:**
  - Map shows rider pin and operator pin in real time
  - Operator location updates every 30 seconds via WebSocket
  - ETA recalculates as operator moves
  - Rider can call operator directly from this screen
- **Estimate:** 5 points

---

### EPIC: TR-3 — inReach / Satellite Integration

---

**TR-301 — Inbound MapShare Webhook Handler**
- **As a** backend system, **I want** to receive and parse inReach MapShare messages, **so that** satellite-originated rescue requests are handled automatically.
- **Acceptance Criteria:**
  - POST endpoint `/webhooks/inreach` accepts Twilio SMS webhook payload
  - Parses GPS coordinates from Garmin MapShare message format
  - Extracts IMEI or sender identifier
  - Creates a Job record in the database
  - Handles malformed/non-MapShare messages gracefully (logs, no crash)
  - Unit tested with real Garmin MapShare message samples
- **Estimate:** 8 points

---

**TR-302 — Coordinate Parsing & Validation**
- **As a** backend system, **I want** to extract and validate GPS coordinates from inReach messages, **so that** operators are sent to the right location.
- **Acceptance Criteria:**
  - Parses Garmin MapShare URL and extracts lat/lng
  - Validates coordinates are within supported service regions
  - Falls back to text parsing if URL format changes
  - Logs raw message alongside parsed result for debugging
- **Estimate:** 5 points

---

**TR-303 — Satellite Job Dispatch**
- **As a** backend system, **I want** to dispatch a satellite-originated job to the nearest operator, **so that** inReach users get the same rescue experience as app users.
- **Acceptance Criteria:**
  - Satellite job enters same dispatch queue as app-originated jobs
  - Nearest online operator within service area notified
  - Job tagged as "satellite origin" for tracking purposes
  - If no operator available, escalation SMS sent to admin
- **Estimate:** 3 points

---

**TR-304 — Confirmation Reply to Rider's inReach**
- **As a** rider using inReach, **I want** to receive a text back on my device confirming help is coming, **so that** I'm not left wondering if my message got through.
- **Acceptance Criteria:**
  - On operator acceptance, system sends SMS reply via Twilio to originating inReach number
  - Message format: "TrailRescue: [Operator Name] is on the way. ETA: [X] min. They will call [rider phone] on arrival."
  - Message under 160 chars (single SMS)
  - Delivery failure logged; admin alerted if reply fails
- **Estimate:** 3 points

---

**TR-305 — inReach Setup Guide (In-App)**
- **As a** rider, **I want** in-app instructions for setting up my inReach to work with TrailRescue, **so that** I can configure it before I head out.
- **Acceptance Criteria:**
  - Setup guide accessible from profile screen
  - Step-by-step: add TrailRescue as an inReach contact, configure preset message
  - Shows TrailRescue's dedicated SMS number and email endpoint
  - Screenshots or illustrations for each step
  - Tested against Garmin inReach Mini 2 and inReach Messenger
- **Estimate:** 3 points

---

### EPIC: TR-4 — Operator Registration & Management

---

**TR-401 — Operator Account Registration**
- **As a** recovery operator, **I want** to register my business on TrailRescue, **so that** I can receive job leads.
- **Acceptance Criteria:**
  - Web form: business name, contact name, email, phone, province/state
  - Upload: proof of business (business number or license photo)
  - Upload: proof of insurance
  - Account set to "Pending Review" until admin approves
  - Approval/rejection email sent within 48 hours
- **Estimate:** 5 points

---

**TR-402 — Service Area Setup**
- **As an** operator, **I want** to draw my service area on a map, **so that** I only receive jobs I can actually reach.
- **Acceptance Criteria:**
  - Map polygon drawing tool (Google Maps API)
  - Can define up to 3 service zones
  - Zones saved and visualized back to operator
  - Admin can override/adjust zones
- **Estimate:** 5 points

---

**TR-403 — Equipment & Capability Profile**
- **As an** operator, **I want** to list my equipment and vehicle capabilities, **so that** the dispatch engine sends me appropriate jobs.
- **Acceptance Criteria:**
  - Checkboxes: can recover motorcycle, ATV/UTV, 4x4 truck, overlander, heavy equipment
  - Checkboxes: has winch, flatbed, trailer, off-road recovery truck
  - Max recovery distance (km) from trailhead
  - Base rate ($/hour or flat rate) displayed to riders
- **Estimate:** 3 points

---

**TR-404 — Online / Offline Toggle**
- **As an** operator, **I want** to go online and offline with one tap, **so that** I only receive jobs when I'm available.
- **Acceptance Criteria:**
  - Prominent toggle on dashboard home
  - Status persists across sessions
  - Automatically goes offline after 12 hours of inactivity with notification
  - Dispatch engine only contacts online operators
- **Estimate:** 2 points

---

**TR-405 — Job Alert & Accept / Decline**
- **As an** operator, **I want** to receive job alerts with rider details and be able to accept or decline, **so that** I can manage my workload.
- **Acceptance Criteria:**
  - Push notification + in-dashboard alert on new job
  - Alert shows: rider location (map pin), vehicle type, situation, distance from operator
  - Accept / Decline buttons with 2-minute countdown
  - If declined or timeout, job moves to next nearest operator
  - Accepted job shows rider contact info and navigation link
- **Estimate:** 8 points

---

### EPIC: TR-5 — Payments

---

**TR-501 — Rider Payment Method**
- **As a** rider, **I want** to save a credit card in the app, **so that** payment is automatic after a rescue.
- **Acceptance Criteria:**
  - Stripe Elements card input (no raw card data touches TrailRescue servers)
  - Card saved as Stripe payment method on rider profile
  - Rider can update or remove card
- **Estimate:** 3 points

---

**TR-502 — Job Pricing & Invoice**
- **As a** rider, **I want** to know the estimated cost before confirming, **so that** there are no billing surprises.
- **Acceptance Criteria:**
  - Estimated price shown based on operator's rate + distance before job confirmed
  - Final invoice generated on job completion
  - Invoice emailed to rider
  - Satellite-origin jobs: payment collected via post-rescue email link
- **Estimate:** 5 points

---

**TR-503 — Operator Payouts (Stripe Connect)**
- **As an** operator, **I want** to receive payment automatically after each completed job, **so that** I don't have to chase riders for payment.
- **Acceptance Criteria:**
  - Operator onboards via Stripe Connect Express
  - 80% of job fee released to operator on job completion (20% platform fee)
  - Payout within 2 business days
  - Earnings dashboard shows job history and payout status
- **Estimate:** 8 points

---

### EPIC: TR-6 — Admin & Operations

---

**TR-601 — Admin Operator Approval Queue**
- **As an** admin, **I want** to review and approve operator applications, **so that** only legitimate businesses are listed.
- **Acceptance Criteria:**
  - Admin dashboard lists pending applications
  - View uploaded documents inline
  - Approve / Reject with reason
  - Automated email sent on decision
- **Estimate:** 5 points

---

**TR-602 — Satellite Message Logging**
- **As an** admin, **I want** to see a log of all inbound satellite messages, **so that** I can debug failed rescues.
- **Acceptance Criteria:**
  - Log shows: timestamp, raw message, parsed coords, job created (Y/N), operator dispatched
  - Filterable by date, status
  - Failed parses flagged for manual review
- **Estimate:** 3 points

---

**TR-603 — No-Operator Escalation**
- **As a** system, **I want** to escalate a job when no operator is available, **so that** a stranded rider is never silently abandoned.
- **Acceptance Criteria:**
  - If no operator accepts within 5 minutes, admin receives SMS alert
  - Rider (or inReach device) receives message: "No operator currently available in your area. Please call 911 if this is an emergency. Our team has been alerted."
  - Job remains open for manual dispatch by admin
- **Estimate:** 5 points

---

## 9. Tech Stack

| Layer | Technology | Rationale |
|---|---|---|
| Backend | Java 21 / Spring Boot 3 | Your existing expertise |
| Database | PostgreSQL | Relational, geospatial (PostGIS) |
| Hosting | Railway or Render | Simple deploy, scales with usage |
| Rider App | React Native (Expo) | Single codebase for iOS + Android |
| Operator Dashboard | React + Tailwind | Web-first, fast to build |
| SMS / Webhook | Twilio | inReach MapShare goes to Twilio number |
| Email Webhook | Mailgun | Fallback for email-based MapShare |
| Payments | Stripe + Stripe Connect | Rider charging + operator payouts |
| Push Notifications | Firebase Cloud Messaging | Cross-platform, free tier sufficient |
| Maps | Google Maps API | Routing, ETA, polygon drawing |
| Geospatial Queries | PostGIS | Nearest operator lookup by lat/lng |

---

## 10. Business Model

### Revenue Streams

**Platform Commission (primary)**
- 20% of each rescue job value
- Operator sets their own rate; rider sees total price
- Example: $200 rescue → $160 to operator, $40 to TrailRescue

**Rider Subscription (Phase 2)**
- ~$9.99/month or $59.99/season pass
- Perks: waived booking fee, priority dispatch, pre-trip filing
- Targets frequent riders and overlanders

**Operator Listing (optional future)**
- Featured placement in operator directory
- Promotional tier for high-demand seasons

### Unit Economics (Estimated)
| Metric | Estimate |
|---|---|
| Average rescue job value | $150–$300 |
| Platform take (20%) | $30–$60 per job |
| Target: 10 jobs/day at scale | $300–$600/day |
| Monthly at scale | $9,000–$18,000 MRR |

---

## 11. Risks & Mitigations

| Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|
| Low operator supply at launch | High | High | Manually recruit 5–10 operators before launch; offer reduced commission for first 6 months |
| Garmin changes MapShare format | Medium | High | Log all raw messages; build parser with fallback; monitor Garmin changelog |
| Rider in genuine danger expects emergency services | High | Critical | Clear disclaimer: "TrailRescue is not a 911 service"; escalation message always includes 911 reference |
| Stripe Connect payout disputes | Medium | Medium | Clear job completion criteria; photo confirmation on job close |
| Geographically sparse coverage | High | Medium | Launch in single high-density region (Ontario trails) before expanding |
| inReach reply SMS fails to deliver | Medium | Medium | Log failures; admin alert; no silent failures |
| Liability for failed rescues | Medium | High | Terms of Service; TrailRescue is a marketplace, not a rescue service; operators carry own insurance |
