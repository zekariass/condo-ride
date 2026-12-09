# Condo Ride — Product Requirements Specification

**Document:** Product requirements and experience baseline
**Version:** 2.0
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions listed in the decision register
**Date:** 2026-12-07
**Initial market:** Addis Ababa, Ethiopia
**Initial currency:** Ethiopian birr (ETB)
**Primary product:** Community-based shared transportation and commuting marketplace

**Companion documents (read together):**

| Document | Owns |
|---|---|
| [README.md](README.md) | Document map, labelling conventions, v2.0 review summary |
| This document | What the product must do and why |
| [CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) | Architecture, modules, state machines, matching, real-time, security |
| [CONDO_RIDE_DATABASE_DESIGN.md](CONDO_RIDE_DATABASE_DESIGN.md) | Schema, constraints, indexes, data dictionary |
| [CONDO_RIDE_API_SPECIFICATION.md](CONDO_RIDE_API_SPECIFICATION.md) | API conventions, endpoint catalogue, critical contracts |
| [CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) | Payments, wallets, ledger, commission, settlement, payouts, reconciliation |
| [CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) | Regulatory findings (with sources) and market context |
| [CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md) | Phased plan, MVP cut, decision register (`D-xx`), assumptions |

**Labels used in this document**

- **[AGREED]** — a previously agreed business requirement. Do not change without explicit business approval.
- **[VERIFIED]** — a fact checked against a cited source in the regulatory/market review.
- **[ASSUMPTION]** — believed true but not yet confirmed; must be validated before it is relied on in production.
- **[RECOMMENDATION]** — the design team's proposal, adopted as the working baseline unless the business rejects it.
- **[OPEN D-xx]** — an unresolved decision, tracked in the decision register.
- **Phase tags** — `MVP`, `P2`, `P3` show when a capability is delivered (see the roadmap). A requirement without a phase tag applies from the MVP.

---

## 1. Instructions for the design and implementation team

1. Treat this document as the product baseline. Where it conflicts with an older note or conversation, this version wins; where it conflicts with an **[AGREED]** item from earlier discussions, raise it rather than silently changing it.
2. Implement every value marked *configurable* as configuration with a validated default, never as a hardcoded constant. Default values in this document are **starting values to validate in the pilot**, not policy.
3. Build in vertical slices (see the roadmap). Do not scaffold all modules before a passenger can book and complete a real ride end-to-end.
4. Do not build flexible pooling, automatic multi-request clustering or in-progress joining until the fixed-corridor booking flow has run in the pilot.
5. Do not activate passenger credit, the passenger deposited wallet, or driver withdrawals of deposited funds until the regulatory gates in Section 16 are cleared and recorded.
6. Do not start real-passenger operations until the legal and licensing conditions in the regulatory review are confirmed by qualified Ethiopian counsel (decision `D-01`).

## 2. Product vision

Condo Ride is a community-based shared transportation platform initially focused on people living in condominium sites and other residential communities in Addis Ababa.

The product helps passengers who travel in similar directions at similar times find and share a suitable vehicle. It connects them with approved drivers of cars and minibuses, supporting both planned commuting and spontaneous journeys.

Condo Ride is not intended to be another conventional taxi-hailing application. Its differentiation is the combination of:

- Residential-community and condominium-based discovery from named pickup hubs.
- Predictable morning and evening commuting with recurring seat bookings.
- Per-seat shared fares that are cheaper than a private ride and more reliable than waiting at a minibus queue.
- Instant and near-departure ride discovery alongside scheduled journeys.
- Cash-first operation with strong commission controls, and a smooth path to digital payment (telebirr and other methods through Chapa and ArifPay).
- Driver wallets, transparent earnings and loyalty programmes.

**Product positioning:** *Your Community. Your Route. Your Ride.*

## 3. Problem, opportunity and local context

Residents of large condominium sites (for example Ayat, Jemo, Koye Feche, Tulu Dimtu, Summit, Gelan and similar sites — the exact launch sites are `D-02`) often live far from their workplaces and depend on minibus queues, transfers and expensive private rides. Many residents travel from the same site towards a small number of destinations (for example Bole, Megenagna, Piassa, Mexico, Kazanchis, CMC) at the same morning and evening times.

Condo Ride coordinates this demand while making the journey commercially worthwhile for drivers. It must not assume passengers will accept long waits or detours simply to save money: reliability, clear departure times, safety, transparent pricing and trust drive adoption.

### 3.1 Local transport practices the product must respect [ASSUMPTION — validate in user research]

- **Shared minibuses ("taxi" in everyday Amharic usage) depart when full** from terminals ("tera") on assigned routes at city-set tariffs (ETB 4.5–65 per ride, frozen in 2026 — **[VERIFIED — secondary]**). A minimum-occupancy rule ("go when enough seats are booked") is familiar to passengers and drivers.
- **Ride-hailing cars may not stop at bus terminals or on main roads** in Addis Ababa (fines reported up to ETB 4,000) **[VERIFIED — secondary, REG-04]**. Pickup hubs must be lawful stopping places.
- **"Taxi" is ambiguous.** In Addis it usually means the blue-and-white shared minibus, while app users may mean a car. The UI must use unambiguous labels (for example "Car — up to 4 passengers" and "Minibus — up to 11 passengers"), in Amharic and English.
- **Ride-hailing passengers expect an upfront fixed price**, not a meter. Haggling exists in informal transport; Condo Ride fares are fixed at booking.
- **Cash is dominant**, and telebirr is the most widely used mobile-money method (see the market review). Digital payment adoption should be encouraged, not required.
- **Small change is scarce.** Fares should be rounded to whole birr (the configured rounding step defaults to 1 ETB; 5 ETB is an option).
- **Addresses are landmark-based.** People describe places by condominium site, block number, gate, church, school, square or bus stop, not by street address.
- **Minibuses often carry an assistant ("weyala")** who collects fares and manages boarding. The driver role should support a delegated assistant (`P2`).
- **Many drivers do not own the vehicle they drive.** Vehicle-owner authorisation is part of onboarding.

### 3.2 Success is measured by repeat completed journeys

The business must validate demand and operating permissions in each launch area before scaling. Success means repeat completed journeys, viable driver earnings, useful occupancy and reliable service — not downloads.

## 4. Product objectives

### 4.1 Primary objectives

1. Enable passengers to find and book affordable shared journeys from their residential communities.
2. Support advance (scheduled and recurring) booking and immediate/near-departure booking.
3. Make it easy for approved drivers to publish journeys and fill seats.
4. Increase vehicle utilisation while keeping detours, waiting and uncertainty within configurable limits.
5. Support cash and digital payments through Chapa and ArifPay, with optional passenger and driver wallets. **[AGREED]**
6. Protect platform commission from uncollected cash-ride liabilities. **[AGREED]**
7. Encourage repeat usage and driver reliability through configurable rewards. **[AGREED]**
8. Give operations staff effective tools for verification, monitoring, finance reconciliation, support and demand analysis.

### 4.2 Secondary objectives

- Build trusted residential communities and recurring commuter groups.
- Help drivers find return journeys and reduce empty return trips.
- Let passengers request a journey when no suitable published journey exists.
- Provide a foundation for corporate commuting and commuter passes later.

## 5. Scope and non-goals

### 5.1 Capability scope by phase

| Capability | MVP (pilot) | P2 (growth) | P3 (advanced) |
|---|---|---|---|
| One mobile app, passenger + approved driver roles | ✔ | | |
| Amharic and English UI; Ethiopian time/calendar display option | ✔ | Afaan Oromo | |
| Phone-number OTP accounts, driver/vehicle verification | ✔ | Fayda eKYC if available (`D-16`) | |
| Communities, pickup hubs, landmarks, fixed corridors | ✔ | | |
| **Browse rides** | ✔ | | |
| **Find me a ride** — ranked published rides + ask opted-in available drivers | ✔ | | |
| **Request a ride** — open request, driver offers, passenger accepts | ✔ | | |
| Scheduled, immediate and departing-soon rides | ✔ | | |
| Recurring ride schedules (driver) | ✔ | | |
| Recurring seat bookings (passenger subscribes to a schedule) | ✔ | | |
| Group booking (multiple seats) | ✔ | | |
| Booking for another person | | ✔ | |
| Waitlist | | ✔ | |
| Commute groups (invite, membership, replacement drivers) | | ✔ | |
| Joining a ride already in progress | | ✔ (behind flag) | |
| Segment-aware seat reuse along a corridor | | ✔ | |
| Flexible pickup/drop-off pooling, automatic request clustering | | | ✔ |
| Cash payment and cash commission liability with both thresholds | ✔ | | |
| Chapa integration | ✔ | | |
| ArifPay integration | ✔ (second adapter, before pilot payments go live) | | |
| Driver wallet: prepaid deposits, settlement of liabilities, earnings, payouts | ✔ | | |
| Passenger promotional balance | ✔ | | |
| Passenger deposited wallet (top-ups) | Built behind a flag; activation gated (`D-05`) | ✔ if cleared | |
| Pay for several recurring occurrences in one checkout | | ✔ | |
| Driver rewards: `CASH_REWARD`, `COMMISSION_FREE_JOURNEY` | ✔ | | |
| Passenger campaigns: cashback, wallet credit, referral, group discount | Cashback + referral | Wallet credit + group discount | Loyalty tiers |
| Passenger credit | Data model only, disabled | | Only after approval (`D-07`) |
| Live tracking, push + SMS fallback, boarding PIN/QR (offline-capable) | ✔ | | |
| Ratings, support cases, SOS, trip sharing link | ✔ | | |
| Admin console (operations, verification, finance, support) | ✔ | | |
| Corporate commuting, commuter passes, family wallet | | | ✔ |

Section 24 explains the reasoning behind this MVP cut; the roadmap document details it.

### 5.2 Non-goals

- General public transit ticketing, parcel/courier, home services.
- AI-based matching. Matching is a geographic and optimisation problem; use deterministic, explainable algorithms.
- Unrestricted dynamic pooling with arbitrary stops.
- Passenger credit activation before legal and compliance approval. **[AGREED]**
- Multiple countries or currencies at launch.
- Three-wheelers (bajaj) and motorbikes.

## 6. Users, roles and permissions

Role permissions are enforced by the backend. The mobile UI hiding a feature is never sufficient.

### 6.1 Passenger

A passenger can:

- Register with a mobile phone number (Ethio Telecom `+2519…` or Safaricom Ethiopia `+2517…` numbers) and OTP.
- Choose language (Amharic or English) and time/calendar display (Section 8.2).
- Join one or more communities where permitted.
- Save places, routes and preferred pickup hubs; enable route alerts.
- **Browse rides**, use **Find me a ride**, or **Request a ride**, all from the same search criteria. **[AGREED]**
- Book one or more seats; subscribe to a recurring schedule for commuting.
- Pay by cash, by a digital method through Chapa or ArifPay (telebirr, CBE Birr, M-Pesa, cards and others the provider enables), or with wallet/promotional balance where enabled.
- Manage bookings, cancellations, refunds, rewards and wallet activity.
- Rate and report a driver or journey; share trip details with trusted contacts by link or SMS.

### 6.2 Driver

A driver can use driver features only after verification and approval. A driver can:

- Apply as an eligible operator type (eligible types depend on `D-01`/`D-03`; see Section 9).
- Submit identity, licence, vehicle, insurance, inspection and operating documents; register one or more vehicles, including vehicles they drive with the owner's authorisation.
- Set availability windows and explicitly opt in or out of instant matching and ride-request notifications. **[AGREED]**
- Publish scheduled, recurring and immediate rides; respond to passenger requests with concrete offers.
- Set the route, stops, departure, seats and fare within platform rules.
- Verify boarding, mark no-shows, confirm cash collection, start and complete rides.
- View earnings, the driver wallet, cash commission liabilities, cash-ride eligibility, settlements, payouts and reward progress. **[AGREED]**

A driver account may also book rides as a passenger; a driver cannot book their own ride, and self-booked rides never count for rewards.

### 6.3 Minibus assistant (`P2`)

A driver may delegate boarding verification and cash-collection confirmation to a registered assistant linked to a specific vehicle. The driver remains accountable for liabilities.

### 6.4 Administrative and operations staff

Staff accounts are separate from passenger/driver accounts, use MFA, and are role-based with optional scope (for example limited to one community):

| Role | Main permissions |
|---|---|
| Platform administrator | Global configuration, staff roles, feature flags, policy |
| Operations manager | Communities, hubs, corridors, ride monitoring and intervention within scope |
| Verification officer | Driver and vehicle document review and decisions |
| Finance officer | Reconciliation, refunds, settlements, payouts, adjustments (subject to dual approval) |
| Finance approver | Approves adjustments, write-offs, payouts above threshold, cash-limit overrides |
| Support agent | Cases, disputes, cancellations, account assistance; limited personal data |
| Safety officer | Incidents, SOS response, account restrictions for safety |
| Analyst | Read-only reports with pseudonymised data where possible |

## 7. Core concepts and terminology

Use these terms consistently in code, UI copy and documentation.

| Term | Meaning |
|---|---|
| Community | A condominium site or other approved residential area used for local discovery and operations. |
| Place | Any named location: pickup hub, landmark, destination or stop. Has Amharic and English names, aliases and a map point. |
| Pickup hub | A place approved for boarding, such as a condominium gate, block entrance, parking area or nearby landmark. |
| Corridor | An admin-approved origin-to-destination path with an ordered list of stops. Corridors are versioned. |
| Ride | One vehicle journey instance published by a driver, with corridor version, stops, departure, vehicle, seats and fare. |
| Recurring schedule | A driver's template that generates separate ride instances for selected days. A schedule is never bookable itself. **[AGREED]** |
| Recurring seat booking | A passenger's standing reservation on a recurring schedule that generates a separate booking for each ride instance. |
| Booking | A passenger's reservation of one or more seats on one ride instance. |
| Search criteria | The shared journey criteria (origin, destination, time window, seats, vehicle preference, maximum fare, walking distance, payment preference) used by all three discovery paths. |
| Ride request | A passenger's expressed demand for a journey that is not yet covered by a booking. Has a mode: `INSTANT` (created by Find me a ride when asking available drivers; short expiry) or `SCHEDULED` (created by Request a ride; longer expiry). |
| Ride offer | A driver's concrete response to a ride request: an existing ride or a fully specified proposed ride, with a fare and expiry. |
| Candidate | Any item shown in search results. A candidate is never a booking. |
| Discovery filter | A computed view of rides (Newly published, Scheduled, Departing soon, On the way, Available seats). Never a separate entity or lifecycle state. **[AGREED]** |
| Cash commission liability | The platform commission a driver owes after a completed cash ride, unless waived by a commission-free journey reward. **[AGREED]** |
| Driver prepaid balance | Money a driver deposits to settle commission. Usable only for Condo Ride charges. |
| Driver earnings balance | Money owed to the driver: digital fares net of commission, plus cash rewards. Paid out to the driver. |
| Passenger deposited balance | Real money a passenger has added to the Condo Wallet (activation gated, Section 16.3). |
| Promotional credit | Non-cash value granted by Condo Ride, tracked separately from deposited money. |

## 8. Ethiopian market adaptation

### 8.1 Language

- MVP: Amharic (default for new installs where the device locale is Amharic) and English, switchable at any time. Afaan Oromo in `P2` (`D-17`).
- All place names, hub instructions, notifications, SMS templates, receipts and legal terms exist in both languages. SMS templates must fit Ethiopic-script message lengths (Unicode SMS segments are short), so keep critical SMS templates brief.
- Search must match Amharic script, English names and common transliteration variants (for example "Megenagna", "Megenaña", "መገናኛ").

### 8.2 Time and calendar

- The service timezone is East Africa Time (`Africa/Addis_Ababa`, UTC+3, no daylight saving). **[VERIFIED — secondary]**
- Many Ethiopians tell time in the local convention, where the day's hours are counted from about 6:00 (so 7:00 international is "1 o'clock"), and use the Ethiopian calendar. **[VERIFIED — secondary, market review §6]** The app must:
  - Let the user choose **International time** or **Ethiopian time** display, and **Gregorian** or **Ethiopian** calendar display.
  - Always show which convention is in use (for example "7:30 AM" vs "ጠዋት 1:30") in booking confirmations, SMS and receipts, to avoid missed rides.
  - Store all times in UTC; conversion is presentation only.
- Departure-time disputes are a known risk; booking confirmations should state both conventions when Ethiopian time display is active.

### 8.3 Places and addresses

- Passengers pick a **named pickup hub** or landmark by default, not a street address. **[AGREED]**
- Places carry Amharic and English names, aliases, sub-city (ክፍለ ከተማ) and woreda, a map point and boarding instructions (for example "Ayat Site 2, Gate 3 — next to the pharmacy").
- Condominium addresses may include site, block and house number. Store these only in the passenger's private saved places; never expose them to drivers or other passengers.
- A passenger may drop a pin when no hub fits (requests and Find me a ride). Drivers then see the pin and the nearest named landmark.
- Operations staff curate the gazetteer of hubs, landmarks and destinations per launch community. Third-party geocoding is a fallback only (see the technical design).

### 8.4 Phones, connectivity and devices [ASSUMPTION — validate]

- Most users are on Android, often low- to mid-range devices with limited storage and expensive data. Android is the primary MVP platform; iOS is supported from the same codebase.
- Mobile data can be slow, intermittent or briefly unavailable. The app must:
  - Use small payloads, cache reference data (communities, hubs, corridors) and work in a read-only degraded mode.
  - Let drivers download the passenger manifest and boarding codes before departure and **verify boarding offline**, syncing later.
  - Queue driver actions (boarded, no-show, cash collected, completed) with device timestamps and replay them when connectivity returns.
  - Send SMS for critical events (booking confirmed, ride cancelled, driver arriving, payment received) where push may fail.
  - Offer a low-data mode that disables live map tiles and reduces location refresh.

### 8.5 Payments landscape

- Cash is the default fallback and is always supported unless the ride or driver restricts it (for example, when a driver is cash-ineligible).
- Digital payments go through Chapa and ArifPay **[AGREED]**, which aggregate local methods such as telebirr, CBE Birr, M-Pesa, bank transfers and cards. Exact methods per provider must be confirmed during merchant onboarding (`D-08`).
- Mobile-money approvals (for example a telebirr USSD or app prompt) can take a minute or more and may confirm late. Payment holds and late-confirmation handling are designed for this (Section 13.2).

## 9. Vehicle categories, operator types and eligibility

### 9.1 Categories

The platform supports admin-configurable vehicle categories. Initial configuration (illustrative, `D-03`):

| Category code | Label (EN / AM) | Illustrative max passenger seats |
|---|---|---|
| `CAR` | Car / መኪና | 4 |
| `MINIVAN` | Minivan / ሚኒቫን | 6–7 |
| `MINIBUS` | Minibus / ሚኒባስ | 11–12 |

Seat counts are examples, not legal capacities. **The approved passenger capacity of each vehicle is set by verification from its documents** (excluding the driver) and controls seat availability. **[AGREED]** Earlier examples (100 ETB car, 75 ETB minibus, 12% commission) are illustrative only and must not be hardcoded. **[AGREED]**

### 9.2 Operator types and legal eligibility [OPEN D-01, D-03]

Federal law requires a transport business licence for carrying passengers for payment (Proclamation 1274/2022) **[VERIFIED — primary]**. In Addis Ababa, ride-hailing platforms need a Transport Bureau operator permit **[VERIFIED — secondary]**. Paid carriage in private-plate (Code-2) cars was reported as not permitted, and cost-sharing carpooling is unresolved. Minibuses run on assigned routes at city tariffs, and no rule allowing app booking off-route was found (REG-01 to REG-05). Until counsel confirms:

- The product supports configurable **operator types** (for example `LICENSED_RIDE_HAILING_CAR`, `TAXI`, `CONTRACT_MINIBUS`, `PRIVATE_CAR`) with per-type required documents, allowed vehicle categories and feature flags.
- Only operator types cleared by counsel are enabled in production.
- **[RECOMMENDATION]** Launch with licensed commercial vehicles (licensed ride-hailing/taxi cars and contract-licensed minibuses such as staff-service minibuses), and keep private-car carpooling disabled until it is explicitly cleared.

### 9.3 Driver documents (configurable per operator type)

Typical Ethiopian documents to support (final list per `D-03`):

- National ID or Fayda digital ID; passport for foreign nationals.
- Driving licence with the grade required for the vehicle and passenger carriage, and its expiry.
- Vehicle ownership booklet ("libre", ሊብሬ) and plate details.
- Annual technical inspection certificate ("bolo", ቦሎ) and expiry.
- Compulsory third-party motor insurance and any passenger cover, with expiry.
- Operating licence/permit for the operator type (for example a ride-hailing or contract transport licence).
- Owner's authorisation when the driver is not the vehicle owner.
- Taxpayer Identification Number (TIN), where required for payouts or tax.
- A recent photo; a police clearance if required by policy.

Expired mandatory documents automatically block new publishing and offers; existing confirmed rides follow the expiry policy (default: rides before expiry continue; rides after expiry are flagged to operations 72 hours ahead).

## 10. Ride discovery and operating models

### 10.1 Hybrid discovery and fulfilment model [AGREED]

The product uses a **hybrid shared-ride marketplace** with three complementary passenger paths that share one set of search criteria and the same booking, pricing, seat-inventory, payment, safety and cancellation rules:

1. **Browse rides** — compare published rides and choose one.
2. **Find me a ride** — Condo Ride ranks the best published rides and, where enabled, asks opted-in available drivers to make offers. The passenger reviews and confirms one option.
3. **Request a ride** — when nothing suitable exists, the passenger posts a request; eligible drivers respond with concrete offers; the passenger accepts or declines.

The passenger can switch between paths without re-entering criteria.

**No silent assignment [AGREED].** Matching may search, rank and recommend automatically, but it never assigns a driver, creates a confirmed booking or charges the passenger without the passenger's explicit acceptance of a concrete proposal. An auto-book preference is out of MVP scope; if added later it requires separate informed opt-in with maximum fare, time window, payment method and cancellation terms.

**Design refinement [RECOMMENDATION].** The "driver-backed proposals" of Find me a ride and the driver responses of Request a ride are the **same mechanism**: a ride request (mode `INSTANT` or `SCHEDULED`) that eligible drivers answer with ride offers. This keeps one demand model, one offer lifecycle and one acceptance flow, and avoids two parallel driver-response systems.

### 10.2 Shared search criteria

- Origin and destination: a hub/landmark/place, or a pin.
- Date and time window, with semantics: *leave after*, *arrive by* or *around*.
- Number of seats (1 to the category maximum).
- Vehicle category preference (any / car / minibus).
- Optional maximum fare per seat.
- Acceptable walking distance to a hub (default 500 m, configurable).
- Payment preference (cash / digital / any), so cash-ineligible drivers are filtered appropriately.

### 10.3 Browse rides

Shows published rides that serve the passenger's pickup and drop-off in order, within the time window, with enough seats and an open booking window.

Filters or tabs (computed views, not entities) **[AGREED]**:

- **Newly published** — published in the last N hours (default 12) and still bookable.
- **Scheduled** — future rides, including tomorrow and later.
- **Departing soon** — departure within the configured window (default 30 minutes).
- **On the way** — rides in progress that accept joining (`P2`; hidden in MVP).
- **Available seats** — rides with at least the requested number of free seats.

Each result shows: departure time at the passenger's pickup, pickup and drop-off places with walking distance, corridor name, vehicle category, colour and partial plate, driver first name, rating and verification badge, free seats, fare per seat and total, accepted payment methods, minimum-occupancy condition if any, and whether the ride is scheduled or departing soon.

### 10.4 Find me a ride

1. The passenger taps **Find me a ride** with their criteria.
2. The system immediately returns **ranked published rides** with an explanation of trade-offs: walking distance, pickup time versus the requested window, fare, seats, and the driver's reliability.
3. If the request is immediate or near-term (default: departure within 60 minutes) and instant matching is enabled for the corridor or area, the passenger can also **ask available drivers** (default on). This creates an `INSTANT` ride request and notifies a small batch of opted-in, verified, available drivers whose location, direction, vehicle and seats fit.
4. The screen shows "Asking N nearby drivers…". Driver identities are not shown until a driver makes an offer, and a driver is never shown as confirmed.
5. Offers arrive in real time, each with driver, vehicle, pickup point, estimated pickup time, fare and expiry.
6. The passenger selects a published ride or accepts an offer. Acceptance revalidates everything and enters the standard booking flow.
7. If nothing suitable arrives before expiry (default 5 minutes), the passenger is offered **Request a ride** with the same criteria, or a wider time window.

A driver who is unverified, not opted in, offline, cash-ineligible for a cash passenger, lacking seats or an eligible vehicle, or heading in an incompatible direction is never presented or notified. Proximity alone is never sufficient. **[AGREED]**

### 10.5 Request a ride

- Created from the current criteria, optionally adjusted: wider time window, flexible pickup (nearby hubs), maximum fare, and expiry (default: the earlier of 24 hours or the window start minus 30 minutes).
- Visible lifecycle: `OPEN` → `OFFERED` → `ACCEPTED` → `FULFILLED`, or `CANCELLED` / `EXPIRED`. **[AGREED, names refined]**
- Eligible drivers (availability, service area, route compatibility, vehicle, seats, cash eligibility) are notified in batches and can browse compatible open requests in a **request inbox**.
- A driver responds with either an **existing published ride** that serves the request or a **proposed ride** (corridor, stops, departure, vehicle, seats, fare within bounds). A proposed ride is published when the passenger accepts it, so other passengers can then book remaining seats.
- The passenger compares offers and accepts one or declines. Acceptance enters the normal booking flow; it cannot bypass vehicle eligibility, pricing, capacity, payment or safety controls. **[AGREED]**
- Accepting one offer marks the others `SUPERSEDED` and notifies their drivers.
- Drivers are not penalised for not responding unless a separately approved reliability policy applies.
- MVP matches a single request to drivers. Automatic clustering of several passengers' requests into one proposed ride is `P3`. **[AGREED]** Operations staff can see clusters of similar open requests in the admin console to recruit drivers manually (MVP).

### 10.6 Scheduled rides

- Drivers publish rides for a future date and time within the configurable booking horizon (default 7 days ahead).
- Passengers book in advance until the booking cutoff (default 10 minutes before departure from the passenger's pickup).
- Seat counts (booked and remaining) are visible to the driver and remaining seats to passengers.
- Reminders: passenger at T-12h (evening before for morning rides) and T-30 min; driver at T-60 min with the manifest.

### 10.7 Immediate and departing-soon rides

- Drivers can publish a ride departing within the next 5–60 minutes. The driver confirms the departure estimate; the cutoff defaults to 2 minutes before departure.
- The app never implies a ride is guaranteed before the booking is confirmed.

### 10.8 Joining a ride already in progress (`P2`, behind a feature flag) [AGREED rules preserved]

Allowed only when the driver enabled joining for that ride, the pickup is a predefined stop ahead of the vehicle on the remaining route, a seat is free for the remaining segment, the added time/distance/stops are within the detour policy, existing passengers' arrival commitments are respected, and the driver confirms. The passenger sees the estimated pickup time and fare before confirming.

### 10.9 Fixed-route and flexible-route models

- **Fixed corridor (MVP):** published corridor, predefined stops, no deviation beyond stops. This is the launch model. **[AGREED]**
- **Flexible (P3):** different pickup/drop-off points near a route with detour optimisation. The data model (pins, route geometry, per-booking stop sequence) must not prevent it.

### 10.10 Saved routes and alerts (`MVP` basic, `P2` advanced)

Passengers save a route and time window (for example Ayat → Bole, weekdays 7:00–8:00). MVP sends a push notification when a matching ride is published. Users control and can disable alerts.

## 11. Recurring commuting

Recurring commuting is the core differentiator and is first-class from the MVP.

### 11.1 Recurring ride schedules (driver) — MVP [AGREED]

- A driver defines corridor, vehicle, days of week, departure time, seats, fare and booking cutoff, with a start date and an optional end date.
- The system generates independent ride instances up to the horizon (default 14 days). Each instance can be booked, edited, cancelled or completed independently.
- Paired outbound/return schedules (morning and evening) are supported as two schedules created together.
- Editing a schedule affects only future, ungenerated or unbooked instances; booked instances require explicit per-instance changes with passenger notification and consent where material.

### 11.2 Recurring seat bookings (passenger) — MVP [RECOMMENDATION]

This is the MVP form of commute groups and delivers the core commuter value without a separate group object.

- A passenger subscribes to a recurring schedule for selected days with seats, pickup and drop-off.
- The system creates an individual booking for each generated instance (subject to seats), so each day has its own booking, payment, attendance and cancellation record. **[AGREED]**
- The passenger can skip a single day without cancelling the subscription. **[AGREED]**
- Payment: cash per day, or digital per day (one checkout per occurrence) in MVP. Paying for a week of occurrences in one checkout is `P2` (`D-12`).
- A recurring booking pauses automatically after a configurable number of consecutive no-shows (default 2), with notification.
- If the driver cancels an instance, the passenger is notified and offered alternatives (Find me a ride pre-filled).

### 11.3 Commute groups — P2

Groups linked to a community, corridor, direction and departure window, with operating days, member invitations, approved replacement drivers, vacancy filling and per-instance reminders. The group is a coordination object; each journey is still a separate ride instance with separate bookings, payments and attendance. **[AGREED]**

## 12. Communities, hubs and places

Each community has: names (AM/EN), description, sub-city/woreda, boundary and centroid, service status (`PLANNED`, `PILOT`, `ACTIVE`, `PAUSED`), approved pickup hubs and drop-off points, gates, blocks and landmarks, supported corridors and popular destinations, launch campaigns, and assigned operations staff.

**Hub compliance.** A hub is approved only after operations confirm it is a lawful, safe stopping place: not a bus terminal, not a main-road stop where ride-hailing stopping is prohibited, with space to wait off the carriageway (REG-04). Each hub records its approval date and approver, and is re-checked when city rules change.

Membership verification is configurable per community: open, invitation code, admin approval, or residency evidence. Membership is never exposed publicly. **MVP default:** open browsing for everyone; community membership is used for alerts, campaigns and ranking, not as a gate (`D-18`).

## 13. Booking and seat management

### 13.1 Booking rules

A passenger can book seats on a ride if:

- The ride is bookable (published, before cutoff, or in progress with joining enabled in `P2`).
- Enough seats are free for the requested segment. MVP uses whole-ride capacity; segment-aware reuse is `P2`.
- The pickup precedes the drop-off on the ride's stop list.
- The passenger is not restricted (account, safety, unpaid obligations, or a cash restriction after repeated cash no-shows).
- The payment method is allowed by the ride **and** the driver is cash-eligible if cash is chosen.
- The passenger has no other active booking whose time overlaps (configurable).

Bookings are **instant-confirm** by default: publishing a ride is the driver's acceptance of bookings within its terms. Optional per-ride driver approval exists (default off, `D-19`).

### 13.2 Seat holds and payment timing

- Choosing a digital method creates a **seat hold** (default 10 minutes) while the passenger completes payment. The booking is confirmed only after the backend verifies payment.
- Gateway mobile-money payments are treated as **immediate capture**, not authorise-then-capture, unless a provider confirms support for holds (`D-08`). Fares are collected at booking and refunded according to policy.
- **Late payment confirmation:** if payment succeeds after the hold expired, the system confirms the booking if seats remain; otherwise it refunds automatically (to the original method, or as wallet credit where enabled and accepted) and notifies the passenger.
- Choosing cash confirms immediately (no hold), subject to driver cash eligibility at that moment.
- Wallet payment (where enabled) reserves the amount at confirmation and captures it at completion.

### 13.3 Group booking

One booking may reserve several seats atomically. The booking records the booker and the number of travellers; traveller names are optional in MVP (required when booking for another person in `P2`).

### 13.4 Booking for another person — P2

The booker provides the traveller's name and phone; the traveller receives the pickup, driver and boarding details by SMS. The booker is never shown as the traveller.

### 13.5 Waitlist — P2

When a ride is full and the driver allows a waitlist: offer a freed seat to the next eligible passenger with an acceptance window (default 5 minutes), confirm only after acceptance and payment/cash confirmation, then move down the list on expiry. A seat is never offered to two passengers at once. **[AGREED]**

### 13.6 Boarding verification

- Each confirmed booking has a **4-digit boarding PIN** and a **QR code**. The driver scans or enters it, or (fallback) checks the passenger's name and booking from the manifest.
- Verification works **offline**: the driver app downloads the manifest before departure, and codes can be validated locally; results sync later.
- Boarding is recorded per booking (all seats on the booking board together in MVP).

### 13.7 Cancellations, driver waiting and no-shows [OPEN D-10 for values]

The policy framework (all values configurable by ride type and category; shown before booking):

| Event | Default starting rule |
|---|---|
| Passenger cancels ≥ 60 min before departure (scheduled) | Free; full refund |
| Passenger cancels < 60 min before departure | Cancellation fee up to a configured % of the fare, digital payments only |
| Passenger cancels an instant booking within 2 min of booking | Free |
| Passenger no-show (driver waited the configured grace period at the hub, default 3 min car / 5 min minibus) | Digital: fare not refunded (driver paid per policy). Cash: no fee collected; counts towards a reliability restriction |
| Repeated cash no-shows (default 2 within 30 days) | Passenger must pay digitally for future bookings for a configured period |
| Driver cancels or no-shows | Full refund; passenger offered alternatives; driver reliability penalty; repeated events lead to review |
| Ride not operated because minimum occupancy was not reached by the deadline | Full refund; passengers notified at the deadline (not at departure) |

Cash passengers cannot be charged a fee in practice, so reliability restrictions replace fees. The consumer terms must describe fees clearly (see the regulatory review).

## 14. Fares and pricing

### 14.1 Principles

- Fares are fixed and shown before booking, per seat and in total, in ETB, **including all taxes and fees** (consumer law, REG-16). **[AGREED]**
- Every completed paid booking produces an immediate electronic receipt in Amharic and English, designed to become a compliant tax invoice when required (REG-15).
- Fares are rounded to the configured rounding step (default 1 ETB).
- The fare quote, the commission rule version and any discounts are **snapshotted on the booking**; later configuration changes never change a confirmed booking. **[AGREED]**
- Commission is configurable by category, corridor, campaign or driver programme. **[AGREED]**

### 14.2 Fare models

- **MVP:** admin-controlled **corridor fare tables** — a per-seat price for each pickup/drop-off stop pair (or zone pair) and vehicle category. Larger vehicles may have a lower per-seat fare. **[AGREED]**
- **Distance-based fallback:** base + per km + per minute with minimum and maximum, per category. Used for request offers on pins or off-table pairs.
- **Driver adjustment:** drivers may adjust the published fare within a configured band around the reference fare (default ±15%); never unbounded. **[AGREED]**
- **Fuel-price review:** Ethiopian fuel prices change periodically. The fare-table workflow supports a quick, approved, versioned re-pricing (for example applying a percentage change across a category), effective from a date, without affecting existing bookings.
- **Campaign adjustments and group discounts** are applied on top of the reference fare and shown in the quote.

### 14.3 Commission base [RECOMMENDATION, OPEN D-09]

- Commission is computed on the **fare agreed with the driver** (the fare before platform-funded promotions).
- **Platform-funded** discounts and promotional credits (cashback redemption, wallet credit, platform group discounts) do **not** reduce the driver's earnings or the commission base; the platform bears them.
- **Driver-funded** discounts (a driver choosing a lower fare) reduce the fare and therefore the commission base.
- Each campaign records `funded_by = PLATFORM | DRIVER`.

### 14.4 Minimum occupancy

Configurable per corridor/category/ride; never universal. **[AGREED]** When used, the passenger sees the condition and the decision deadline (default 30 minutes before departure). If the minimum is not met by the deadline, the driver may choose to operate anyway or the ride becomes `NOT_OPERATED`, with refunds and alternatives.

### 14.5 Detour controls (`P2` joining, `P3` flexible) [AGREED]

Configurable maximum added time (illustrative 10 min), distance (3 km), extra stops (3), allowed zones, driver confirmation and existing-passenger consent for material changes.

### 14.6 Tax display [OPEN D-14]

The VAT rate is 15% **[VERIFIED — primary]**. Whether VAT applies only to Condo Ride's commission (the earlier treatment) or to the **full passenger fare** (reported under VAT Regulation 570/2025 and a 2026 Ministry of Revenues position, both unconfirmed) is a **pre-pilot gate** (REG-13). The pricing engine supports both regimes, disabled until configured. The business must model fares under both before launch: full-fare VAT would raise prices or cut driver income, and would add VAT on cash fares to the driver's cash liability.

## 15. Driver experience

### 15.1 Onboarding

Application → document upload (camera capture, compressed) → review by a verification officer (approve / request changes / reject, with reasons) → vehicle approval with verified passenger capacity → short in-app orientation (safety, cash rules, commission, boarding) → approved. Document expiry reminders at 30, 14 and 3 days.

### 15.2 Availability and instant matching

Drivers set recurring or one-off availability windows (days, times, service area or corridor, vehicle) and a live **Available / Offline** toggle with an optional intended destination ("heading to Bole"). Opting in to instant matching and request notifications is explicit and reversible. Availability is not a promise: the driver confirms every concrete offer. **[AGREED]**

### 15.3 Publishing a ride

Select corridor (or create a proposed corridor for operations approval), pickup/drop-off stops, departure (or "leaving in N minutes"), vehicle, seats offered (≤ approved capacity), fare (reference fare ± band), allowed payment methods (cash may be enabled at any time, but new cash bookings are accepted only while the driver is cash-eligible), minimum occupancy, booking cutoff and conditions (luggage). Paired return ride and recurring options are available from the same flow.

### 15.4 Running a ride

Manifest (offline-capable) → "Ready to depart" → boarding verification per booking → mark no-shows after the grace period → start ride → live location shared with booked passengers and trusted-contact links → drop-offs → confirm cash collected per cash booking → complete ride. The completion screen shows the commission, any commission-free reward applied, and the updated liability and cash eligibility.

### 15.5 Earnings forecast

Before publishing or accepting an offer, show estimated earnings from confirmed bookings and the remaining seats at the current fare, minus commission and plus applicable rewards. Clearly label estimates; never guarantee occupancy. **[AGREED]**

### 15.6 Driver dashboard and wallet [AGREED]

Shown separately, never as one ambiguous balance:

- **Earnings balance** — money Condo Ride owes the driver (digital fares net of commission and liability deductions, plus cash rewards), with the next payout date.
- **Prepaid balance** — the driver's deposits available to settle commission.
- **Commission owed** — outstanding cash-ride commission, with a list of the rides it came from.
- **Cash-ride eligibility** — eligible or restricted, with progress against both thresholds (for example "6 of 10 unsettled cash rides; 640 of 1,000 ETB") and warnings at 80%.
- Settlement actions (pay now, top up the prepaid balance), payout history, reward progress, upcoming rides, verification status.

## 16. Payments, wallets and financial rules

The detailed financial design, ledger and journal entries are in the payments document. This section states the product rules.

### 16.1 Payment methods [AGREED]

1. **Chapa** — online gateway.
2. **ArifPay** — online gateway.
3. **Condo Wallet** — passenger wallet (promotional balance in MVP; deposited balance subject to Section 16.3).
4. **Cash** — the passenger pays the driver directly.

Gateway integrations sit behind a provider-independent interface. Payment success is always verified by the backend, never trusted from the app. **[AGREED]**

### 16.2 Legal model of money flows [RECOMMENDATION, OPEN D-04]

To keep regulatory exposure manageable, Condo Ride acts as the **driver's booking and collection agent**: the driver provides the transport; Condo Ride sells the booking service, collects digital fares on the driver's behalf through licensed gateways, deducts its commission and pays the balance to the driver. This model must be confirmed by counsel together with its tax consequences (REG-11, REG-13). Fallback if counsel objects to the platform holding drivers' fares: Chapa subaccount splits, which pay each driver's share directly at payment time. This weakens deduction from digital proceeds, so it is a contingency only.

- **Gateway constraints to design for [VERIFIED — provider docs]:** no authorise-then-capture; Chapa payouts (transfers) run only Mon–Sat 08:30–16:30; M-Pesa via Chapa has a 20 ETB minimum; ArifPay webhooks are unsigned and not retried, so every payment is confirmed by calling the provider's verify API.

### 16.3 Passenger wallet [AGREED as optional; activation gated]

- Displays **deposited balance** and **promotional balance** separately. **[AGREED]**
- Every top-up, reservation, capture, release, refund, promotional credit and adjustment is recorded.
- Deposited balance never goes negative.
- Split payment (wallet + gateway) is not in MVP. If the balance is insufficient, the app shows the shortfall and asks the passenger to top up or choose another method.
- **Regulatory gate [VERIFIED — primary, REG-10]:** NBE Directive ONPS/09/2023 (amended 2025) prohibits issuing a payment instrument without NBE licence or authorisation. Its closed-loop route is a *Limited Use Payment Instrument Issuer* registration, with these conditions: ETB 5,000 maximum per account, ETB 5,000,000 total liabilities, no interest, cash refund on request, and quarterly reporting. Because rides are delivered by independent drivers, a passenger balance may be treated as e-money, which needs a licensed issuer. The promotional balance (granted free, no cash value) is in MVP. Deposited top-ups are built behind a feature flag and activated only after counsel confirms a route (`D-05`):
  - (a) limited-use registration, with the per-account cap, the total-liability monitor and refund on request enforced by configuration;
  - (b) a wallet held by a licensed issuer partner; or
  - (c) a prepaid commuter pass for specific rides.

### 16.4 Promotional credits [AGREED]

Tracked separately with source, campaign, expiry, eligibility and reversal rules; never withdrawable as cash. **[RECOMMENDATION]** In MVP, promotional credit is redeemable on digitally paid bookings only (which also encourages digital adoption); cashback can be earned on any completed paid ride (`D-11`).

### 16.5 Driver wallet [AGREED as first-class]

The driver wallet comprises three separately shown parts: earnings balance, prepaid balance and commission owed (Section 15.6).

- **Prepaid deposits** are made through Chapa or ArifPay and are spent only on Condo Ride commission and fees. Because the limited-use issuer route requires balances to be refundable on request, **an unused prepaid balance is refundable to the driver on request** (finance-processed, after outstanding liabilities are settled). The per-driver prepaid balance is capped by configuration (default ETB 5,000) (`D-06`).
- **Earnings** from digital rides and cash rewards are paid out to the driver's verified bank account or mobile wallet: weekly by default, or on request above a minimum amount, through a gateway payout API where available or a manual bank batch (`D-13`). Payouts are not optional: without them, digital payment cannot go live.

### 16.6 Digitally paid ride [AGREED, sequence refined]

1. The passenger pays at booking; the backend verifies the payment.
2. At completion, the final fare is confirmed; the commission is calculated from the snapshot unless a commission-free journey reward applies.
3. The driver's net amount (fare − commission) is credited to the driver's earnings balance.
4. Outstanding cash commission is deducted from these proceeds automatically (oldest liability first), up to the available amount. **[AGREED]**
5. The remainder stays in the earnings balance for payout.
6. The payment is reconciled with the gateway settlement report and the ledger.

*Example (illustrative values only):* fare 200 ETB, commission 12% = 24 ETB, prior cash liability 120 ETB → driver net 176 ETB, of which 120 ETB settles the liability, leaving 56 ETB payable. **[AGREED example]**

### 16.7 Cash ride and driver liability [AGREED]

1. The passenger pays the fare to the driver.
2. The driver confirms cash collected for each cash booking (the passenger can dispute it within 24 hours).
3. On ride completion, the commission is calculated for the collected cash bookings.
4. Unless a valid commission-free journey reward waives it, the commission becomes an **outstanding liability** linked to that ride and driver.
5. The driver settles by (a) prepaid balance (applied automatically when available — configurable), (b) a direct online settlement payment, or (c) deduction from the next digital-ride proceeds.
6. Every settlement is traceable to the original rides.

No liability is created at booking, for cancelled rides, no-show bookings or bookings marked "not collected". **[AGREED]**

### 16.8 Cash-ride eligibility limits [AGREED]

- Two independent configurable thresholds: **maximum unsettled cash rides** (completed rides with an outstanding liability) and **maximum outstanding commission amount**. Reaching either disables cash eligibility.
- When ineligible, the driver's rides stop accepting **new** cash bookings and the driver cannot make cash offers; digital bookings remain available.
- **[RECOMMENDATION]** Already-confirmed cash bookings are honoured so passengers are not stranded (configurable), and the resulting liabilities may exceed the threshold.
- Warnings at a configurable proportion (default 80%) of either limit.
- Eligibility is restored automatically when verified settlement brings both measures below their thresholds.
- Enforcement is authoritative, atomic and server-side. Thresholds are global with optional overrides per category or driver; overrides require a reason and an audit record.

### 16.9 Refunds, cancellations and disputes [AGREED]

- Driver cancellation or no-show triggers a full refund.
- Refunds go to the original payment method where the provider supports refunds. Chapa has a full and partial refund API, but its own fees are not refunded and the platform absorbs them by default **[VERIFIED — Chapa docs]**. ArifPay documents no refund API, so its refunds go through a manual finance queue (bank or telebirr transfer) **[VERIFIED — ArifPay docs; confirm at onboarding]**. Wallet credit is an option only with the passenger's consent and only where the wallet is enabled (`D-08`).
- A cash liability is reversed or adjusted if the ride is invalidated, refunded or found to be the driver's fault.
- Partial refunds and adjustments use linked ledger entries; financial history is never edited or deleted.
- Cash disputes ("I paid" versus "not collected", wrong amount) are reviewed by support/finance with an audit trail; outcomes adjust the liability and reliability records.

## 17. Passenger credit — future, approval-gated [AGREED]

A small "ride now, pay later" facility for trusted passengers may be offered later, based on completed journeys, account age, payment history, no overdue balance and admin-set limits and repayment periods. Example tiers (100/300/500 ETB) are illustrative and not approved terms.

**Release restriction:** the data model may exist, but the feature stays disabled. Do not activate, advertise, charge interest or fees, or extend credit until legal/regulatory and consumer-protection review is complete and any required licence or licensed partner is in place. The regulatory review indicates that lending is a regulated financial activity in Ethiopia; the most likely compliant route is a partnership with a licensed lender (`D-07`).

## 18. Driver rewards programme [AGREED]

The initial reward engine supports **exactly two reward types**:

### 18.1 `CASH_REWARD`

After meeting a programme's qualification rules, the driver earns a configured amount, credited to the **driver earnings balance** and recorded in the reward and financial ledgers. It is paid out like other earnings (or used to settle commission if the driver has enabled that).

### 18.2 `COMMISSION_FREE_JOURNEY`

After qualifying, the driver earns a configured number of commission-free completed journeys. Each redemption waives the platform commission on **one ride instance** (vehicle journey), not per seat or per booking. **[AGREED]**

- **[RECOMMENDATION]** Redemption is automatic: at ride completion, the oldest-expiring available award applies to the next eligible completed ride. The driver sees the waiver on the completion screen.
- Programmes may set a **maximum waived commission per journey** (a cost-control setting within the same reward type, not a new type).
- It prevents a cash commission liability on a cash ride and waives the commission on a digital ride.
- It does not waive gateway fees, taxes or statutory charges unless a separate approved policy says so.

### 18.3 Qualification rules

Configurable per programme: name, type, threshold (for example completed eligible rides, occupied seats, on-time rides), period (weekly, monthly, rolling N days, campaign), award amount or journey count, eligible drivers/categories/corridors/communities/time windows, minimum occupancy and reliability conditions, dates, budget cap, award expiry, and stacking.

Only legitimate completed journeys with at least one paid or cash-collected booking count. Cancelled, refunded, fraudulent, self-booked or disqualified journeys never count. Awards are issued exactly once even when events are retried. Other incentives (peak hour, occupancy, reliability, referral, route launch) must be expressed as one of these two outcomes. **[AGREED]**

## 19. Passenger incentives

Mechanisms, each with eligibility, corridors, communities, categories, dates, minimum paid fare, per-user caps, budget, expiry, stacking, reversal handling and `funded_by`:

- **Cashback** (MVP) — fixed or percentage promotional credit after an eligible completed paid ride.
- **Referral reward** (MVP) — for a genuine new passenger after their configured number of completed paid rides; the referrer and optionally the referee are rewarded. Abuse controls cover duplicate phones and devices, self-referral and reversals.
- **Wallet credit** (P2) — fixed promotional credit for a campaign or action.
- **Group discount** (P2) — a fare discount for bookings with N or more seats, shown in the quote.

Promotional value is never deposited money and never withdrawable. Loyalty tiers (Bronze to Platinum) are `P3`; never promise benefits that cannot be delivered.

## 20. Safety, trust and passenger protection

- Driver identity, licence, vehicle, insurance, inspection and operating-licence verification, with expiry monitoring.
- Clear identification before boarding: driver photo and first name, vehicle colour, model and plate, and the boarding PIN/QR.
- **SOS button** during a ride: shows Ethiopian emergency numbers (police 991, ambulance 907, fire 939 — **[VERIFIED — secondary]**, to be confirmed locally, `D-20`), shares the live location with trusted contacts, and alerts the Condo Ride safety desk, which has a documented response procedure and service hours.
- **Trip sharing** by link (opens a web page on `condo-website`; no app needed) or SMS to trusted contacts; the link expires when the ride ends.
- Ratings in both directions with tags; moderation and abuse reporting.
- Contact privacy: in-app calling or messaging through masked numbers where a provider is available; otherwise phone numbers are revealed only to a booked passenger and driver from 30 minutes before departure until 1 hour after completion (`D-21`).
- Incident workflows for harassment, unsafe driving, accidents, lost property and disputes, with audit history.
- Women-only rides or a female-driver preference may be evaluated later, only with an eligibility model, sufficient supply, privacy review and safeguards. **[AGREED]**

### 20.1 Privacy commitments (Personal Data Protection Proclamation 1321/2024, REG-08)

- Personal data is stored in Ethiopia (Art. 22). Data sent to foreign services (push delivery, crash reporting) is minimised and contains no ride details beyond what a notification needs.
- Core ride processing, including location during an active ride, is based on the service contract. Marketing, trusted-contact sharing and non-essential analytics use separate, unbundled consents that can be withdrawn.
- Users can access, correct, export and request erasure of their data. Records under financial or legal retention are pseudonymised, not deleted.
- Automated restrictions (cash restriction, no-show restriction, cash eligibility) can be reviewed by a person on request.
- Minimum account age is 18.

## 21. Notifications and communication

Channels: in-app inbox, push, and SMS fallback for critical events. Critical (SMS-eligible) events: booking confirmed, ride cancelled or changed, driver arriving, payment received or refunded, waitlist seat offered (P2), OTP. Other events: reminders, route alerts, reward progress, settlement and cash-limit warnings, document expiry, account status, and request offers. Users manage non-essential preferences; transactional and safety messages follow the approved communication policy. All templates exist in Amharic and English.

## 22. Admin and operations console

A web console with role-based, audited access:

1. **Dashboard** — live rides, today's bookings, unmet requests, outstanding liabilities, alerts.
2. **Communities and places** — communities, hubs, landmarks, aliases (AM/EN), boarding instructions.
3. **Corridors and pricing** — corridors and stop versions, fare tables (with approval and effective dates), commission rules, policies.
4. **Drivers and vehicles** — onboarding queue, document review, capacity approval, suspensions, performance.
5. **Passengers** — accounts, restrictions, support history (credit eligibility visible but inert).
6. **Ride monitoring** — map and list by state; manual intervention (cancel, reassign passengers to another ride with consent, complete on behalf of a driver with evidence) with audit.
7. **Bookings** — status, seat inventory, cancellations, no-shows, cash disputes.
8. **Demand** — open requests, unmet searches by corridor and time, request clusters for manual driver recruitment.
9. **Payments and wallets** — payment intents, provider events, refunds, wallet ledgers.
10. **Driver finance** — liabilities by ride and age, prepaid balances, settlements, payouts, cash-eligibility status and overrides.
11. **Reconciliation** — provider settlement imports, exceptions, resolution workflow.
12. **Rewards and campaigns** — programmes, budgets, progress, awards, waivers, reversals.
13. **Support and safety** — cases, incidents, SOS events, escalation.
14. **Analytics** — demand, occupancy, repeat usage, driver supply, revenue and incentive cost.
15. **Configuration** — feature flags, limits, policies, providers, notification templates.
16. **Regulatory reporting** — exports and read-only access for the Transport Bureau and Ministry data-sharing obligations (trips, vehicles, drivers, GPS trails, REG-01/REG-02); driver earnings exports for tax authorities when lawfully requested; data-protection request log (access, erasure) and breach register (REG-08).

Manual financial changes require a reason and, above a configured amount, dual approval. Admins can never overwrite a balance; all changes are ledger entries. **[AGREED]**

## 23. Analytics and success measures

**Passenger:** search-to-booking conversion per path (Browse, Find me a ride, Request a ride); time to book; repeat rate (7- and 30-day); rides per active passenger; recurring-booking retention; cancellation and no-show rates; digital payment share; promotion redemption and referral conversion.

**Driver:** approved and active drivers; activation time; completed rides per active driver; average occupied seats per ride and occupancy rate; earnings per ride and per active hour; on-time rate; cancellation rate; offer response rate and time; outstanding commission and settlement age; drivers restricted from cash; reward cost per completed ride.

**Marketplace:** completed rides by community, corridor, time and category; searches with no result; requests created, offered and fulfilled; minutes to first offer; unfilled seats; GMV, commission, refunds, gateway fees, incentive cost; liability write-offs.

Launch targets are set after pilot baselines (`D-22`). Downloads and registrations are never the only measure.

## 24. Delivery phases (summary)

The full plan, dependencies and exit criteria are in the roadmap document.

- **Phase 0 — Validation and readiness (before build completes):** legal opinion on transport licensing, payments/wallet, tax and data protection; merchant onboarding with Chapa and ArifPay; corridor research in 2–3 condominium sites; driver recruitment; gazetteer of hubs; support and safety procedures.
- **Phase 1 — MVP pilot:** everything marked MVP in Section 5.1, on 2–3 communities and a handful of corridors.
- **Phase 2 — Growth:** waitlist, commute groups, booking for others, in-progress joining, segment-aware seats, multi-occurrence checkout, Afaan Oromo, assistant role, wallet credit and group discount, passenger deposited wallet if cleared, return-trip suggestions.
- **Phase 3 — Advanced:** flexible pooling, request clustering, commuter passes, corporate accounts, family wallet, loyalty tiers, passenger credit only after approval, new cities.

**Why this MVP cut [RECOMMENDATION]:** version 1.1 put almost every capability in Phase 1. The pilot's purpose is to prove repeat commuting demand, driver economics and cash-commission control on fixed corridors. Waitlists, commute groups, in-progress joining and segment inventory add significant state complexity without being needed to test those hypotheses. All three agreed discovery paths, both reward types, both gateways and the full cash-commission rules stay in the MVP.

## 25. Acceptance criteria for critical flows

Phase tags show when each criterion must pass.

| ID | Criterion | Phase |
|---|---|---|
| AC-01 | A verified driver publishes a future fixed-corridor ride with an approved vehicle; offered seats cannot exceed approved capacity. | MVP |
| AC-02 | A passenger browses rides and filters by newly published, scheduled, departing soon and available seats. | MVP |
| AC-03 | A passenger searches for tomorrow morning, compares rides with fare, pickup time, walking distance and remaining seats, and books one or more seats. | MVP |
| AC-04 | Concurrent bookings cannot reserve the same last seat or exceed capacity. | MVP |
| AC-05 | Find me a ride returns ranked, explained published-ride candidates based on direction, time, seats, walking distance and fare — not the nearest vehicle. | MVP |
| AC-06 | Find me a ride notifies only eligible, opted-in, available, direction-compatible drivers (and only cash-eligible drivers for cash passengers). | MVP |
| AC-07 | No driver is assigned, no booking confirmed and no payment taken until the passenger explicitly accepts a concrete ride or offer. | MVP |
| AC-08 | With no acceptable result, a passenger creates a request without re-entering criteria; drivers respond with concrete offers; the passenger accepts or declines; other offers are superseded. | MVP |
| AC-09 | Accepting an offer runs the normal booking flow; expired, withdrawn or stale offers are rejected with refreshed alternatives. | MVP |
| AC-10 | A recurring schedule generates independent instances; generation is idempotent; cancelling one instance does not affect others. | MVP |
| AC-11 | A recurring seat booking creates one booking per instance; skipping a day affects only that day. | MVP |
| AC-12 | A passenger pays through Chapa and through ArifPay; the booking is confirmed only after backend verification; a late success after hold expiry confirms or refunds automatically. | MVP |
| AC-13 | A cash booking is confirmed only if the driver is cash-eligible at that moment. | MVP |
| AC-14 | A completed cash ride with collected cash bookings creates one liability for that ride, unless a commission-free journey reward applies. | MVP |
| AC-15 | A driver settles commission using the prepaid balance, a direct online payment and a deduction from digital proceeds; each allocation is traceable and nothing is settled twice. | MVP |
| AC-16 | A driver reaching either cash threshold cannot receive new cash bookings or make cash offers but still receives digital bookings; eligibility returns automatically after settlement. | MVP |
| AC-17 | Digital earnings are paid out to the driver's verified destination; payouts reconcile with the ledger. | MVP |
| AC-18 | `CASH_REWARD` and `COMMISSION_FREE_JOURNEY` awards are issued exactly once; a waiver applies to one ride instance only. | MVP |
| AC-19 | Cashback and referral rewards are credited exactly once, remain promotional and are reversed when the qualifying ride is refunded. | MVP |
| AC-20 | Webhook retries, duplicate callbacks, refunds and replays never create duplicate ledger postings. | MVP |
| AC-21 | Boarding verification works with no connectivity and syncs correctly afterwards. | MVP |
| AC-22 | All passenger-facing times can be shown in Ethiopian or international time, and the convention is always indicated. | MVP |
| AC-23 | Admins configure fares, commission, policies, cash limits, matching weights and reward rules without deployment; sensitive actions are permissioned and audited. | MVP |
| AC-24 | An expired mandatory document blocks new publishing and offers. | MVP |
| AC-25 | Screens never present a candidate or offer as confirmed; booking, payment and refund states are clearly distinguished. | MVP |
| AC-26 | Waitlist promotion never double-offers a seat. | P2 |
| AC-27 | In-progress joining is offered only when the driver permits it and route, detour and seat constraints hold. | P2 |
| AC-28 | Passenger deposited wallet top-ups, holds, captures and refunds keep deposited and promotional funds distinct. | P2 (gated) |

## 26. Assumptions and open decisions

All open decisions (`D-xx`), with options, recommendation, owner and validation evidence, are in the decision register. Key product decisions before the pilot: legal operating model and eligible vehicle types (`D-01`, `D-03`), launch communities and corridors (`D-02`), wallet structure (`D-05`), fares and commission (`D-09`), cancellation and no-show values (`D-10`), payout method (`D-13`) and tax treatment (`D-14`).

## 27. Definition of a successful MVP

The MVP is ready for a controlled pilot when:

- Passengers reliably discover and book shared rides through Browse, Find me a ride and Request a ride, with no silent assignment.
- Drivers publish, run and complete rides with approved vehicles, including recurring schedules and recurring seat bookings.
- Seat inventory stays correct under concurrency.
- Fare, commission and settlement calculations are reproducible from snapshots.
- Chapa and ArifPay payments, refunds and driver payouts work end-to-end in the provider sandbox and in a limited live test.
- Cash liabilities, both thresholds and all three settlement paths work and are enforced server-side.
- Reward issuance is accurate and idempotent.
- Operations can verify drivers, monitor rides, handle refunds and disputes, and reconcile daily.
- Offline boarding, SMS fallback and Ethiopian time display work on low-end Android devices.
- Safety, support and incident procedures are staffed and tested.
- Counsel has confirmed the legal conditions for the pilot, and the regulatory gates are recorded.

---

**End of Product Requirements Specification**
