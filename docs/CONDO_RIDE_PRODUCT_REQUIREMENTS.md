# Condo Ride — Product Requirements Specification

**Document:** Product requirements and experience baseline
**Version:** 3.0
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions listed in the decision register
**Date:** 2026-12-24
**Initial market:** Addis Ababa, Ethiopia
**Initial currency:** Ethiopian birr (ETB)
**Primary product:** Route-based shared transportation platform for condominium communities

**Companion documents (read together):**

| Document | Owns |
|---|---|
| [README.md](README.md) | Document map, labelling conventions, revision summary |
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
4. **This is a route-based, schedule-first platform. It is not a taxi-hailing app.** Do not build on-demand matching, flexible-destination routing, or driver dispatch to arbitrary locations. All rides operate on platform-defined routes between platform-defined stops.
5. Do not build advanced dynamic route optimisation or machine-learning matching in the MVP. The MVP uses transparent, configurable rules for route-based matching and segment inventory.
6. Do not activate passenger credit, the passenger deposited wallet, or driver withdrawals of deposited funds until the regulatory gates in Section 16 are cleared and recorded.
7. Do not start real-passenger operations until the legal and licensing conditions in the regulatory review are confirmed by qualified Ethiopian counsel (decision `D-01`).

## 2. Product vision

Condo Ride is a **route-based shared transportation platform** for condominium communities in Addis Ababa. It connects residents who travel in the same direction at similar times — particularly during peak morning and evening commute hours — with approved drivers operating on predefined routes.

The product is **not** another taxi-hailing app. It does not offer instant on-demand booking with flexible destinations. Instead, it works like a smarter, app-managed shared minibus:

- **Predefined routes** connect condominium sites to common destinations (e.g., Ayat → Stadium, Jemo → Mexico, Koye Feche → Bole).
- **Scheduled departures** let passengers plan ahead and book seats in advance.
- **En-route booking** lets passengers join an already-running ride at any upcoming stop where seats are available.
- **Per-seat fares** are fixed by the platform per route segment, cheaper than a private ride and more reliable than queuing for a minibus.

**Core differentiator:**

- Residential-community-based discovery from named pickup hubs in condominium sites.
- Predictable commuting with recurring seat bookings for daily travellers.
- Peak-hour optimisation that fills cars and minibuses when demand is highest.
- Online payment first. Cash only where the platform and the driver both allow it, with strong commission controls.
- Driver wallets, transparent earnings and loyalty programmes.

**Product positioning:** *Your Community. Your Route. Your Ride.*

## 3. Problem, opportunity and local context

Residents of large condominium sites (Ayat, Jemo, Koye Feche, Tulu Dimtu, Summit, Gelan and similar — the exact launch sites are `D-02`) live far from workplaces and depend on minibus queues, transfers and expensive private rides. Many travel from the same site toward a small number of destinations (Bole, Megenagna, Piassa, Mexico, Kazanchis, CMC, Stadium) at the same morning and evening times.

**The peak-hour problem.** During morning rush (roughly 6:30–9:00 AM) and evening rush (roughly 5:00–7:30 PM), minibus queues at condominium sites can mean 30–60+ minutes of waiting. Private ride-hailing is expensive. Car owners drive alone on the same routes with empty seats. Condo Ride fills those seats.

Condo Ride coordinates this demand while making the journey commercially worthwhile for drivers. It must not assume passengers will accept long waits or detours simply to save money: reliability, clear departure times, safety, transparent pricing and trust drive adoption.

### 3.1 Local transport practices the product must respect [ASSUMPTION — validate in user research]

- **Shared minibuses ("taxi" in everyday Amharic usage) depart when full** from terminals ("tera") on assigned routes at city-set tariffs (ETB 4.5–65 per ride, frozen in 2026 — **[VERIFIED — secondary]**). A minimum-occupancy rule ("go when enough seats are booked") is familiar to passengers and drivers.
- **Ride-hailing cars may not stop at bus terminals or on main roads** in Addis Ababa (fines reported up to ETB 4,000) **[VERIFIED — secondary, REG-04]**. Pickup hubs must be lawful stopping places.
- **"Taxi" is ambiguous.** In Addis it usually means the blue-and-white shared minibus, while app users may mean a car. The UI must use unambiguous labels (for example "Car — up to 4 passengers" and "Minibus — up to 11 passengers"), in Amharic and English.
- **Ride-hailing passengers expect an upfront fixed price**, not a meter. Haggling exists in informal transport; Condo Ride fares are fixed at booking.
- **Cash is dominant**, and telebirr is the most widely used mobile-money method (see the market review). Condo Ride nevertheless takes online payment first (§16.1), which makes telebirr inside the payment page essential.
- **Small change is scarce.** Fares should be rounded to whole birr (the configured rounding step defaults to 1 ETB; 5 ETB is an option).
- **Addresses are landmark-based.** People describe places by condominium site, block number, gate, church, school, square or bus stop, not by street address.
- **Minibuses often carry an assistant ("weyala")** who collects fares and manages boarding. The driver role should support a delegated assistant (`P2`).
- **Many drivers do not own the vehicle they drive.** Vehicle-owner authorisation is part of onboarding.

### 3.2 Success is measured by repeat completed journeys

The business must validate demand and operating permissions in each launch area before scaling. Success means repeat completed journeys during peak hours, viable driver earnings, useful occupancy and reliable service — not downloads.

## 4. Product objectives

### 4.1 Primary objectives

1. Enable passengers to find and book affordable shared rides from their condominium communities on **predefined routes**.
2. Support **advance (scheduled and recurring) booking** and **en-route booking** on active rides.
3. Make it easy for approved drivers to publish journeys on platform-managed routes and fill seats, especially during **peak commute hours**.
4. Increase vehicle utilisation while keeping departure times predictable and service reliable.
5. Take payments online through ArifPay or Chapa, and in cash only where the platform and the driver allow it, with optional passenger and driver wallets. **[AGREED]**
6. Protect platform commission from uncollected cash-ride liabilities. **[AGREED]**
7. Encourage repeat usage and driver reliability through configurable rewards. **[AGREED]**
8. Give operations staff effective tools for verification, monitoring, finance reconciliation, support and demand analysis.

### 4.2 Secondary objectives

- Build trusted residential communities and recurring commuter groups.
- Help drivers find return journeys and reduce empty return trips.
- Let passengers set **route alerts** when no suitable published journey exists.
- Provide a foundation for corporate commuting and commuter passes later.

## 5. Scope and non-goals

### 5.1 Capability scope by phase

| Capability | MVP (pilot) | P2 (growth) | P3 (advanced) |
|---|---|---|---|
| One mobile app, passenger + approved driver roles | ✔ | | |
| Amharic and English UI; Ethiopian time/calendar display option | ✔ | Afaan Oromo | |
| Phone-number OTP accounts, driver/vehicle verification | ✔ | Fayda eKYC if available (`D-16`) | |
| Communities, pickup hubs, landmarks, registered routes with ordered stops | ✔ | | |
| **Platform-defined routes as the only operating model** | ✔ | | |
| **Schedule-based ride publishing with departure times** | ✔ | | |
| **En-route booking** on active rides at upcoming stops | ✔ | | |
| **Peak-hour scheduling** tools and discovery features | ✔ | Enhanced forecasts | |
| Multiple pickup locations per route | ✔ | | |
| **Pickup from the passenger's block**, beside the stop, when booking ahead | ✔ | Repeating bookings | |
| **Browse rides** — view and book published/active rides | ✔ | | |
| **Smart search** — ranked rides matching criteria with ETA | ✔ | | |
| **Route alerts** — notify when a matching ride is published | ✔ | | |
| Scheduled, immediate and departing-soon journeys | ✔ | | |
| Segment-aware seat inventory and seat reuse along a route | ✔ | Finer point-level inventory | |
| Recurring ride schedules (driver) | ✔ | | |
| Recurring seat bookings (passenger subscribes to a schedule) | ✔ | | |
| Paired but independent outbound/return schedules | ✔ | | |
| Group booking (multiple seats) | ✔ | | |
| Booking for another person | | ✔ | |
| Waitlist | | ✔ | |
| Commute groups (invite, membership, replacement drivers) | | ✔ | |
| Demand aggregation and driver matching optimisation | | ✔ basic | ✔ advanced |
| Cash payment and cash commission liability with both thresholds | ✔ | | |
| Chapa integration | ✔ | | |
| ArifPay integration | ✔ (before pilot payments go live) | | |
| Driver wallet: prepaid deposits, settlement of liabilities, earnings, payouts | ✔ | | |
| Passenger promotional balance | ✔ | | |
| Passenger deposited wallet (top-ups) | Built behind a flag; activation gated (`D-05`) | ✔ if cleared | |
| Driver rewards: `CASH_REWARD`, `COMMISSION_FREE_JOURNEY` | ✔ | | |
| Directional pricing rules | ✔ basic | | |
| Passenger campaigns: cashback, referral | ✔ | Wallet credit + group discount | Loyalty tiers |
| Passenger credit | Data model only, disabled | | Only after approval (`D-07`) |
| Live tracking, push + SMS fallback, boarding PIN/QR (offline-capable) | ✔ | | |
| **Waiting time and ETA display** at each route stop | ✔ | | |
| Ratings, support cases, SOS, trip sharing link | ✔ | | |
| Admin console (operations, verification, finance, support) | ✔ | | |
| Directional demand/supply analytics | ✔ basic | Enhanced | |
| Corporate commuting, commuter passes, family wallet | | | ✔ |

### 5.2 Non-goals

- **On-demand taxi hailing with flexible destinations.** Condo Ride is not Uber or Ride. All journeys follow platform-defined routes.
- **Instant matching** where a driver is dispatched to an arbitrary passenger location and destination.
- **Route-undecided journeys** where the first passenger determines the route.
- General public transit ticketing, parcel/courier, home services.
- AI-based or machine-learning matching. Matching is deterministic and route-based.
- Passenger credit activation before legal and compliance approval. **[AGREED]**
- Multiple countries or currencies at launch.
- Three-wheelers (bajaj) and motorbikes.
- Dynamic surge pricing or driver-set fares.

## 6. Users, roles and permissions

Role permissions are enforced by the backend. The mobile UI hiding a feature is never sufficient.

### 6.1 Passenger

A passenger can:

- Register with a mobile phone number (Ethio Telecom `+2519…` or Safaricom Ethiopia `+2517…` numbers) and OTP.
- Choose language (Amharic or English) and time/calendar display (Section 8.2).
- Join one or more communities where permitted.
- Save places, routes and preferred pickup hubs; enable route alerts.
- **Browse rides** on specific routes, use **Smart search** to find the best match, or set **Route alerts**. **[AGREED principle: passenger chooses, nothing is silently assigned]**
- Book one or more seats on a published or active ride; subscribe to a recurring schedule for commuting.
- **Book en-route** at an upcoming stop on an active ride with available seats.
- Pay by cash, by a digital method through Chapa or ArifPay (telebirr, CBE Birr, M-Pesa, cards and others the provider enables), or with wallet/promotional balance where enabled.
- Manage bookings, cancellations, refunds, rewards and wallet activity.
- Rate and report a driver or journey; share trip details with trusted contacts by link or SMS.

### 6.2 Driver

A driver can use driver features only after verification and approval. A driver can:

- Apply as an eligible operator type (eligible types depend on `D-01`/`D-03`; see Section 9).
- Submit identity, licence, vehicle, insurance, inspection and operating documents; register one or more vehicles, including vehicles they drive with the owner's authorisation.
- **Publish scheduled journeys** on platform-defined routes with one or more pickup locations, departure times, seats offered and payment methods.
- Create **recurring schedules** that generate independent ride instances for selected days.
- Accept or reject **en-route booking requests** from passengers wanting to join an active ride.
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
| Operations manager | Communities, hubs, routes, ride monitoring and intervention within scope |
| Verification officer | Driver and vehicle document review and decisions |
| Finance officer | Reconciliation, refunds, settlements, payouts, adjustments (subject to dual approval) |
| Finance approver | Approves adjustments, write-offs, payouts above threshold, cash-limit overrides |
| Support agent | Answers questions about lost items, payments, trips and accounts; phone numbers only on request, which is recorded |
| Safety officer | Calls for help (SOS); reports of accidents, harassment and unsafe driving; account restrictions for safety |
| Analyst | Read-only reports with pseudonymised data where possible |

## 7. Core concepts and terminology

Use these terms consistently in code, UI copy and documentation.

| Term | Meaning |
|---|---|
| Community | A condominium site or other approved residential area used for local discovery and operations. |
| Place | Any named location: pickup hub, landmark, destination or stop. Has Amharic and English names, aliases and a map point. |
| Pickup hub | A place approved for boarding, such as a condominium gate, block entrance, parking area or nearby landmark. |
| Pickup zone | An optional operations-defined grouping of nearby pickup hubs used for analytics and driver instructions. A zone never replaces the passenger's actual boarding place. |
| Registered route | A platform-managed directional route template with one or more versions and an ordered list of route stops. All rides operate on registered routes. |
| Route stop | An ordered location on a route version, with permission to act as pickup only, drop-off only, or both. |
| Route direction | The directional classification of a route for matching and analytics (`OUTBOUND`, `RETURN` or `OTHER`). Outbound and return inventory, demand and fares are independent. |
| Ride / journey | One driver-operated vehicle journey instance on a registered route. "Ride" remains the shorter UI and API term; "journey" is used where the business meaning matters. |
| Recurring schedule | A driver's template that generates separate ride instances for selected days on a specific route. A schedule is never bookable itself. **[AGREED]** |
| Recurring seat booking | A passenger's standing reservation on a recurring schedule that generates a separate booking for each ride instance. |
| Booking | A passenger's reservation of one or more seats on one ride instance between two stops on its route. |
| En-route booking | A booking made on a ride that has **already started** (`IN_PROGRESS`), at an upcoming stop where seats are still available. The driver must accept it. |
| Search criteria | The shared ride criteria (route or origin/destination stops, time window, seats, vehicle preference, maximum fare, payment preference) used by all discovery paths. |
| Route alert | A passenger's saved search that triggers a notification when a matching ride is published. |
| Candidate | Any ride shown in search results. A candidate is never a booking. |
| Discovery filter | A computed view of rides (Newly published, Scheduled, Departing soon, On the way, Available seats). Never a separate entity or lifecycle state. **[AGREED]** |
| Cash commission liability | The platform commission a driver owes after a completed cash ride, unless waived by a commission-free journey reward. **[AGREED]** |
| Driver prepaid balance | Money a driver deposits to settle commission. Usable only for Condo Ride charges. |
| Driver earnings balance | Money owed to the driver: digital fares net of commission, plus cash rewards. Paid out to the driver. |
| Passenger deposited balance | Real money a passenger has added to the Condo Wallet (activation gated, Section 16.3). |
| Promotional credit | Non-cash value granted by Condo Ride, tracked separately from deposited money. |
| Waiting time | The estimated time a passenger will wait at their pickup stop until the driver arrives. Shown for active rides accepting en-route bookings. |
| Peak hours | The configurable morning and evening commute windows (defaults: 06:30–09:00 and 17:00–19:30) used for scheduling, analytics and campaigns. |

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
- Condominium addresses may include site, block and house number. Store these only in the passenger's private saved places; never expose them to drivers or other passengers. **Exception [AGREED 2026-12-31]:** a passenger who chooses a pickup from the block shows its site and block (never the house number) to the driver of that ride, until the trip is over (§13.8).
- Operations staff curate the gazetteer of hubs, landmarks and destinations per launch community. Third-party geocoding is a fallback only (see the technical design).

### 8.4 Phones, connectivity and devices [ASSUMPTION — validate]

- Most users are on Android, often low- to mid-range devices with limited storage and expensive data. Android is the primary MVP platform; iOS is supported from the same codebase.
- Mobile data can be slow, intermittent or briefly unavailable. The app must:
  - Use small payloads, cache reference data (communities, hubs, routes) and work in a read-only degraded mode.
  - Let drivers download the passenger manifest and boarding codes before departure and **verify boarding offline**, syncing later.
  - Queue driver actions (boarded, no-show, cash collected, completed) with device timestamps and replay them when connectivity returns.
  - Send SMS for critical events (booking confirmed, ride cancelled, driver arriving, payment received) where push may fail.
  - Offer a low-data mode that disables live map tiles and reduces location refresh.

### 8.5 Payments landscape

- Online payment is the main method. Cash is offered only when the platform has switched it on **and** the driver has accepted it for the trip (§16.1). **[AGREED, founder 2027-01-02]**
- Online payments go through one of ArifPay and Chapa, as the platform sets it; ArifPay is the default **[AGREED]**. They aggregate local methods such as telebirr, CBE Birr, M-Pesa, bank transfers and cards. Exact methods per provider must be confirmed during merchant onboarding (`D-08`).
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

Expired mandatory documents automatically block new publishing; existing confirmed rides follow the expiry policy (default: rides before expiry continue; rides after expiry are flagged to operations 72 hours ahead).

## 10. Ride discovery and booking

### 10.1 Route-based model [AGREED]

All rides operate on **platform-defined registered routes**. Drivers do not set arbitrary destinations and passengers do not request trips to flexible locations.

A registered route has:

- An ordered list of stops (places), each with pickup and/or drop-off permissions.
- A direction type (`OUTBOUND`, `RETURN` or `OTHER`).
- An optional reverse-route link.
- Route geometry and distance for fare calculation.
- Fare tables by vehicle category.

**No silent assignment [AGREED].** The platform never assigns a driver, creates a confirmed booking or charges the passenger without the passenger's explicit acceptance.

### 10.2 Three discovery paths

The product offers three complementary paths that share one set of search criteria and the same booking, pricing, seat-inventory, payment, safety and cancellation rules:

1. **Browse rides** — view published and active rides on a route and choose one.
2. **Smart search** — enter criteria (origin stop, destination stop, time, seats, vehicle preference) and get ranked results with explanations.
3. **Route alerts** — when nothing suitable is published, save the criteria and get notified when a matching ride appears.

The passenger can switch between paths without re-entering criteria.

### 10.3 Shared search criteria

- Origin and destination: a stop on a route, or a hub/landmark (resolved to compatible route stops).
- Date and time window, with semantics: *leave after*, *arrive by* or *around*.
- Number of seats (1 to the category maximum).
- Vehicle category preference (any / car / minibus).
- Optional maximum fare per seat.
- Payment preference (cash / digital / any), so cash-ineligible drivers are filtered appropriately.

### 10.4 Browse rides

Shows published and active rides that serve the passenger's pickup and drop-off stops in the correct order on a compatible route, within the time window, with enough seats on every affected route section and an open booking window.

Filters or tabs (computed views, not entities) **[AGREED]**:

- **Newly published** — published in the last N hours (default 12) and still bookable.
- **Scheduled** — future journeys, including tomorrow and later.
- **Departing soon** — departure within the configured window (default 30 minutes).
- **On the way** — rides currently active that accept en-route bookings at upcoming stops.
- **Available seats** — rides with at least the requested number of free seats on the passenger's whole travel section.

Each result shows: departure or estimated arrival time at the passenger's pickup stop, pickup and drop-off stops with names, route name and direction, vehicle category, colour and partial plate, driver first name, rating and verification badge, free seats for the requested section, fare per seat and total, accepted payment methods, departure guarantee or conditional status if any, and **estimated waiting time** for active rides.

**Route timeline view.** For a selected route, passengers can see a chronological list of all upcoming departures with seat availability, giving a "bus schedule" experience.

### 10.5 Smart search

1. The passenger enters their criteria.
2. The system returns **ranked published and active rides** with an explanation of trade-offs: time fit, fare, seats on the relevant sections, route match, driver reliability and **estimated waiting time** (for active rides).
3. Each result carries `reasons[]` (for example `PICKUP_IN_WINDOW`, `CHEAPEST`, `DEPARTING_IN_10_MIN`) and `tradeOffs[]` (for example `LEAVES_12_MIN_LATER`, `2_STOPS_BEFORE_YOUR_PICKUP`).
4. The passenger selects a ride and enters the standard booking flow.
5. If nothing suitable is available, the passenger can save the criteria as a **Route alert**.

A driver who is unverified, offline, cash-ineligible for a cash passenger, lacking seats on the affected sections, lacking an eligible vehicle, or whose ride does not serve the requested stops in the correct order is never presented. **[AGREED]**

### 10.6 Route alerts

- Created from the current criteria, optionally adjusted: wider time window, flexible stops (nearby hubs on the same route).
- The system sends a push notification (and SMS fallback) when a matching ride is published or becomes available.
- Alerts are reusable: passengers save a route and time window (for example Ayat → Bole, weekdays 7:00–8:00).
- Users control and can disable alerts.
- Operations sees aggregated unfulfilled alert data to identify underserved routes and times and recruit drivers.

### 10.7 En-route booking

A core feature from the MVP: Condo Ride is **not only for rides booked in advance**. A passenger can join a ride that has **already started** at an **upcoming stop**, if seats are free going their way and the driver accepts. Rides on the way are shown on Home and in results beside scheduled rides, not only in a separate tab. A passenger may ask when:

1. The pickup stop is still ahead of the vehicle, with enough time for the driver to answer (default: at least 3 minutes away).
2. The passenger's destination stop comes after the pickup stop on the route.
3. Enough seats are available on every route section between the pickup and drop-off stops.
4. Pickup and drop-off are permitted at those stops.
5. The driver has no conflicting state.

**The driver must accept every en-route booking.** It is never added automatically. Before a ride starts (`PUBLISHED` or `READY_TO_DEPART`), a booking is an `ADVANCE` booking and confirms instantly, because the driver accepted bookings by publishing the ride.

This is not on-demand matching: the ride keeps its platform route, stops and fares, and the passenger chooses the ride. Joining is on by default for every ride; the driver can turn it off for a ride, and operations can turn it off for a route. On the driver's home the switch "You're online" does it for all their rides at once: offline, nobody new can ask to join on the way, while published rides can still be booked and booked passengers keep their seats.

**What passengers see for en-route rides:**

- The vehicle's real-time position on the route map.
- The number of stops until their pickup.
- **Estimated arrival time** at their pickup stop.
- **Estimated waiting time** (how long from now until the driver reaches their stop).
- Available seats on their travel section.
- The fare for their section.

En-route bookings are recorded distinctly from advance bookings so operations and analytics can measure the feature.

### 10.8 Peak-hour features

Peak hours (defaults: 06:30–09:00 morning, 17:00–19:30 evening; configurable per route, and so per direction) are the primary use case.

**For passengers:**

- **Peak hours on the home screen**: when the chosen route is busiest next, above its upcoming rides.
- **Quick rebook** — the usual ride of the last two weeks, offered on the next day that fits. One tap opens the confirmation with everything filled in; the passenger still sees the fare and confirms (AC-06, AC-33).
- **Peak demand indicator** — shows how many others still look for a ride on the route in that peak window, never who, and nothing below three people.

**For drivers:**

- **Peak-hour earnings estimate** — show expected earnings for publishing a ride during peak hours on underserved routes.
- **Peak-hour suggestions** — show drivers in the app the routes and times that lack seats and where their vehicle can earn well. The driver decides; nobody is dispatched. No push messages for it in the MVP.

**For operations:**

- **Peak-hour demand dashboard** — real-time demand versus supply by route and direction during peak windows.
- **Unfulfilled alerts** during peak hours, showing where passengers are searching but no rides exist.

### 10.9 Outbound and return journeys

Outbound and return journeys are independent objects even when created together. Each has its own route and direction, departure date/time, bookings, seat inventory by section, fare calculation, cancellation and completion status.

Drivers can publish a return journey alongside an outbound journey and optionally link the two as a recurring commute pattern. The link is for convenience, analytics and driver planning only:

- It does not merge seat inventory or bookings.
- It does not require the driver to complete a return before departing on an independently confirmed outbound journey.
- It does not guarantee return demand.

The platform aggregates reverse-direction demand (from route alerts and completed bookings) and shows drivers where return journeys are needed. Product copy must describe these as matching opportunities, never as promised passengers.

## 11. Recurring commuting

Recurring commuting is the core differentiator and is first-class from the MVP.

### 11.1 Recurring ride schedules (driver) — MVP [AGREED]

- A driver defines a registered route, vehicle, days of week, departure time, seats, payment methods and booking cutoff, with a start date and an optional end date.
- The system generates independent ride instances up to the horizon (default 14 days). Each instance can be booked, edited, cancelled or completed independently.
- Paired outbound/return schedules are supported as **two independent schedules created together and optionally linked**. Each direction has separate demand, bookings, seat inventory, pricing, cancellation and completion. The link never forces one direction to operate because the other operates.
- Editing a schedule affects only future, ungenerated or unbooked instances; booked instances require explicit per-instance changes with passenger notification and consent where material.

### 11.2 Recurring seat bookings (passenger) — MVP [RECOMMENDATION]

This is the MVP form of commute groups and delivers the core commuter value without a separate group object.

- A passenger subscribes to a recurring schedule for selected days with seats, pickup and drop-off stops.
- The system creates an individual booking for each generated instance (subject to segment seat availability), so each day has its own booking, payment, attendance and cancellation record. **[AGREED]**
- The passenger can skip a single day without cancelling the subscription. **[AGREED]**
- Payment: cash per day, or digital per day (one checkout per occurrence) in MVP. Paying for a week of occurrences in one checkout is `P2` (`D-12`).
- A recurring booking pauses automatically after a configurable number of consecutive no-shows (default 2), with notification.
- If the driver cancels an instance, the passenger is notified and offered alternatives (Smart search pre-filled for the same criteria).

### 11.3 Commute groups — P2

Groups linked to a community, route, direction and departure window, with operating days, member invitations, approved replacement drivers, vacancy filling and per-instance reminders. The group is a coordination object; each journey is still a separate ride instance with separate bookings, payments and attendance. **[AGREED]**

## 12. Communities, hubs, places and pickup zones

Each community has: names (AM/EN), description, sub-city/woreda, boundary and centroid, service status (`PLANNED`, `PILOT`, `ACTIVE`, `PAUSED`), approved pickup hubs and drop-off points, gates, blocks and landmarks, supported routes and popular destinations, launch campaigns, and assigned operations staff.

**Hub compliance.** A hub is approved only after operations confirm it is a lawful, safe stopping place: not a bus terminal, not a main-road stop where ride-hailing stopping is prohibited, with space to wait off the carriageway (REG-04). Each hub records its approval date and approver, and is re-checked when city rules change.

**Pickup zones.** Operations may group nearby hubs into pickup zones for analytics and driver instructions. Zone membership is approximate operational metadata only. The actual passenger boarding place remains a specific place stored on the booking.

Membership verification is configurable per community: open, invitation code, admin approval, or residency evidence. Membership is never exposed publicly. **MVP default:** open browsing for everyone; community membership is used for alerts, campaigns and ranking, not as a gate (`D-18`).

## 13. Booking and seat management

### 13.1 Booking rules

A passenger can book seats on a ride if:

- The ride is bookable: published and before cutoff, departing soon, or in progress with seats available at upcoming stops.
- The pickup and drop-off are stops on the ride's route, in the correct order, with the appropriate pickup/drop-off permissions.
- Enough seats are free on **every route section** between pickup and drop-off. Seat inventory is segment-aware from the MVP; a passenger's seat becomes reusable after their drop-off section.
- The passenger is not restricted (account, safety, unpaid obligations, or a cash restriction after repeated cash no-shows).
- The payment method is allowed by the ride **and** the driver is cash-eligible if cash is chosen.
- The passenger has no other active booking whose time overlaps (configurable).

Bookings on published rides are **instant-confirm** by default: publishing a ride is the driver's acceptance of bookings within its terms. **En-route bookings on rides that are `IN_PROGRESS` require driver confirmation**, because the driver must verify the pickup is still reachable. **[AGREED]**

The system distinguishes two participation types:

- `ADVANCE` — booked against a published ride before departure.
- `EN_ROUTE` — booked on an active ride at an upcoming stop.

### 13.2 Seat holds, driver confirmation and payment timing

- Segment seat reservation is atomic and concurrency-safe. A multi-seat booking either reserves all required sections or fails without partial allocation.
- Standard digital/wallet booking: choosing the payment method creates a **seat hold** (default 10 minutes) while the passenger completes payment. The booking is confirmed only after backend payment verification.
- Standard cash booking: confirms immediately (no payment hold), subject to driver cash eligibility under lock.
- En-route booking on an active ride:
  1. The booking enters `PENDING_DRIVER_APPROVAL` with seats temporarily reserved and a driver response deadline (default 2 minutes, always ending at least 1 minute before the vehicle reaches the pickup).
  2. No payment is taken before driver acceptance.
  3. If the driver accepts, cash confirms immediately; digital/wallet moves to `HELD` for a **shorter payment window** that ends before the vehicle reaches the pickup. The driver is told to stop only once the booking is confirmed.
  4. If the driver rejects or the deadline expires, seats are released exactly once and the passenger is notified with alternatives.
- Gateway mobile-money payments are treated as **immediate capture**, not authorise-then-capture, unless a provider confirms support for holds (`D-08`). Fares are collected at booking and refunded according to policy.
- **Late payment confirmation:** if payment succeeds after the hold expired, the system confirms the booking if seats remain on all sections; otherwise it refunds automatically (to the original method, or as wallet credit where enabled and accepted) and notifies the passenger.
- Wallet payment (where enabled) reserves the amount at confirmation and captures it at completion.

### 13.3 Group booking

One booking may reserve several seats atomically across all affected sections. The booking records the booker and the number of travellers; traveller names are optional in MVP (required when booking for another person in `P2`).

### 13.4 Booking for another person — P2

The booker provides the traveller's name and phone; the traveller receives the pickup, driver and boarding details by SMS. The booker is never shown as the traveller.

### 13.5 Waitlist — P2

When a journey section is full and the driver allows a waitlist: offer a freed seat to the next eligible passenger with an acceptance window (default 5 minutes), confirm only after acceptance and payment/cash confirmation, then move down the list on expiry. A seat is never offered to two passengers at once. **[AGREED]**

### 13.6 Boarding verification

- Each confirmed booking has a **4-digit boarding PIN** and a **QR code**. The driver scans or enters it, or (fallback) checks the passenger's name and booking from the manifest.
- Verification works **offline**: the driver app downloads the manifest before departure, and codes can be validated locally; results sync later.
- Boarding is recorded per booking (all seats on the booking board together in MVP).
- Drop-off completion is recorded per booking so the seat is no longer counted on later sections and analytics can measure segment occupancy.

### 13.7 Departure guarantees, conditional departures and cancellations [OPEN D-10 for values]

The driver and platform distinguish:

- **Guaranteed departure** — the driver commits to depart at the confirmed time regardless of whether all seats are occupied. Cancellation is treated as driver fault except for documented safety, vehicle breakdown or another approved reason, with reliability consequences and passenger refunds.
- **Conditional departure** — operation depends on a configured minimum passenger count or minimum journey revenue. The condition and decision deadline are shown before booking. If the minimum is not reached by the deadline, the system notifies passengers then (not at departure), and the journey becomes `NOT_OPERATED` unless the driver explicitly chooses to operate anyway. Refunds and alternative-booking offers follow the configured policy.

The cancellation policy framework remains configurable by journey type and category and is shown before booking:

| Event | Default starting rule |
|---|---|
| Passenger cancels ≥ 60 min before departure (scheduled) | Free; full refund |
| Passenger cancels < 60 min before departure | Cancellation fee up to a configured % of the fare, digital payments only |
| Passenger no-show (driver waited the configured grace period at the pickup, default 3 min car / 5 min minibus) | Digital: fare not refunded (driver paid per policy). Cash: no fee collected; counts towards a reliability restriction |
| Repeated cash no-shows (default 2 within 30 days) | Passenger must pay digitally for future bookings for a configured period |
| Driver cancels or no-shows | Full refund; passenger offered alternatives; driver reliability penalty; repeated events lead to review |
| Ride not operated because a disclosed minimum condition was not reached by the deadline | Full refund; passengers notified at the deadline (not at departure) |

Cash passengers cannot be charged a fee in practice, so reliability restrictions replace fees. The consumer terms must describe fees clearly (see the regulatory review).

### 13.8 Pickup from the block [AGREED 2026-12-31]

A passenger who books ahead chooses where to get on: at the route's stop, included in the fare, or at their block for an amount on top.

- **The driver decides per trip** whether to offer it ("Doorstep pickups", off unless switched on). It stays a fixed route: the block must be within 500 m of a stop, and a driver collects at most two bookings per trip this way.
- **ETB 10 per booking**, however many seats, shown before booking and on the receipt. The driver keeps all of it: Condo Ride takes no commission.
- The vehicle comes to the block 4 minutes before the stop. Passenger and driver both see that time. If they miss each other, the passenger can still get on at the stop.
- Not when joining a ride on its way, and not yet for repeating bookings.
- Staff change the amount, the limits and the minutes in the console, or switch it off.
- The block is typed for each booking. Who sees it: §8.3.

## 14. Fares and pricing

### 14.1 Platform-controlled pricing [AGREED]

- The **platform controls all fare calculation**. Drivers do not set fares, adjust fares or bid on prices. Fares are determined by the route, the pickup-to-drop-off section, the vehicle category and the platform's fare tables.
- Fares are fixed and shown before booking, per seat and in total, in ETB, **including all taxes and fees** (consumer law, REG-16). **[AGREED]**
- Every completed paid booking produces an immediate electronic receipt in Amharic and English, designed to become a compliant tax invoice when required (REG-15).
- Fares are rounded to the configured rounding step (default 1 ETB).
- For shared journeys, each passenger is charged for their own pickup-to-drop-off travel section, not for the vehicle's whole journey.
- The fare quote, pricing-rule versions, commission rule version and any discounts are **snapshotted on the booking**; later configuration changes never change a confirmed booking. **[AGREED]**
- Commission is configurable by category, route, direction, campaign or driver programme. **[AGREED]**

### 14.2 Pricing models

The pricing engine considers:

- Passenger pickup and drop-off stops (or route offsets).
- Route distance and estimated journey duration for the passenger's section.
- Registered route, direction and time period.
- Vehicle category.
- Relevant pricing rules, including minimum and maximum fares.
- Approved promotions and discounts.

Fare models:

- **MVP primary: route fare tables** — a per-seat price for each pickup/drop-off stop pair and vehicle category. Admin-controlled. Larger vehicles may have a lower per-seat fare. **[AGREED]**
- **Distance-based fallback:** minimum fare + per km + per minute, with minimum and maximum, per category. Used for stop pairs not in the fare table.
- **Fuel-price review:** Ethiopian fuel prices change periodically. The fare-table workflow supports a quick, approved, versioned re-pricing (for example applying a percentage change across a category), effective from a date, without affecting existing bookings.
- **Campaign adjustments** are applied on top of the reference fare and shown in the quote.

### 14.3 Directional pricing

The pricing architecture supports configurable rules by route, direction and time period. For example, operations may discount return-direction passenger fares during hours when return demand is weak, or run a driver campaign for completing eligible return journeys.

Rules:

- Directional variation must be transparent in the passenger quote and subject to administrator-defined minimum/maximum fares and approval.
- Directional campaigns use only the existing driver reward types `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`. No additional driver reward type may be introduced without explicit approval. **[AGREED]**
- Passenger promotions remain campaign-funded promotional value; they never become withdrawable cash.

### 14.4 Commission base [RECOMMENDATION, OPEN D-09]

- Commission is computed on the **fare agreed with the driver** (the reference fare).
- **Platform-funded** discounts and promotional credits do **not** reduce the driver's earnings or the commission base; the platform bears them.
- Each campaign records `funded_by = PLATFORM`.
- The amount for a pickup from the block (§13.8) is not part of the fare: no commission on it. **[AGREED 2026-12-31]**

### 14.5 Departure and occupancy conditions

Configurable per route/category/ride; never universal. **[AGREED]** A conditional departure may use minimum passenger count or minimum journey revenue. When used, the passenger sees the condition and decision deadline before booking. Guaranteed departures do not use these conditions.

### 14.6 Driver earnings transparency

Before publishing a journey, the driver sees:

- Expected passenger revenue at current fare levels and typical occupancy for the route/time.
- Platform commission and applicable taxes/fees where confirmed.
- Expected net driver earnings at various occupancy levels.
- Any applicable reward or commission-free-journey effect.

Estimates are clearly labelled and never guarantee occupancy or future demand. **[AGREED]**

### 14.7 Tax display [OPEN D-14]

The VAT rate is 15% **[VERIFIED — primary]**. Whether VAT applies only to Condo Ride's commission (the earlier treatment) or to the **full passenger fare** (reported under VAT Regulation 570/2025 and a 2026 Ministry of Revenues position, both unconfirmed) is a **pre-pilot gate** (REG-13). The pricing engine supports both regimes, disabled until configured. The business must model fares under both before launch.

## 15. Driver experience

### 15.1 Onboarding

Application → document upload (camera capture, compressed) → review by a verification officer (approve / request changes / reject, with reasons) → vehicle approval with verified passenger capacity → short in-app orientation (safety, cash rules, commission, boarding) → approved. Document expiry reminders at 30, 14 and 3 days.

### 15.2 Publishing a journey

1. Select a registered route and direction.
2. Select one or more pickup locations on that route where the driver is willing to collect passengers.
3. Select departure date/time or "leaving in N minutes".
4. Select vehicle and seats offered (≤ approved capacity).
5. Review platform-calculated fares, payment methods, pickups from the block (§13.8), departure policy, booking cutoff, minimum passenger/revenue condition if any.
6. Optionally create a linked but independent return journey or recurring schedule.

### 15.3 Running a ride

Manifest (offline-capable) → "Ready to depart" → boarding verification per booking → mark no-shows after the grace period → start ride → live location shared with booked passengers and trusted-contact links → ordered drop-offs → confirm cash collected per cash booking → complete ride. The completion screen shows the commission, any commission-free reward applied, and the updated liability and cash eligibility.

**En-route booking requests** arrive during the ride as a full-width card with a sound and large Accept and Decline buttons, usable at a glance while driving (D05a), and as a push notification when the app is in the background. Requests are shown one at a time, soonest pickup first. The driver sees: passenger pickup stop, number of stops away, estimated time to reach that stop, seats requested, and fare. The driver accepts or rejects. Rejecting has no penalty.

### 15.4 Earnings forecast

Before publishing, show estimated earnings from confirmed bookings at the current fare, minus commission and plus applicable rewards. Also show **peak-hour earnings potential** for the route and time. Clearly label estimates; never guarantee occupancy. **[AGREED]**

### 15.5 Driver dashboard and wallet [AGREED]

Shown separately, never as one ambiguous balance:

- **Earnings balance** — money Condo Ride owes the driver (digital fares net of commission and liability deductions, plus cash rewards), with the next payout date.
- **Prepaid balance** — the driver's deposits available to settle commission.
- **Commission owed** — outstanding cash-ride commission, with a list of the rides it came from.
- **Cash-ride eligibility** — eligible or restricted, with progress against both thresholds (for example "6 of 10 unsettled cash rides; 640 of 1,000 ETB") and warnings at 80%.
- Settlement actions (pay now, top up the prepaid balance), payout history, reward progress, upcoming outbound/return journeys, verification status.

## 16. Payments, wallets and financial rules

The detailed financial design, ledger and journal entries are in the payments document. This section states the product rules.

### 16.1 Payment methods [AGREED]

Decided by the founder on 2027-01-02 (`D-35`). It replaces the cash-first plan.

1. **Online** — the main method, on every ride. One provider collects for the whole platform, as the platform sets it: **ArifPay by default**, or Chapa. The person chooses telebirr, CBE Birr or another method on the provider's page.
2. **Cash** — the passenger pays the driver directly. Only when **both** allow it:
   - the **platform** has switched cash on (off by default), and
   - the **driver** has accepted cash for that trip or repeating trip (off by default).
3. **Condo Wallet** — passenger wallet (promotional balance in MVP; deposited balance subject to Section 16.3).

- A driver cannot refuse online payment.
- When the platform switches cash off, no new cash bookings are made; confirmed ones stay as agreed. Trips that drivers opened for cash take it again when it is switched on again.
- The limits for unpaid commission (§16.8) apply on top: a driver over a limit gets no new cash bookings.
- **Drivers pay commission** online, in the same way as passengers, or by bank transfer that is checked with Veritas (§16.7).

Gateway integrations sit behind a provider-independent interface. Payment success is always verified by the backend, never trusted from the app. **[AGREED]**

### 16.2 Legal model of money flows [RECOMMENDATION, OPEN D-04]

To keep regulatory exposure manageable, Condo Ride acts as the **driver's booking and collection agent**: the driver provides the transport; Condo Ride sells the booking service, collects digital fares on the driver's behalf through licensed gateways, deducts its commission and pays the balance to the driver. This model must be confirmed by counsel together with its tax consequences (REG-11, REG-13). Fallback if counsel objects: Chapa subaccount splits.

- **Gateway constraints to design for [VERIFIED — provider docs]:** no authorise-then-capture; Chapa payouts (transfers) run only Mon–Sat 08:30–16:30; M-Pesa via Chapa has a 20 ETB minimum; ArifPay webhooks are unsigned and not retried, so every payment is confirmed by calling the provider's verify API.

### 16.3 Passenger wallet [AGREED as optional; activation gated]

- Displays **deposited balance** and **promotional balance** separately. **[AGREED]**
- Every top-up, reservation, capture, release, refund, promotional credit and adjustment is recorded.
- Deposited balance never goes negative.
- **Regulatory gate [VERIFIED — primary, REG-10]:** NBE Directive ONPS/09/2023 (amended 2025) prohibits issuing a payment instrument without NBE licence or authorisation. Promotional balance (granted free, no cash value) is in MVP. Deposited top-ups are built behind a feature flag and activated only after counsel confirms a route (`D-05`).

### 16.4 Promotional credits [AGREED]

Tracked separately with source, campaign, expiry, eligibility and reversal rules; never withdrawable as cash. **[RECOMMENDATION]** In MVP, promotional credit is redeemable on digitally paid bookings only (which also encourages digital adoption).

### 16.5 Driver wallet [AGREED as first-class]

The driver wallet comprises three separately shown parts: earnings balance, prepaid balance and commission owed (Section 15.5).

- **Prepaid deposits** are made through Chapa or ArifPay and are spent only on Condo Ride commission and fees. **An unused prepaid balance is refundable to the driver on request.** The per-driver prepaid balance is capped by configuration (default ETB 5,000) (`D-06`).
- **Earnings** from digital rides and cash rewards are paid out to the driver's verified bank account or mobile wallet: weekly by default, or on request above a minimum amount.

### 16.6 Digitally paid ride [AGREED, sequence refined]

1. The passenger pays at booking; the backend verifies the payment.
2. At completion, the final fare is confirmed; the commission is calculated from the snapshot unless a commission-free journey reward applies.
3. The driver's net amount (fare − commission) is credited to the driver's earnings balance.
4. Outstanding cash commission is deducted from these proceeds automatically (oldest liability first). **[AGREED]**
5. The remainder stays in the earnings balance for payout.

### 16.7 Cash ride and driver liability [AGREED]

1. The passenger pays the fare to the driver.
2. The driver confirms cash collected for each cash booking (if that is wrong, passenger or driver writes to Condo Ride from the trip: §20).
3. On ride completion, the commission is calculated for the collected cash bookings.
4. Unless a valid commission-free journey reward waives it, the commission becomes an **outstanding liability**.
5. The driver pays by (a) an online payment through the platform's provider, or (b) a bank transfer to Condo Ride whose transaction number is checked automatically with Veritas; people check what Veritas cannot confirm. Commission still owed is also deducted from the next online-ride proceeds. Prepaid balance stays off until `D-06` is cleared.

No liability is created at booking, for cancelled rides, no-show bookings or bookings marked "not collected". **[AGREED]**

### 16.8 Cash-ride eligibility limits [AGREED]

- Two independent configurable thresholds: **maximum unsettled cash rides** and **maximum outstanding commission amount**. Reaching either disables cash eligibility.
- When ineligible, the driver's rides stop accepting **new** cash bookings; digital bookings remain available.
- **[RECOMMENDATION]** Already-confirmed cash bookings are honoured so passengers are not stranded.
- Warnings at a configurable proportion (default 80%) of either limit.
- Eligibility is restored automatically when verified settlement brings both measures below their thresholds.
- Enforcement is authoritative, atomic and server-side.

### 16.9 Refunds, cancellations and disputes [AGREED]

- Driver cancellation or no-show triggers a full refund.
- Refunds go to the original payment method where the provider supports refunds. Chapa has a refund API; ArifPay refunds go through a manual finance queue. **[VERIFIED — provider docs]**
- Wallet credit is an option only with the passenger's consent and only where the wallet is enabled.
- A cash liability is reversed or adjusted if the ride is invalidated or found to be the driver's fault.
- Partial refunds and adjustments use linked ledger entries; financial history is never edited or deleted.

## 17. Passenger credit — future, approval-gated [AGREED]

A small "ride now, pay later" facility for trusted passengers may be offered later. The feature stays disabled. Do not activate until legal/regulatory and consumer-protection review is complete (`D-07`).

## 18. Driver rewards programme [AGREED]

The initial reward engine supports **exactly two reward types**:

### 18.1 `CASH_REWARD`

After meeting a programme's qualification rules, the driver earns a configured amount, credited to the **driver earnings balance** and paid out like other earnings.

### 18.2 `COMMISSION_FREE_JOURNEY`

After qualifying, the driver earns a configured number of commission-free completed journeys. Each redemption waives the platform commission on **one ride instance** (vehicle journey), not per seat or per booking. **[AGREED]**

- **[RECOMMENDATION]** Redemption is automatic: at ride completion, the oldest-expiring available award applies to the next eligible completed ride.
- Programmes may set a **maximum waived commission per journey** (cost control within the same reward type, not a new type).

### 18.3 Qualification rules

**As built (M7c):** the goal is a number of completed rides, occupied seats or on-time rides, per week, per month or once for the whole programme. A ride counts from a number of **paying** travellers on, optionally only on some routes, with some vehicles or in peak hours. Every programme has a budget, and a second person in finance agrees before it starts, before the budget is raised and before something is taken back. When the budget is used up the programme pauses; drivers who had reached the goal get their reward once it is raised. Until payouts start (M6), money from rewards can pay the commission a driver owes. Communities as a condition are not offered: routes do the same.


Configurable per programme: name, type, threshold (completed rides, occupied seats, on-time rides), period, award amount or journey count, eligible drivers/categories/routes/communities, dates, budget cap, award expiry, and stacking. Only legitimate completed journeys count. Awards are issued exactly once. **[AGREED]**

## 19. Passenger incentives

Mechanisms, each with eligibility, routes, communities, categories, dates, budget, expiry, stacking and reversal handling:

- **Cashback** (MVP) — fixed or percentage promotional credit after an eligible completed paid ride.
- **Referral reward** (MVP) — for a genuine new passenger after their configured number of completed paid rides.
- **Wallet credit** (P2) — fixed promotional credit for a campaign or action.
- **Group discount** (P2) — a fare discount for bookings with N or more seats.

Promotional value is never deposited money and never withdrawable.

**As built (M7c):** the app calls it *ride credit*. A paid ride gets cashback from one campaign at most. An invitation gives both people credit after the friend's first paid rides (the number is set per campaign); the friend enters the code within 30 days of signing up and before the first ride. Credit is collected from now on and **can be spent once rides can be paid in the app (M6)**; the app says so.

## 20. Safety, trust and passenger protection

- Driver identity, licence, vehicle, insurance, inspection and operating-licence verification, with expiry monitoring.
- Clear identification before boarding: driver photo and first name, vehicle colour, model and plate, and the boarding PIN/QR.
- **SOS button** during a ride: shows Ethiopian emergency numbers (police 991, ambulance 907, fire 939 — **[VERIFIED — secondary]**, to be confirmed locally, `D-20`), sends trusted contacts an SMS with a link to follow the person, and alerts the Condo Ride safety desk. For passengers and drivers, and still for 3 hours after getting off. "I am safe" tells the contacts; only the safety desk closes the call.
- **Trusted contacts:** up to 3 people, who are told only when the user calls for help. Adding them is a separate consent.
- **Trip sharing** by a link the passenger sends to whomever they like (opens a web page on `condo-website`; no app needed). It shows the trip until they get off and can be stopped at any time.
- Ratings in both directions with tags; moderation and abuse reporting.
- **Calls:** a booked passenger and the driver can call each other with the normal phone, also without internet, from 30 minutes before departure until 1 hour after the passenger got off. Only in that time do they see each other's number (`D-21`).
- **Chat:** they can write to each other in the app from the moment the seat is confirmed until 1 hour after the passenger got off; a cancelled booking ends it. After that, lost items go through Help. Condo Ride's safety team can read the chat of a trip only when there is a report or a call for help about it, and each reading is recorded. Chats are deleted 90 days after the last message.
- **Help and reports:** passengers and drivers write to Condo Ride from the trip or from their account about lost items, payments, a trip, their account or anything else, and report accidents, harassment and unsafe driving. It is a conversation in the app; every answer comes as a message. Reports go to the safety team only, and the person who is reported is not told who wrote. Staff history is audited.
- After a rating that names unsafe driving or rudeness, the app offers to tell Condo Ride what happened.

### 20.1 Privacy commitments (Personal Data Protection Proclamation 1321/2024, REG-08)

- Personal data is stored in Ethiopia (Art. 22).
- Core ride processing is based on the service contract. Marketing and non-essential analytics use separate, unbundled consents.
- Users can access, correct, export and request erasure of their data. Records under financial or legal retention are pseudonymised, not deleted. **As built (M8b):** a copy and deleting the account are in the app under Account, Your data. A deleted account is closed at once and erased after 14 days; signing in before then keeps it. Booked or planned rides, commission owed, money held for a driver and an open call for help come first.
- Automated restrictions (cash restriction, no-show restriction) can be reviewed by a person on request.
- Minimum account age is 18.

## 21. Notifications and communication

Channels: in-app inbox, push, and SMS fallback for critical events. Critical (SMS-eligible) events: booking confirmed, ride cancelled or changed, driver arriving, payment received or refunded, route alert triggered, waitlist seat offered (P2), OTP. Other events: reminders, reward progress, settlement and cash-limit warnings, document expiry, account status. Users manage non-essential preferences; transactional and safety messages follow the approved communication policy. All templates exist in Amharic and English.

## 22. Admin and operations console

A web console with role-based, audited access:

1. **Dashboard** — live rides by state, today's bookings, unfulfilled route alerts by route/direction/peak-window, outstanding liabilities, peak-hour demand/supply balance and alerts.
2. **Communities, places and zones** — communities, hubs, landmarks, aliases (AM/EN), boarding instructions, pickup zones and hub compliance.
3. **Routes and pricing** — registered routes, directional metadata, reverse-route links, versions, ordered stops, pickup/drop-off permissions, fare tables, directional pricing rules, commission rules and policies.
4. **Drivers and vehicles** — onboarding queue, document review, capacity approval, suspensions and performance.
5. **Passengers** — accounts, restrictions, support history (credit eligibility visible but inert).
6. **Ride monitoring** — map and list by lifecycle state; manual intervention (cancel, complete on behalf of a driver with evidence) with audit.
7. **Bookings** — status, participation type, segment seat inventory, boarding/drop-off state, cancellations and no-shows.
8. **Demand insights** — unfulfilled route alerts by route/direction/time, peak-hour demand heatmaps, underserved routes, manual driver recruitment suggestions.
9. **Payments and wallets** — payment intents, provider events, refunds, wallet ledgers.
10. **Driver finance** — liabilities by ride and age, prepaid balances, settlements, payouts, cash-eligibility status and overrides.
11. **Reconciliation** — provider settlement imports, exceptions, resolution workflow.
12. **Rewards and campaigns** — programmes, budgets, progress, awards, waivers, directional campaigns and expenditure against contribution margin.
13. **Support and safety** — questions and reports with the conversation, notes for colleagues and who takes care of them; calls for help (SOS).
14. **Analytics** — directional demand, supply, occupancy (overall and peak-hour), repeat usage, driver supply, revenue, incentive cost and unmatched demand.
15. **Configuration** — feature flags, platform limits, fare tables, matching weights, departure policies, providers and notification templates. *Staff can change prices, commission, limits, rewards, and the rules for cancelling, waiting, joining, booking times and ranking (M7f); what the terms of use promise can only become kinder. Providers and message texts still need a deployment.*
16. **Regulatory reporting** — exports for the Transport Bureau and Ministry data-sharing obligations; driver earnings exports; data-protection request log and breach register (REG-08). *Built (M7d, M7f).*

Manual financial changes require a reason and, above a configured amount, dual approval. Admins can never overwrite a balance; all changes are ledger entries. **[AGREED]**

## 23. Analytics and success measures

**Passenger:** search-to-booking conversion; time to book; repeat rate (7- and 30-day); rides per active passenger; recurring-booking retention; cancellation and no-show rates; digital payment share; promotion redemption and referral conversion; **peak-hour booking rate**.

**Driver:** approved and active drivers; activation time; completed rides per active driver; average occupied seats per route section and occupancy rate; earnings per ride and per active hour; on-time rate; cancellation rate; en-route booking acceptance rate; outstanding commission and settlement age; drivers restricted from cash; reward cost per completed ride; **peak-hour participation**.

**Marketplace:** completed rides by community, route, direction, time and category; searches with no result; route alerts created and fulfilled; en-route bookings as a percentage of total bookings; unfilled seats by section; GMV, commission, refunds, gateway fees, incentive cost, contribution margin and liability write-offs; **peak-hour occupancy rate versus off-peak**.

**Directional demand and supply (MVP):** passenger bookings and route alerts by direction; completed journeys by direction; available seats by direction; average occupancy; unmatched demand; average fares; driver earnings; cancelled journeys; and demand imbalance between outbound and return directions. Reports are sliceable by route, community, time period and vehicle category.

**As built (M7d).** Reports in the console count, for up to 92 days and by route, direction, community, vehicle category and peak or off-peak time: trips, passengers, people who joined on the way, no-shows, cancellations, seats offered and free, seats filled (by distance), departures on time, fares, commission, driver earnings, and people who searched and found no ride. The dashboard shows today against the same weekday last week. Route alerts without a ride are on the Peak hours page; what drivers owe is under Payments. Not built yet: repeat usage, conversion, funnel and retention figures, and reward cost against the margin.

Launch targets are set after pilot baselines (`D-22`). Downloads and registrations are never the only measure.

## 24. Delivery phases (summary)

The full plan, dependencies and exit criteria are in the roadmap document.

- **Phase 0 — Validation and readiness (before build completes):** legal opinion on transport licensing, payments/wallet, tax and data protection; merchant onboarding with Chapa and ArifPay; route/demand research in 2–3 condominium sites; driver recruitment; gazetteer of hubs, pickup zones and route stops; support and safety procedures.
- **Phase 1 — MVP pilot:** everything marked MVP in Section 5.1, on 2–3 communities and a small set of registered routes. This includes schedule-based ride publishing, en-route booking, segment-aware inventory, recurring schedules and seat bookings, all three discovery paths (Browse, Smart search, Route alerts), peak-hour features, directional analytics, and the full financial architecture.
- **Phase 2 — Growth:** waitlist, commute groups, booking for others, demand aggregation and driver matching optimisation, multi-occurrence checkout, Afaan Oromo, assistant role, wallet credit and group discount, passenger deposited wallet if cleared, enhanced return-demand optimisation.
- **Phase 3 — Advanced:** flexible pooling, dynamic multi-stop optimisation, commuter passes, corporate accounts, family wallet, loyalty tiers, passenger credit only after approval, new cities.

**Why this MVP cut:** the pilot must prove the route-based marketplace, segment inventory and recurring commuting because these are core to the product's value. It avoids on-demand hailing complexity and machine-learning matching: everything uses transparent, configurable rules on predefined routes. Demand aggregation and advanced matching optimisation are deferred to P2.

## 25. Acceptance criteria for critical flows

| ID | Criterion | Phase |
|---|---|---|
| AC-01 | A verified driver publishes a journey on a registered route with one or more pickup locations and an approved vehicle; offered seats cannot exceed approved capacity. | MVP |
| AC-02 | A passenger browses rides and filters by newly published, scheduled, departing soon, on the way and available seats. | MVP |
| AC-03 | A passenger searches for tomorrow morning, compares rides with fare, pickup time, estimated waiting time and remaining seats for their section, and books one or more seats. | MVP |
| AC-04 | Concurrent bookings cannot reserve the same last seat or exceed capacity on any route section; a seat freed by an earlier drop-off can be booked on a later compatible section. | MVP |
| AC-05 | Smart search returns ranked rides based on route, time, section seats, fare and driver reliability — not the nearest vehicle. | MVP |
| AC-06 | No driver is assigned, no booking confirmed and no payment taken until the passenger explicitly accepts a concrete ride. | MVP |
| AC-07 | With no acceptable result, a passenger creates a route alert without re-entering criteria; they are notified when a matching ride is published. | MVP |
| AC-08 | A recurring schedule generates independent instances; generation is idempotent; cancelling one instance does not affect others. | MVP |
| AC-09 | A recurring seat booking creates one booking per instance; skipping a day affects only that day. | MVP |
| AC-10 | A passenger pays through Chapa and through ArifPay; the booking is confirmed only after backend verification; a late success after hold expiry confirms or refunds automatically. | MVP |
| AC-11 | A cash booking is confirmed only if the driver is cash-eligible at that moment. | MVP |
| AC-12 | A completed cash ride with collected cash bookings creates one liability for that ride, unless a commission-free journey reward applies. | MVP |
| AC-13 | A driver settles commission using the prepaid balance, a direct online payment and a deduction from digital proceeds; each allocation is traceable and nothing is settled twice. | MVP |
| AC-14 | A driver reaching either cash threshold cannot receive new cash bookings but still receives digital bookings; eligibility returns automatically after settlement. | MVP |
| AC-15 | Digital earnings are paid out to the driver's verified destination; payouts reconcile with the ledger. | MVP |
| AC-16 | `CASH_REWARD` and `COMMISSION_FREE_JOURNEY` awards are issued exactly once; a waiver applies to one ride instance only. | MVP |
| AC-17 | Cashback and referral rewards are credited exactly once, remain promotional and are reversed when the qualifying ride is refunded. | MVP |
| AC-18 | Webhook retries, duplicate callbacks, refunds and replays never create duplicate ledger postings. | MVP |
| AC-19 | Boarding verification works with no connectivity and syncs correctly afterwards. | MVP |
| AC-20 | All passenger-facing times can be shown in Ethiopian or international time, and the convention is always indicated. | MVP |
| AC-21 | Admins configure fares, commission, directional pricing rules, policies, cash limits, matching weights and reward rules without deployment; sensitive actions are permissioned and audited. | MVP |
| AC-22 | An expired mandatory document blocks new publishing. | MVP |
| AC-23 | Screens never present a candidate as confirmed; booking, payment and refund states are clearly distinguished. | MVP |
| AC-24 | A passenger can join a ride that has already started, only when the pickup stop is still ahead of the vehicle and seats are free on every section of their trip. The booking confirms only after the driver accepts; declining, no answer, or passing the stop releases the seats and charges nothing. | MVP |
| AC-25 | Outbound and return journeys have independent bookings, inventory, pricing, cancellation and completion even when linked. | MVP |
| AC-26 | Directional analytics report demand, completed journeys, seats, occupancy, unmatched alerts, availability, fares, earnings, cancellations and outbound/return imbalance. | MVP |
| AC-27 | Fares are set by the platform and shown to passengers including all taxes; drivers see net earnings before publishing. | MVP |
| AC-28 | The route timeline view shows all upcoming departures on a route with seat availability. | MVP |
| AC-29 | Active rides show real-time vehicle position and estimated waiting time at upcoming stops. | MVP |
| AC-30 | Peak-hour demand and supply are visible in the admin dashboard by route and direction. | MVP |
| AC-31 | Waitlist promotion never double-offers a seat. | P2 |
| AC-32 | Passenger deposited wallet top-ups, holds, captures and refunds keep deposited and promotional funds distinct. | P2 (gated) |
| AC-33 | A passenger is never silently assigned to a ride or charged without explicit acceptance. | MVP |

## 26. Assumptions and open decisions

All open decisions (`D-xx`) are in the decision register. Key product decisions before the pilot: legal operating model and eligible vehicle types (`D-01`, `D-03`), launch communities and routes (`D-02`), wallet structure (`D-05`), fares and commission (`D-09`), cancellation and no-show values (`D-10`), payout method (`D-13`), tax treatment (`D-14`) and cash-limit threshold values (`D-28`).

## 27. Definition of a successful MVP

The MVP is ready for a controlled pilot when:

- Passengers reliably discover and book shared rides through Browse, Smart search and Route alerts, with no silent assignment.
- Drivers publish journeys on registered routes with approved vehicles, including recurring schedules and recurring seat bookings.
- En-route booking works for active rides at upcoming stops, with driver confirmation.
- Segment-based seat inventory stays correct under concurrency and supports passengers boarding and alighting on different sections.
- Outbound and return journeys are independent even when linked, and directional analytics are available to operations.
- Fare and commission calculations are reproducible from snapshots; drivers see net earnings before publishing.
- Chapa and ArifPay payments, refunds and driver payouts work end-to-end.
- Cash liabilities, both thresholds and all three settlement paths work and are enforced server-side.
- Reward issuance is accurate and idempotent, using only `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`.
- Operations can verify drivers, configure routes, monitor rides, handle refunds and disputes, analyse directional demand and peak-hour patterns, and reconcile daily.
- Offline boarding, SMS fallback and Ethiopian time display work on low-end Android devices.
- Peak-hour features show demand/supply balance and help operations recruit drivers for underserved routes/times.
- Waiting time and ETA estimates are shown for active rides at upcoming stops.
- Safety, support and incident procedures are staffed and tested.
- Counsel has confirmed the legal conditions for the pilot, and the regulatory gates are recorded.

---

**End of Product Requirements Specification**
