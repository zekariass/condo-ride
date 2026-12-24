# Condo Ride — Product Requirements Specification

**Document:** Product requirements and experience baseline
**Version:** 2.1
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions listed in the decision register
**Date:** 2026-12-09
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
4. Do not build advanced dynamic route optimisation, machine-learning matching or arbitrary-stop flexible pooling in the MVP. The MVP uses transparent, configurable rules for route compatibility, basic demand aggregation, segment inventory and joining existing journeys.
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
| Communities, pickup hubs, landmarks, pickup zones, registered routes and ordered route locations | ✔ | | |
| Driver Schedule Mode and Instant Mode, independently enabled | ✔ | | |
| Route-selection strategies: driver-selected route and first-accepted-request route | ✔ for single journeys | Recurring first-accepted-request schedules | |
| Multiple initial collection points for scheduled journeys | ✔ | | |
| **Browse rides** | ✔ | | |
| **Find me a ride** — ranked published journeys + compatible available drivers | ✔ | | |
| **Request a ride** — open request, driver response, passenger accepts | ✔ | | |
| Basic deterministic demand aggregation into journey opportunities | ✔ | Broader multi-zone clustering | Advanced optimisation |
| Scheduled, immediate and departing-soon journeys | ✔ | | |
| Instant-mode matching using live driver location | ✔ | | |
| Passengers joining an existing scheduled journey, including in-progress joining under strict compatibility and detour rules | ✔ (feature-flagged per route) | Material-change consent workflows | |
| Segment-aware seat inventory and seat reuse along a route | ✔ | Finer point-level/sub-segment inventory | |
| Recurring ride schedules (driver) | ✔ | | |
| Recurring seat bookings (passenger subscribes to a schedule) | ✔ | | |
| Paired but financially and operationally independent outbound/return schedules | ✔ | | |
| Reverse-direction demand aggregation and return-journey opportunities | ✔ basic | | |
| Group booking (multiple seats) | ✔ | | |
| Booking for another person | | ✔ | |
| Waitlist | | ✔ | |
| Commute groups (invite, membership, replacement drivers) | | ✔ | |
| Flexible pickup/drop-off pooling and dynamic multi-stop insertion optimisation | | | ✔ |
| Cash payment and cash commission liability with both thresholds | ✔ | | |
| Chapa integration | ✔ | | |
| ArifPay integration | ✔ (second adapter, before pilot payments go live) | | |
| Driver wallet: prepaid deposits, settlement of liabilities, earnings, payouts | ✔ | | |
| Passenger promotional balance | ✔ | | |
| Passenger deposited wallet (top-ups) | Built behind a flag; activation gated (`D-05`) | ✔ if cleared | |
| Pay for several recurring occurrences in one checkout | | ✔ | |
| Driver rewards: `CASH_REWARD`, `COMMISSION_FREE_JOURNEY` | ✔ | | |
| Directional pricing rules and directional use of existing reward/campaign types | ✔ basic | | |
| Passenger campaigns: cashback, wallet credit, referral, group discount | Cashback + referral | Wallet credit + group discount | Loyalty tiers |
| Passenger credit | Data model only, disabled | | Only after approval (`D-07`) |
| Live tracking, push + SMS fallback, boarding PIN/QR (offline-capable) | ✔ | | |
| Ratings, support cases, SOS, trip sharing link | ✔ | | |
| Admin console (operations, verification, finance, support) | ✔ | | |
| Directional demand/supply analytics | ✔ basic | Enhanced imbalance forecasts | |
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
- Enable **Schedule Mode** and **Instant Mode** independently, configure each mode, and explicitly opt in or out of ride-request notifications. **[AGREED]**
- Publish scheduled, recurring and immediate journeys; operate instant availability with live location; respond to compatible passenger requests and journey opportunities.
- Choose the route-selection strategy permitted for the journey: select a registered route in advance or let the first accepted compatible request establish the route.
- Select multiple initial collection points and additional pickup/drop-off locations from eligible platform-defined locations, within route and stopping rules.
- Configure maximum pickup distance and maximum route detour within platform limits; fares remain controlled by the platform pricing engine, with any driver adjustment limited to an admin-configured band.
- Accept or reject additional passengers joining an existing compatible journey.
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
| Support agent | Cases, disputes, cancellations, account assistance; limited personal data |
| Safety officer | Incidents, SOS response, account restrictions for safety |
| Analyst | Read-only reports with pseudonymised data where possible |

## 7. Core concepts and terminology

Use these terms consistently in code, UI copy and documentation. **Route** is the v2.1 product term for the object called a *corridor* in v2.0; the concepts are the same, but the route is now explicitly a matching template rather than a hard restriction to one pickup point.

| Term | Meaning |
|---|---|
| Community | A condominium site or other approved residential area used for local discovery and operations. |
| Place | Any named location: pickup hub, landmark, destination or stop. Has Amharic and English names, aliases and a map point. |
| Pickup hub | A place approved for boarding, such as a condominium gate, block entrance, parking area or nearby landmark. |
| Pickup zone | An optional operations-defined grouping of nearby pickup hubs used for demand aggregation and driver instructions. A zone never replaces the passenger's actual boarding place. |
| Registered route | A platform-managed directional route template with one or more versions and an ordered list of route locations. It is a matching reference, not a promise that every stop is served. |
| Route location | An ordered location on a route version, with permission to act as pickup only, drop-off only, or both. |
| Route direction | The directional classification of a route for matching and analytics (`OUTBOUND`, `RETURN` or `OTHER`). Outbound and return inventory, demand and fares are independent. |
| Ride / journey | One driver-operated vehicle journey instance. “Ride” remains the shorter UI and API term; “journey” is used where the business meaning matters. |
| Operating mode | The driver's mode for a journey: `SCHEDULE` or `INSTANT`. The modes are independently enabled and configured. |
| Route-selection strategy | `DRIVER_SELECTED` (the driver chooses a registered route before accepting requests) or `FIRST_ACCEPTED_REQUEST` (the first compatible accepted request establishes the route). |
| Route-selection status | The lifecycle of the journey's intended route: `UNDECIDED`, `SELECTED`, `LOCKED`, `ACTIVE`, `COMPLETED` or `RELEASED`. |
| Initial collection point | A platform-defined place where a Schedule Mode driver is willing to collect passengers at the start of a journey. A driver may select several. |
| Driver-enabled service location | A pickup or drop-off location the driver agrees to serve on a journey, in addition to any route-template defaults. |
| Actual route | The route followed during operation, derived from the locked intended route and the recorded location trail. It is stored separately from passenger pickup/drop-off details. |
| Recurring schedule | A driver's template that generates separate ride instances for selected days. A schedule is never bookable itself. **[AGREED]** |
| Recurring seat booking | A passenger's standing reservation on a recurring schedule that generates a separate booking for each ride instance. |
| Booking | A passenger's reservation of one or more seats on one ride instance. |
| Scheduled booking | A booking made against a published Schedule Mode journey before departure. |
| Joining passenger | A passenger whose compatible instant request or booking joins an already published or in-progress journey. Recorded distinctly from scheduled bookings. |
| Search criteria | The shared journey criteria (origin, destination, time window, seats, vehicle preference, maximum fare, walking distance, payment preference) used by all discovery paths. |
| Ride request | A passenger's expressed demand for a journey that is not yet covered by a booking. Has a mode: `INSTANT` (short expiry) or `SCHEDULED` (longer expiry). |
| Ride offer | A driver's concrete response to a ride request: an existing journey or a fully specified proposed journey, with a fare and expiry. Passenger confirmation is required. |
| Journey opportunity | A platform-generated proposed journey created by grouping compatible ride requests. It is shown to suitable drivers and does not book or charge passengers until a driver accepts and each passenger confirms. |
| Candidate | Any item shown in search results. A candidate is never a booking. |
| Discovery filter | A computed view of rides (Newly published, Scheduled, Departing soon, On the way, Available seats). Never a separate entity or lifecycle state. **[AGREED]** |
| Maximum pickup distance | The maximum road distance or driving time a driver is willing to travel from the current position or planned route to collect a passenger. |
| Maximum route detour | The maximum additional road distance or driving time accepting a passenger may add to the existing journey. |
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
  - Use small payloads, cache reference data (communities, hubs, routes) and work in a read-only degraded mode.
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

## 10. Ride discovery, driver operating modes and matching

### 10.1 Hybrid discovery and fulfilment model [AGREED]

The product uses a **hybrid shared-ride marketplace** with three complementary passenger paths that share one set of search criteria and the same booking, pricing, seat-inventory, payment, safety and cancellation rules:

1. **Browse rides** — compare published journeys and choose one.
2. **Find me a ride** — Condo Ride ranks the best published journeys and, where enabled, asks compatible available drivers to respond. The passenger reviews and confirms one option.
3. **Request a ride** — when nothing suitable exists, the passenger posts a request; eligible drivers respond with concrete offers, or the platform groups compatible demand into a journey opportunity. The passenger accepts or declines.

The passenger can switch between paths without re-entering criteria.

**No silent assignment [AGREED].** Matching may search, rank, group and recommend automatically, but it never assigns a driver, creates a confirmed booking or charges the passenger without the passenger's explicit acceptance of a concrete proposal. Demand aggregation is not an exception: grouping requests never books or charges the grouped passengers. An auto-book preference is out of MVP scope; if added later it requires separate informed opt-in with maximum fare, time window, payment method and cancellation terms.

**One demand mechanism [AGREED].** The driver-backed proposals of Find me a ride, the driver responses of Request a ride and the passenger confirmations generated from a journey opportunity all use the same ride-request/ride-offer lifecycle. This keeps one demand model, one offer expiry model, one acceptance flow and one revalidation path.

### 10.2 Two independent driver operating modes

Drivers can enable or disable **Schedule Mode** and **Instant Mode** independently. A driver may use either mode or both. Enabling a mode is not a commitment to a passenger: every concrete request, opportunity or additional passenger still requires the applicable driver confirmation rules in this section.

| Configuration | Schedule Mode | Instant Mode |
|---|---|---|
| Activation | Driver publishes one journey or a recurring schedule | Driver toggles available and shares live location |
| Initial collection | **One or more** eligible platform-defined collection locations | Not required in advance; current driver location is used |
| Time | Future or immediate departure date/time | Configurable matching window; no fixed departure time is required before the first passenger |
| Vehicle and seats | Required | Required |
| Route selection | `DRIVER_SELECTED` or `FIRST_ACCEPTED_REQUEST` | `DRIVER_SELECTED` or `FIRST_ACCEPTED_REQUEST` |
| Additional service locations | Driver-enabled pickup and drop-off locations | Driver-enabled pickup/drop-off preferences, service area or route/direction |
| Distance limits | Maximum pickup distance and maximum route detour | Maximum pickup distance and maximum route detour |
| Departure policy | Guaranteed or conditional departure | Not applicable before matching; pickup ETA is shown after acceptance |
| Live location | Required from the configured pre-departure point and during operation | Required while available and during operation |

**Journey-conflict rules.** A driver cannot operate two journeys at once or accept commitments that overlap in time or exceed the approved vehicle capacity. When both modes are enabled, the platform compares existing confirmed bookings, pending offers, estimated completion time and a configurable preparation buffer. It must not propose an instant request that cannot reasonably be completed before a scheduled commitment, and it must not allow a scheduled publication that conflicts with an active instant journey. The driver may end instant availability or cancel a schedule only under the applicable cancellation policy.

### 10.3 Route-selection strategies

Both modes support two route-selection strategies.

**Option A — driver selects the route (`DRIVER_SELECTED`)**

- The driver selects a registered route or, in Instant Mode, a registered route/intended direction before receiving requests.
- The platform proposes only passenger requests compatible with that route and direction.
- The route template does not limit the journey to one fixed pickup point. Passengers may use compatible route locations and driver-enabled locations, subject to pickup/drop-off permissions, seat inventory and detour limits.
- Before the first passenger commitment, the driver may change the selected route. Once a pending or confirmed passenger commitment exists, the route is locked and cannot be changed in a way that disadvantages that passenger.

**Option B — first accepted request determines the route (`FIRST_ACCEPTED_REQUEST`)**

- The driver publishes the Schedule Mode journey with collection locations and departure details, or enables Instant Mode with live location, **without selecting a destination route**.
- The platform finds compatible passenger requests originating from the driver's enabled collection locations (Schedule Mode) or within the driver's configured pickup distance of the live location (Instant Mode).
- The driver reviews a concrete proposed journey before accepting it: passenger pickup, destination, proposed registered route and direction, distance and estimated time to pickup, estimated duration, required seats, expected passenger revenue, platform commission, expected net driver earnings and relevant detour information.
- When the driver accepts the first request, the system establishes the intended route and creates a **contingent route lock**. Subsequent requests must be compatible with that route; the platform must not propose unrelated requests travelling in another direction.
- The passenger must still confirm the concrete offer before a booking is created or payment is taken. If the passenger does not confirm, the booking fails or the offer expires, and no other active passenger commitment depends on the route, the lock is released:
  - `FIRST_ACCEPTED_REQUEST` returns to `UNDECIDED` and a new first request may establish a different route;
  - `DRIVER_SELECTED` returns to `SELECTED` with the driver's original route retained.
- Once at least one booking is confirmed, the route lock remains while that commitment or any later compatible commitment exists.

### 10.4 Route-selection status

Each journey records its operating mode, route-selection strategy and route-selection status.

| Status | Meaning |
|---|---|
| `UNDECIDED` | No route has been established. Valid initial state only for `FIRST_ACCEPTED_REQUEST`. |
| `SELECTED` | The driver selected a route but no passenger commitment has locked it. |
| `LOCKED` | A route is fixed for matching because a driver accepted a first request or a passenger commitment exists. It may still be contingent on passenger confirmation. |
| `ACTIVE` | The locked route is being operated (ready for departure, en route to pickup, or in progress). |
| `COMPLETED` | The journey completed successfully. |
| `RELEASED` | The route-selection lifecycle ended without completion, or the journey expired/was cancelled before operation. |

The technical design defines the exact transitions. A failed, declined or expired first passenger confirmation must never leave an invalid lock that blocks correct rematching.

### 10.5 Shared search criteria

- Origin and destination: a hub/landmark/place, or a pin.
- Date and time window, with semantics: *leave after*, *arrive by* or *around*.
- Number of seats (1 to the category maximum).
- Vehicle category preference (any / car / minibus).
- Optional maximum fare per seat.
- Acceptable walking distance to a hub (default 500 m, configurable).
- Payment preference (cash / digital / any), so cash-ineligible drivers are filtered appropriately.

### 10.6 Browse rides

Shows published journeys that can serve the passenger's pickup and drop-off in a compatible order, within the time window, with enough seats on every affected route section and an open booking window.

Filters or tabs (computed views, not entities) **[AGREED]**:

- **Newly published** — published in the last N hours (default 12) and still bookable.
- **Scheduled** — future journeys, including tomorrow and later.
- **Departing soon** — departure within the configured window (default 30 minutes).
- **On the way** — journeys in progress or en route that accept joining. This is in the MVP behind a per-route feature flag; it is hidden where operations has not enabled joining.
- **Available seats** — journeys with at least the requested number of free seats on the passenger's whole travel section.

Each result shows: departure or estimated pickup time at the passenger's pickup, pickup and drop-off places with walking distance, route name and direction, vehicle category, colour and partial plate, driver first name, rating and verification badge, free seats for the requested section, fare per seat and total, accepted payment methods, departure guarantee or conditional status if any, and whether the journey is scheduled, departing soon or already operating.

### 10.7 Find me a ride

1. The passenger taps **Find me a ride** with their criteria.
2. The system immediately returns **ranked published journeys** with an explanation of trade-offs: walking distance, pickup time versus the requested window, fare, seats on the relevant sections, route fit and the driver's reliability.
3. If the request is immediate or near-term (default: departure within 60 minutes) and instant matching is enabled for the route or area, the passenger can also **ask available drivers** (default on). This creates an `INSTANT` ride request and notifies a small batch of eligible Instant Mode drivers or compatible Schedule Mode drivers who can still serve it.
4. The screen shows "Asking N nearby compatible drivers…". Driver identities are not shown until a driver makes an offer, and a driver is never shown as confirmed.
5. Offers arrive in real time, each with driver, vehicle, pickup point, estimated pickup-arrival time, proposed route, fare and expiry.
6. The passenger selects a published journey or accepts an offer. Acceptance revalidates everything and enters the standard booking flow.
7. If nothing suitable arrives before expiry (default 5 minutes), the passenger is offered **Request a ride** with the same criteria, or a wider time window.

A driver who is unverified, not opted in, offline, cash-ineligible for a cash passenger, lacking seats on the affected sections, lacking an eligible vehicle, unable to reach the pickup in time or heading in an incompatible direction is never presented or notified. Proximity alone is never sufficient. **[AGREED]**

### 10.8 Request a ride

- Created from the current criteria, optionally adjusted: wider time window, flexible pickup (nearby hubs), maximum fare, and expiry (default: the earlier of 24 hours or the window start minus 30 minutes).
- Visible lifecycle: `OPEN` → `OFFERED` → `ACCEPTED` → `FULFILLED`, or `CANCELLED` / `EXPIRED`. **[AGREED, names refined]**
- Eligible drivers (availability, service area, route compatibility, vehicle, seats, cash eligibility) are notified in batches and can browse compatible open requests in a **request inbox**.
- A driver responds with either an **existing published journey** that serves the request or a **proposed journey** (route, stops, departure or pickup ETA, vehicle, seats, fare calculated within platform rules). A proposed journey is published when the passenger accepts it, so other compatible passengers can then book remaining seats.
- The passenger compares offers and accepts one or declines. Acceptance enters the normal booking flow; it cannot bypass vehicle eligibility, pricing, capacity, payment or safety controls. **[AGREED]**
- Accepting one offer marks the others `SUPERSEDED` and notifies their drivers.
- Drivers are not penalised for not responding unless a separately approved reliability policy applies.
- While a request is open, it is also eligible for deterministic demand aggregation (Section 10.9). Being grouped does not remove it, hide it, book it or charge the passenger.

### 10.9 Demand aggregation and journey opportunities

Demand aggregation is an MVP capability implemented with transparent, configurable rules — not machine learning and not complex dynamic route optimisation.

**Grouping inputs.** The platform may group compatible open requests using:

- Same pickup place, nearby places or the same pickup zone.
- Compatible destinations in route order.
- The same registered route or compatible overlapping route sections and direction.
- Similar departure times or overlapping time windows.
- Required seats and available vehicle capacity.
- A feasible pickup and drop-off sequence.
- Maximum pickup-distance and maximum route-detour constraints.
- Driver operating mode, availability, live location, selected route and journey conflicts.

**MVP grouping boundary.** The initial implementation uses bounded, explainable groups: same route/direction, same or nearby pickup zone, route-compatible destinations and overlapping windows. It does not solve arbitrary multi-stop insertion optimisation. Broader multi-zone clustering is `P2`; dynamic flexible pooling is `P3`.

The platform generates a **journey opportunity** and presents it to suitable drivers. An opportunity shows:

- Number of passengers and required seats.
- Pickup locations and sequence.
- Drop-off locations and sequence.
- Proposed registered route and direction.
- Departure window or instant pickup window.
- Estimated journey duration and road distance.
- Relevant pickup and route detours.
- Total passenger fares.
- Platform commission.
- Expected driver net earnings.
- Departure/occupancy conditions and expiry.

Drivers can accept or reject. Driver suitability uses actual location where available, operating mode, availability, selected route, vehicle capacity, preferences, cash eligibility and pickup-distance limits.

After a driver accepts:

1. The platform creates or attaches the journey and locks its route subject to confirmation.
2. Each included passenger receives a concrete booking proposal showing pickup, destination, departure or pickup time, fare, payment methods and confirmation deadline.
3. Each passenger must explicitly confirm before their seats are committed or payment is taken.
4. If all required passengers confirm, the journey proceeds under the confirmed terms.
5. If some passengers decline or fail to confirm, the platform rechecks seat needs, minimum passenger/revenue conditions, detours and driver economics. It may proceed with the confirmed subset only when the original conditions still permit it; otherwise the driver is shown the revised economics and may confirm or decline without penalty before the deadline.
6. Unconfirmed requests return to `OPEN` if not expired. The route lock is released or recalculated when no confirmed commitment depends on it.

The lifecycle must support request expiry, driver-offer expiry, passenger confirmation deadlines, cancellation and failure recovery. Operations can inspect grouped demand and intervening manually in the admin console.

### 10.10 Schedule Mode journeys

- Drivers publish journeys for a future date/time or an immediate departure within the configurable horizon.
- The driver configures one or more initial passenger collection locations. These must be eligible platform-defined pickup locations; multiple nearby collection points are allowed.
- The driver configures vehicle, seats offered, route-selection strategy, driver-enabled pickup/drop-off locations, maximum pickup distance and route detour (within platform caps), payment methods and departure policy.
- Fare information is calculated by the platform pricing engine. Any driver adjustment is limited to an administrator-configured band that can be set to zero.
- Passengers book in advance until the booking cutoff (default 10 minutes before departure from the passenger's pickup).
- Seat counts by relevant journey section are visible to the driver; passengers see remaining seats for their requested section.
- Reminders: passenger at T-12h (evening before for morning rides) and T-30 min; driver at T-60 min with the manifest.

### 10.11 Instant Mode journeys

- Instant Mode starts only when an approved driver enables live location sharing and selects an approved vehicle.
- The driver need not configure initial collection locations in advance.
- The driver may select a route/direction (`DRIVER_SELECTED`) or remain route-undecided (`FIRST_ACCEPTED_REQUEST`).
- The matching window (for example 5 minutes) is distinct from the estimated pickup-arrival time shown after a match (for example 8 minutes). UI copy must never conflate “matching you with a driver” with “the driver will arrive”.
- The platform uses road-network distance/time where available and the driver's configured maximum pickup distance; straight-line distance is only a coarse prefilter or a clearly labelled degraded-mode fallback.
- Instant availability expires when the driver goes offline, the matching window ends without a commitment, the vehicle or documents become invalid, or a conflicting scheduled commitment becomes active.

### 10.12 Passengers joining existing scheduled journeys

A Schedule Mode driver must be able to receive compatible instant passenger requests before departure and while operating the journey, provided seats remain available.

The matching engine must verify that:

1. The pickup is still ahead of the vehicle or can still be reached before the relevant departure cutoff.
2. The passenger destination is compatible with the remaining route and direction.
3. Pickup and drop-off are permitted at the route locations and enabled by the driver.
4. Enough seats are available on every affected route section, accounting for passengers who board and alight at different points.
5. Additional pickup and drop-off distance/time remain within both the driver's pickup-distance and route-detour limits.
6. Existing passengers' pickup, drop-off and arrival commitments are not disrupted.
7. The driver has no conflicting booking or availability state.

The driver must be able to accept or reject each additional request. In the MVP, if serving the request would materially delay or alter an existing passenger's committed journey, the request is not offered; passenger-consent workflows for material changes are `P2`. Joining passengers are recorded distinctly from scheduled bookings so operations and analytics can measure the feature.

### 10.13 Route compatibility and distance restrictions

Route compatibility is a hard matching requirement. The platform must never propose a request incompatible with the driver's selected or established route.

The matching engine evaluates, in order:

1. Route and travel-direction compatibility.
2. Driver-to-passenger pickup distance and driving time.
3. Whether the pickup is still reachable.
4. Passenger destination compatibility with the remaining route.
5. Road-network distance and estimated travel time.
6. Additional pickup and drop-off detours.
7. Available seats on every affected journey section.
8. Departure time and the passenger's waiting window.
9. Driver availability, journey conflicts and existing bookings.

Two independent limits apply:

- **Maximum pickup distance/time** — how far the driver is willing to travel from the current location or planned route to collect the passenger.
- **Maximum route detour distance/time** — how much additional travel accepting the passenger may add to the existing journey.

Both have administrator-defined platform maximums and defaults. Drivers may choose stricter values within those caps; driver values cannot exceed the platform cap. Operations can configure values by mode, route, vehicle category, community or driver with audit.

**Pickup-location consent.** Passengers must never be silently moved to a different pickup location. The platform may offer alternative nearby pickup locations with the walking distance and time clearly displayed, but the passenger must explicitly choose the alternative before it becomes the booking pickup.

### 10.14 Outbound and return journeys

Outbound and return journeys are independent objects even when created together. Each has its own route and direction, departure date/time, passenger requests and bookings, seat inventory by section, fare calculation, driver availability, minimum passenger count or minimum journey revenue conditions, cancellation and completion status.

Drivers can publish a return journey alongside an outbound journey and optionally link the two as a recurring commute pattern. The link is for convenience, analytics and driver planning only:

- It does not merge seat inventory or bookings.
- It does not require the driver to complete a return booking before departing on an independently confirmed outbound journey.
- It does not guarantee return demand.

The platform aggregates reverse-direction demand and presents suitable return-journey opportunities to drivers. Product copy must describe these as matching opportunities, never as promised passengers.

### 10.15 Registered-route and flexible-route models

- **Registered routes (MVP):** platform-managed directional templates with ordered route locations and pickup/drop-off permissions. They are the launch model and the matching reference.
- **Bounded flexibility (MVP):** a passenger may request a pin or nearby place. The platform may offer a platform-defined alternative or serve the exact point where operations enables it, but only after route, road-network, pickup-distance, detour and seat checks pass and the passenger confirms the boarding location.
- **Flexible pooling (P3):** arbitrary pickup/drop-off insertion and dynamic resequencing. The data model (points, route geometry, offsets and per-booking allocations) must not prevent it, but it is not built in the MVP.

### 10.16 Saved routes and alerts (`MVP` basic, `P2` advanced)

Passengers save a route and time window (for example Ayat → Bole, weekdays 7:00–8:00). MVP sends a push notification when a matching journey is published. Users control and can disable alerts.

## 11. Recurring commuting

Recurring commuting is the core differentiator and is first-class from the MVP.

### 11.1 Recurring ride schedules (driver) — MVP [AGREED]

- A driver defines a registered route, vehicle, days of week, departure time, seats, payment methods and booking cutoff, with a start date and an optional end date.
- MVP recurring schedules use `DRIVER_SELECTED` routes. Generating recurring route-undecided instances under `FIRST_ACCEPTED_REQUEST` is deferred to `P2` (`D-33`) because it complicates passenger subscriptions and route-lock lifecycle.
- The system generates independent ride instances up to the horizon (default 14 days). Each instance can be booked, edited, cancelled or completed independently.
- Paired outbound/return schedules are supported as **two independent schedules created together and optionally linked**. Each direction has separate demand, bookings, seat inventory, pricing, cancellation and completion. The link never forces one direction to operate because the other operates.
- Editing a schedule affects only future, ungenerated or unbooked instances; booked instances require explicit per-instance changes with passenger notification and consent where material.

### 11.2 Recurring seat bookings (passenger) — MVP [RECOMMENDATION]

This is the MVP form of commute groups and delivers the core commuter value without a separate group object.

- A passenger subscribes to a recurring schedule for selected days with seats, pickup and drop-off.
- The system creates an individual booking for each generated instance (subject to segment seat availability), so each day has its own booking, payment, attendance and cancellation record. **[AGREED]**
- The passenger can skip a single day without cancelling the subscription. **[AGREED]**
- Payment: cash per day, or digital per day (one checkout per occurrence) in MVP. Paying for a week of occurrences in one checkout is `P2` (`D-12`).
- A recurring booking pauses automatically after a configurable number of consecutive no-shows (default 2), with notification.
- If the driver cancels an instance, the passenger is notified and offered alternatives (Find me a ride pre-filled).

### 11.3 Commute groups — P2

Groups linked to a community, route, direction and departure window, with operating days, member invitations, approved replacement drivers, vacancy filling and per-instance reminders. The group is a coordination object; each journey is still a separate ride instance with separate bookings, payments and attendance. **[AGREED]**

## 12. Communities, hubs, places and pickup zones

Each community has: names (AM/EN), description, sub-city/woreda, boundary and centroid, service status (`PLANNED`, `PILOT`, `ACTIVE`, `PAUSED`), approved pickup hubs and drop-off points, gates, blocks and landmarks, supported routes and popular destinations, launch campaigns, and assigned operations staff.

**Hub compliance.** A hub is approved only after operations confirm it is a lawful, safe stopping place: not a bus terminal, not a main-road stop where ride-hailing stopping is prohibited, with space to wait off the carriageway (REG-04). Each hub records its approval date and approver, and is re-checked when city rules change.

**Pickup zones.** Operations may group nearby hubs into pickup zones for demand aggregation, driver instructions and analytics. Zone membership is approximate operational metadata only. The actual passenger boarding place remains a specific place or passenger-confirmed point and is stored on the booking.

Membership verification is configurable per community: open, invitation code, admin approval, or residency evidence. Membership is never exposed publicly. **MVP default:** open browsing for everyone; community membership is used for alerts, campaigns and ranking, not as a gate (`D-18`).

## 13. Booking and seat management

### 13.1 Booking rules

A passenger can book seats on a journey if:

- The journey is bookable: published before cutoff, available for instant matching, or already operating with joining enabled.
- The pickup and drop-off are compatible with the selected/locked route and direction, and pickup precedes drop-off.
- Pickup and drop-off permissions allow the use, and the driver has enabled the locations or accepted the passenger-confirmed point.
- Enough seats are free on **every route section** between pickup and drop-off. Seat inventory is segment-aware from the MVP; a passenger's seat becomes reusable after their drop-off section.
- Additional pickup and drop-off detours are within the platform and driver limits.
- The passenger is not restricted (account, safety, unpaid obligations, or a cash restriction after repeated cash no-shows).
- The payment method is allowed by the journey **and** the driver is cash-eligible if cash is chosen.
- The passenger has no other active booking whose time overlaps (configurable).

Bookings on ordinary published journeys are **instant-confirm** by default: publishing a journey is the driver's acceptance of bookings within its terms. Optional per-ride driver approval exists (default off, `D-19`). **Joining an already operating or imminently departing journey always requires driver accept/reject confirmation**, because the driver must confirm that the pickup remains reachable and existing commitments are not disrupted.

The system distinguishes at least three participation types:

- `SCHEDULED` — booked against a Schedule Mode journey before departure.
- `INSTANT` — booked through Instant Mode matching.
- `JOINING_EXISTING` — a compatible passenger joining an already published or operating journey.

### 13.2 Seat holds, driver confirmation and payment timing

- Segment seat reservation is atomic and concurrency-safe. A multi-seat booking either reserves all required sections or fails without partial allocation.
- Standard digital/wallet booking: choosing the payment method creates a **seat hold** (default 10 minutes) while the passenger completes payment. The booking is confirmed only after backend payment verification.
- Standard cash booking: confirms immediately (no payment hold), subject to driver cash eligibility under lock.
- Driver-confirmed joining or approval-required booking:
  1. The request/booking enters `PENDING_DRIVER_APPROVAL` with seats temporarily reserved and a driver response deadline.
  2. No payment is taken before driver acceptance.
  3. If the driver accepts, cash confirms immediately; digital/wallet moves to `HELD` for the normal payment window.
  4. If the driver rejects or the deadline expires, seats are released exactly once and the passenger is notified with alternatives.
- Gateway mobile-money payments are treated as **immediate capture**, not authorise-then-capture, unless a provider confirms support for holds (`D-08`). Fares are collected at booking and refunded according to policy.
- **Late payment confirmation:** if payment succeeds after the hold expired, the system confirms the booking if seats remain on all sections; otherwise it refunds automatically (to the original method, or as wallet credit where enabled and accepted) and notifies the passenger.
- Wallet payment (where enabled) reserves the amount at confirmation and captures it at completion.

### 13.3 Pickup-location agreement

A booking stores the passenger's requested origin and the final boarding location separately. If the platform proposes a nearby alternative pickup place, it must show the walking distance/time and require explicit passenger acceptance. The confirmed booking must always identify the actual boarding place or point. Silence, grouping or driver acceptance never constitutes passenger consent to a moved pickup.

### 13.4 Group booking

One booking may reserve several seats atomically across all affected sections. The booking records the booker and the number of travellers; traveller names are optional in MVP (required when booking for another person in `P2`).

### 13.5 Booking for another person — P2

The booker provides the traveller's name and phone; the traveller receives the pickup, driver and boarding details by SMS. The booker is never shown as the traveller.

### 13.6 Waitlist — P2

When a journey section is full and the driver allows a waitlist: offer a freed seat to the next eligible passenger with an acceptance window (default 5 minutes), confirm only after acceptance and payment/cash confirmation, then move down the list on expiry. A seat is never offered to two passengers at once. **[AGREED]**

### 13.7 Boarding verification

- Each confirmed booking has a **4-digit boarding PIN** and a **QR code**. The driver scans or enters it, or (fallback) checks the passenger's name and booking from the manifest.
- Verification works **offline**: the driver app downloads the manifest before departure, and codes can be validated locally; results sync later.
- Boarding is recorded per booking (all seats on the booking board together in MVP).
- Drop-off completion is recorded per booking so the seat is no longer counted on later sections and analytics can measure segment occupancy.

### 13.8 Departure guarantees, conditional departures and cancellations [OPEN D-10 for values]

For Schedule Mode, the driver and platform distinguish:

- **Guaranteed departure** — the driver commits to depart at the confirmed time regardless of whether all seats are occupied. A driver must not cancel a confirmed guaranteed journey merely because they expected more passengers. Cancellation is treated as driver fault except for documented safety, vehicle breakdown or another approved reason, with reliability consequences and passenger refunds.
- **Conditional departure** — operation depends on a configured minimum passenger count or minimum journey revenue. The condition and decision deadline are shown before booking. If the minimum is not reached by the deadline, the system notifies passengers then (not at departure), and the journey becomes `NOT_OPERATED` unless the driver explicitly chooses to operate anyway. Refunds and alternative-booking offers follow the configured policy. Because digital payment is captured at booking, an unmet condition triggers full refunds (or explicit acceptance of an alternative). Cash bookings create no commission liability when the journey is not operated.

For Instant Mode, the configurable **matching window** is separate from the estimated driver pickup-arrival time. The passenger is told when matching expires and, only after a concrete acceptance, when the driver is expected to arrive.

The cancellation policy framework remains configurable by journey type and category and is shown before booking:

| Event | Default starting rule |
|---|---|
| Passenger cancels ≥ 60 min before departure (scheduled) | Free; full refund |
| Passenger cancels < 60 min before departure | Cancellation fee up to a configured % of the fare, digital payments only |
| Passenger cancels an instant booking within 2 min of booking | Free |
| Passenger no-show (driver waited the configured grace period at the pickup, default 3 min car / 5 min minibus) | Digital: fare not refunded (driver paid per policy). Cash: no fee collected; counts towards a reliability restriction |
| Repeated cash no-shows (default 2 within 30 days) | Passenger must pay digitally for future bookings for a configured period |
| Driver cancels or no-shows | Full refund; passenger offered alternatives; driver reliability penalty; repeated events lead to review |
| Ride not operated because a disclosed minimum condition was not reached by the deadline | Full refund; passengers notified at the deadline (not at departure) |

Cash passengers cannot be charged a fee in practice, so reliability restrictions replace fees. The consumer terms must describe fees clearly (see the regulatory review).

## 14. Fares and pricing

### 14.1 Platform-controlled pricing principles

- The platform pricing engine controls fare calculation in the initial release. Drivers do **not** set arbitrary passenger prices, and the MVP does not include open bidding.
- Fares are fixed and shown before booking, per seat and in total, in ETB, **including all taxes and fees** (consumer law, REG-16). **[AGREED]**
- Every completed paid booking produces an immediate electronic receipt in Amharic and English, designed to become a compliant tax invoice when required (REG-15).
- Fares are rounded to the configured rounding step (default 1 ETB).
- For shared journeys, each passenger is charged for their own pickup-to-drop-off travel section, not for the vehicle's whole journey.
- The fare quote, pricing-rule versions, commission rule version and any discounts are **snapshotted on the booking**; later configuration changes never change a confirmed booking. **[AGREED]**
- Commission is configurable by category, route, direction, campaign or driver programme. **[AGREED]**
- Drivers retain the right to accept or reject a proposed journey or opportunity after seeing the economics. Rejection is not a pricing negotiation.

### 14.2 Pricing-engine inputs and fare models

The pricing engine considers:

- Passenger pickup and drop-off locations or route offsets.
- Route distance and estimated journey duration for the passenger's section.
- Registered route, direction and time period.
- Vehicle category.
- Journey type (`SCHEDULE` or `INSTANT`).
- Relevant pricing rules, including minimum and maximum fares.
- Approved promotions and discounts.
- Road-network distance/time where available, with route-table fallback when routing is degraded.

Fare models:

- **MVP:** admin-controlled **route fare tables** — a per-seat price for each pickup/drop-off location pair (or zone pair) and vehicle category. Larger vehicles may have a lower per-seat fare. **[AGREED]**
- **Distance-based fallback:** base + per km + per minute with minimum and maximum, per category and journey type. Used for passenger-confirmed pins or off-table pairs.
- **Bounded driver adjustment:** drivers may adjust the reference fare only within a configurable band (default ±15% unless `D-34` sets it lower), and the platform can set the band to zero for strict fixed pricing. This is not open bidding because the platform calculates the reference fare, bounds and final quote. **[AGREED, constrained by platform control]**
- **Fuel-price review:** Ethiopian fuel prices change periodically. The fare-table workflow supports a quick, approved, versioned re-pricing (for example applying a percentage change across a category), effective from a date, without affecting existing bookings.
- **Campaign adjustments and group discounts** are applied on top of the reference fare and shown in the quote.

### 14.3 Directional pricing and incentives

The pricing architecture supports configurable rules by route, direction and time period. For example, operations may discount return-direction passenger fares during hours when return demand is weak, or run a driver campaign for completing eligible return journeys.

Rules:

- Directional variation must be transparent in the passenger quote and subject to administrator-defined minimum/maximum fares and approval.
- Directional campaigns use only the existing driver reward types `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`. No additional driver reward type may be introduced without explicit approval. **[AGREED]**
- Passenger promotions remain campaign-funded promotional value; they never become withdrawable cash.
- The finance/admin dashboard reports promotion and reward expenditure against commission revenue, gateway costs and contribution margin by route, direction and period.

### 14.4 Commission base [RECOMMENDATION, OPEN D-09]

- Commission is computed on the **fare agreed with the driver** (the fare before platform-funded promotions).
- **Platform-funded** discounts and promotional credits (cashback redemption, wallet credit, platform group discounts) do **not** reduce the driver's earnings or the commission base; the platform bears them.
- **Driver-funded** discounts (a driver choosing a lower fare inside the permitted band) reduce the fare and therefore the commission base.
- Each campaign records `funded_by = PLATFORM | DRIVER`.

### 14.5 Departure and occupancy conditions

Configurable per route/category/ride; never universal. **[AGREED]** A conditional departure may use minimum passenger count or minimum journey revenue. When used, the passenger sees the condition and decision deadline before booking. If the minimum is not met by the deadline, the driver may choose to operate anyway or the ride becomes `NOT_OPERATED`, with refunds and alternatives. Guaranteed departures do not use these conditions.

### 14.6 Driver earnings transparency

Before publishing a journey, accepting a request or accepting a demand-aggregation opportunity, the driver sees:

- Total proposed passenger revenue.
- Platform commission and applicable taxes/fees where confirmed.
- Expected net driver earnings.
- Any applicable reward or commission-free-journey effect.
- Relevant detour, distance and duration assumptions.

Estimates are clearly labelled and never guarantee occupancy or future demand. **[AGREED]**

### 14.7 Detour controls [AGREED]

Configurable maximum added time (illustrative 10 min), road distance (3 km), extra stops (3), allowed zones, driver confirmation and existing-passenger protection. Maximum pickup distance and maximum route detour are independent settings. In the MVP, material disruption to an existing passenger blocks the match; consent-based material-change handling is `P2`.

### 14.8 Tax display [OPEN D-14]

The VAT rate is 15% **[VERIFIED — primary]**. Whether VAT applies only to Condo Ride's commission (the earlier treatment) or to the **full passenger fare** (reported under VAT Regulation 570/2025 and a 2026 Ministry of Revenues position, both unconfirmed) is a **pre-pilot gate** (REG-13). The pricing engine supports both regimes, disabled until configured. The business must model fares under both before launch: full-fare VAT would raise prices or cut driver income, and would add VAT on cash fares to the driver's cash liability.

## 15. Driver experience

### 15.1 Onboarding

Application → document upload (camera capture, compressed) → review by a verification officer (approve / request changes / reject, with reasons) → vehicle approval with verified passenger capacity → short in-app orientation (safety, cash rules, commission, boarding, mode conflict rules) → approved. Document expiry reminders at 30, 14 and 3 days.

### 15.2 Mode availability and conflict management

- The driver enables Schedule Mode and Instant Mode independently. Each mode has its own default vehicle, route-selection preference, service locations/areas, notification preference, maximum pickup distance and maximum route detour.
- Drivers set recurring or one-off availability windows separately by mode (days, times, service area or intended route/direction, vehicle) and use a live **Available / Offline** toggle for Instant Mode. Live location sharing is explicit and visible while enabled.
- The driver may use both modes, but the backend applies journey-conflict rules using confirmed bookings, pending offers, estimated completion time and a configurable preparation buffer.
- Availability is not a promise: the driver confirms every concrete instant request, joining request or demand-aggregation opportunity. **[AGREED]**

### 15.3 Publishing or starting a journey

**Schedule Mode:**

1. Select one or more eligible initial collection locations.
2. Select departure date/time or “leaving in N minutes”.
3. Select vehicle and seats offered (≤ approved capacity).
4. Choose `DRIVER_SELECTED` route or `FIRST_ACCEPTED_REQUEST`.
5. Enable additional pickup/drop-off locations the driver is willing to serve.
6. Review platform-calculated fares, payment methods, departure policy, booking cutoff, minimum passenger/revenue condition if any, and distance/detour limits.
7. Optionally create a linked but independent return journey or recurring schedule.

**Instant Mode:**

1. Select vehicle and seats available.
2. Enable live location sharing and the matching window.
3. Choose `DRIVER_SELECTED` route/direction or `FIRST_ACCEPTED_REQUEST`.
4. Configure maximum pickup distance and route detour within platform caps.
5. Review compatible requests or demand opportunities.

### 15.4 Reviewing and accepting demand

Before accepting a request or journey opportunity, the driver sees passenger pickup(s), destination(s), pickup sequence, distance and ETA to pickup, proposed route and direction, estimated journey duration, required seats, existing commitments, detour impact, total passenger revenue, commission and expected net earnings. The driver can accept or reject. Acceptance of the first request under `FIRST_ACCEPTED_REQUEST` establishes the route lock subject to passenger confirmation.

For joining passengers, the driver sees the effect on existing passengers and must explicitly accept or reject. The system does not offer requests that violate route compatibility, seat-section capacity or configured detour limits.

### 15.5 Running a ride

Manifest (offline-capable) → “Ready to depart” or start pickup navigation → boarding verification per booking → mark no-shows after the grace period → start/continue ride → live location shared with booked passengers and trusted-contact links → ordered drop-offs → confirm cash collected per cash booking → complete ride. The completion screen shows the commission, any commission-free reward applied, and the updated liability and cash eligibility.

### 15.6 Earnings forecast

Before publishing or accepting an offer/opportunity, show estimated earnings from confirmed bookings and the seats included in the proposal at the current fare, minus commission and plus applicable rewards. Clearly label estimates; never guarantee occupancy or return demand. **[AGREED]**

### 15.7 Driver dashboard and wallet [AGREED]

Shown separately, never as one ambiguous balance:

- **Earnings balance** — money Condo Ride owes the driver (digital fares net of commission and liability deductions, plus cash rewards), with the next payout date.
- **Prepaid balance** — the driver's deposits available to settle commission.
- **Commission owed** — outstanding cash-ride commission, with a list of the rides it came from.
- **Cash-ride eligibility** — eligible or restricted, with progress against both thresholds (for example "6 of 10 unsettled cash rides; 640 of 1,000 ETB") and warnings at 80%.
- Settlement actions (pay now, top up the prepaid balance), payout history, reward progress, upcoming outbound/return journeys, verification status and active mode state.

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

Configurable per programme: name, type, threshold (for example completed eligible rides, occupied seats, on-time rides), period (weekly, monthly, rolling N days, campaign), award amount or journey count, eligible drivers/categories/routes/communities/time windows, minimum occupancy and reliability conditions, dates, budget cap, award expiry, and stacking.

Only legitimate completed journeys with at least one paid or cash-collected booking count. Cancelled, refunded, fraudulent, self-booked or disqualified journeys never count. Awards are issued exactly once even when events are retried. Other incentives (peak hour, occupancy, reliability, referral, route launch) must be expressed as one of these two outcomes. **[AGREED]**

## 19. Passenger incentives

Mechanisms, each with eligibility, routes, communities, categories, dates, minimum paid fare, per-user caps, budget, expiry, stacking, reversal handling and `funded_by`:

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

1. **Dashboard** — live journeys by mode and state, today's bookings, unmet requests, open journey opportunities, outstanding liabilities, directional demand imbalance and alerts.
2. **Communities, places and zones** — communities, hubs, landmarks, aliases (AM/EN), boarding instructions, pickup zones and hub compliance.
3. **Routes and pricing** — registered routes, directional metadata, reverse-route links, versions, ordered route locations, pickup/drop-off permissions, fare tables, directional pricing rules, commission rules and policies.
4. **Drivers and vehicles** — onboarding queue, document review, capacity approval, mode configuration oversight, suspensions and performance.
5. **Passengers** — accounts, restrictions, support history (credit eligibility visible but inert).
6. **Ride monitoring** — map and list by operating mode, route-selection status and lifecycle state; manual intervention (cancel, reassign passengers to another ride with consent, complete on behalf of a driver with evidence) with audit.
7. **Bookings** — status, participation type, segment seat inventory, boarding/drop-off state, cancellations, no-shows and cash disputes.
8. **Demand and opportunities** — open requests, unmet searches by route/direction/time, grouped request clusters, journey opportunities, driver dispatch responses, passenger confirmation status and manual driver recruitment.
9. **Payments and wallets** — payment intents, provider events, refunds, wallet ledgers.
10. **Driver finance** — liabilities by ride and age, prepaid balances, settlements, payouts, cash-eligibility status and overrides.
11. **Reconciliation** — provider settlement imports, exceptions, resolution workflow.
12. **Rewards and campaigns** — programmes, budgets, progress, awards, waivers, reversals, directional campaigns and expenditure against contribution margin.
13. **Support and safety** — cases, incidents, SOS events, escalation.
14. **Analytics** — directional demand, supply, occupancy, repeat usage, driver supply, revenue, incentive cost and unmatched demand.
15. **Configuration** — feature flags, platform limits, driver-adjustable limit caps, matching weights, detour policies, departure policies, providers and notification templates.
16. **Regulatory reporting** — exports and read-only access for the Transport Bureau and Ministry data-sharing obligations (trips, vehicles, drivers, GPS trails, REG-01/REG-02); driver earnings exports for tax authorities when lawfully requested; data-protection request log (access, erasure) and breach register (REG-08).

Manual financial changes require a reason and, above a configured amount, dual approval. Admins can never overwrite a balance; all changes are ledger entries. **[AGREED]**

## 23. Analytics and success measures

**Passenger:** search-to-booking conversion per path (Browse, Find me a ride, Request a ride); time to book; repeat rate (7- and 30-day); rides per active passenger; recurring-booking retention; cancellation and no-show rates; digital payment share; promotion redemption and referral conversion.

**Driver:** approved and active drivers; activation time; completed rides per active driver; average occupied seats per route section and occupancy rate; earnings per ride and per active hour; on-time rate; cancellation rate; offer/opportunity response rate and time; outstanding commission and settlement age; drivers restricted from cash; reward cost per completed ride.

**Marketplace:** completed rides by community, route, direction, time and category; searches with no result; requests created, grouped, offered and fulfilled; minutes to first offer; opportunity acceptance and passenger-confirmation rates; unfilled seats by section; GMV, commission, refunds, gateway fees, incentive cost, contribution margin and liability write-offs.

**Directional demand and supply (MVP):** passenger requests by direction; completed journeys by direction; available seats by direction; average occupancy; unmatched passenger requests; driver availability; average fares; driver earnings; cancelled journeys; and demand imbalance between outbound and return directions. Reports are sliceable by route, community, time period and vehicle category. Operations uses them to identify underserved directions, recruit drivers and design transparent promotions.

Launch targets are set after pilot baselines (`D-22`). Downloads and registrations are never the only measure.

## 24. Delivery phases (summary)

The full plan, dependencies and exit criteria are in the roadmap document.

- **Phase 0 — Validation and readiness (before build completes):** legal opinion on transport licensing, payments/wallet, tax and data protection; merchant onboarding with Chapa and ArifPay; route/demand research in 2–3 condominium sites; driver recruitment; gazetteer of hubs, pickup zones and route locations; support and safety procedures.
- **Phase 1 — MVP pilot:** everything marked MVP in Section 5.1, on 2–3 communities and a small set of registered routes. This includes the two driver modes, both route-selection strategies for single journeys, multiple collection points, segment-aware inventory, deterministic basic demand aggregation, basic reverse-direction matching, directional analytics and strictly constrained joining of existing journeys.
- **Phase 2 — Growth:** waitlist, commute groups, booking for others, recurring first-accepted-request schedules, material-change passenger consent, broader multi-zone aggregation, finer point-level inventory, multi-occurrence checkout, Afaan Oromo, assistant role, wallet credit and group discount, passenger deposited wallet if cleared, routed walking distances and enhanced return-demand optimisation.
- **Phase 3 — Advanced:** flexible pooling, dynamic multi-stop insertion optimisation, commuter passes, corporate accounts, family wallet, loyalty tiers, passenger credit only after approval, new cities.

**Why this MVP cut [RECOMMENDATION]:** the pilot must prove the two-mode marketplace, route-locking behaviour, segment inventory and demand aggregation because these are core to the product's matching economics. It still avoids machine learning and complex dynamic route optimisation: grouping and joining use transparent configurable rules, bounded candidate sets and conservative constraints. Flexible arbitrary-stop pooling, advanced insertion optimisation and material-change negotiation are deferred.

## 25. Acceptance criteria for critical flows

Phase tags show when each criterion must pass.

| ID | Criterion | Phase |
|---|---|---|
| AC-01 | A verified driver publishes a Schedule Mode journey with one or more eligible collection points and an approved vehicle; offered seats cannot exceed approved capacity. | MVP |
| AC-02 | A passenger browses rides and filters by newly published, scheduled, departing soon, on the way (where enabled) and available seats. | MVP |
| AC-03 | A passenger searches for tomorrow morning, compares rides with fare, pickup time, walking distance and remaining seats for their section, and books one or more seats. | MVP |
| AC-04 | Concurrent bookings cannot reserve the same last seat or exceed capacity on any route section; a seat freed by an earlier drop-off can be booked on a later compatible section. | MVP |
| AC-05 | Find me a ride returns ranked, explained published-journey candidates based on route/direction, time, section seats, walking distance and fare — not the nearest vehicle. | MVP |
| AC-06 | Find me a ride notifies only eligible, opted-in, available, route/direction-compatible drivers (and only cash-eligible drivers for cash passengers). | MVP |
| AC-07 | No driver is assigned, no booking confirmed and no payment taken until the passenger explicitly accepts a concrete ride or offer, including demand-aggregation proposals. | MVP |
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
| AC-23 | Admins configure fares, commission, directional pricing rules, policies, cash limits, pickup/detour limits, matching weights and reward rules without deployment; sensitive actions are permissioned and audited. | MVP |
| AC-24 | An expired mandatory document blocks new publishing, instant availability and offers. | MVP |
| AC-25 | Screens never present a candidate, grouped request or offer as confirmed; booking, payment and refund states are clearly distinguished. | MVP |
| AC-26 | Waitlist promotion never double-offers a seat. | P2 |
| AC-27 | Joining an existing journey is offered only when the driver permits it and pickup-ahead, route, direction, detour and segment-seat constraints hold; the driver can accept or reject. | MVP |
| AC-28 | Passenger deposited wallet top-ups, holds, captures and refunds keep deposited and promotional funds distinct. | P2 (gated) |
| AC-29 | Schedule Mode and Instant Mode can be enabled independently; when both are enabled, conflicting journey commitments are not proposed or accepted. | MVP |
| AC-30 | Under `FIRST_ACCEPTED_REQUEST`, driver acceptance establishes the intended route; passenger failure to confirm releases or recalculates the lock when no other commitment depends on it. | MVP |
| AC-31 | After a route is selected or locked, incompatible or opposite-direction requests are never proposed to the driver. | MVP |
| AC-32 | Instant Mode clearly distinguishes the matching window from the estimated driver pickup-arrival time. | MVP |
| AC-33 | Basic demand aggregation groups only compatible requests and shows drivers passenger count, sequence, route, duration, distance, fares, commission, net earnings and detours. | MVP |
| AC-34 | After a driver accepts an opportunity, passengers receive concrete proposals and must confirm before seats or payment are committed; declines/expiry trigger recalculation or release. | MVP |
| AC-35 | Guaranteed and conditional departures are distinguished before booking; conditional failure is decided and communicated by the deadline with refunds. | MVP |
| AC-36 | A passenger is never silently moved to another pickup; alternatives show walking distance/time and require explicit acceptance. | MVP |
| AC-37 | Outbound and return journeys have independent bookings, inventory, pricing, cancellation and completion even when linked. | MVP |
| AC-38 | Directional analytics report demand, completed journeys, seats, occupancy, unmatched requests, availability, fares, earnings, cancellations and outbound/return imbalance. | MVP |
| AC-39 | Drivers cannot set arbitrary fares or bid; any adjustment remains within the configured platform band, and the driver sees net earnings before acceptance. | MVP |
| AC-40 | Matching uses road-network distance/time where available; degraded straight-line estimates are labelled and never override hard compatibility rules. | MVP |

## 26. Assumptions and open decisions

All open decisions (`D-xx`), with options, recommendation, owner and validation evidence, are in the decision register. Key product decisions before the pilot: legal operating model and eligible vehicle types (`D-01`, `D-03`), launch communities and routes (`D-02`), wallet structure (`D-05`), fares and commission (`D-09`), cancellation and no-show values (`D-10`), payout method (`D-13`), tax treatment (`D-14`), matching and distance-limit defaults (`D-29`, `D-31`), demand-aggregation grouping and confirmation thresholds (`D-32`), recurring route-undecided schedules (`D-33`) and the driver fare-adjustment band (`D-34`).

## 27. Definition of a successful MVP

The MVP is ready for a controlled pilot when:

- Passengers reliably discover and book shared rides through Browse, Find me a ride and Request a ride, with no silent assignment or silent pickup relocation.
- Drivers can operate Schedule Mode and Instant Mode independently or together, with enforceable journey-conflict rules.
- Both route-selection strategies work for single journeys, including contingent route locking, passenger confirmation and correct lock release.
- Drivers publish, run and complete rides with approved vehicles, including recurring schedules and recurring seat bookings.
- Segment-based seat inventory stays correct under concurrency and supports passengers boarding and alighting on different sections.
- Basic deterministic demand aggregation produces explainable opportunities, driver acceptance and passenger confirmation without premature booking or charging.
- Compatible passengers can join existing journeys only within route, pickup-ahead, seat, pickup-distance and detour constraints, with driver confirmation.
- Outbound and return journeys are independent even when linked, and directional analytics are available to operations.
- Fare, directional pricing, commission and settlement calculations are reproducible from snapshots; drivers see net earnings before acceptance and cannot set arbitrary prices.
- Chapa and ArifPay payments, refunds and driver payouts work end-to-end in the provider sandbox and in a limited live test.
- Cash liabilities, both thresholds and all three settlement paths work and are enforced server-side.
- Reward issuance is accurate and idempotent, using only `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`.
- Operations can verify drivers, configure routes and locations, monitor rides and opportunities, handle refunds and disputes, analyse directional demand and reconcile daily.
- Offline boarding, SMS fallback and Ethiopian time display work on low-end Android devices.
- Safety, support and incident procedures are staffed and tested.
- Counsel has confirmed the legal conditions for the pilot, and the regulatory gates are recorded.

---

**End of Product Requirements Specification**
