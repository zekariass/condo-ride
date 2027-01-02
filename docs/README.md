# Condo Ride — Design Documentation

**Documentation set version:** 3.0 · **Date:** 2026-12-24 · **Market:** Addis Ababa, Ethiopia (ETB)

## 1. Document map

| # | Document | Purpose | Status |
|---|---|---|---|
| 1 | [CONDO_RIDE_PRODUCT_REQUIREMENTS.md](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) | What the product must do: users, discovery paths, booking, pricing, payments rules, rewards, safety, admin, acceptance criteria | v3.0 (route-based, schedule-first model) |
| 2 | [CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) | How it is built: repository assessment, architecture, modules, state machines, matching, concurrency, real-time, mobile, security, testing, deployment | v3.0 (route-based, schedule-first model) |
| 3 | [CONDO_RIDE_DATABASE_DESIGN.md](CONDO_RIDE_DATABASE_DESIGN.md) | PostgreSQL/PostGIS schema, constraints, indexes, invariants, retention | v3.0 (route-based, schedule-first model) |
| 4 | [CONDO_RIDE_API_SPECIFICATION.md](CONDO_RIDE_API_SPECIFICATION.md) | API conventions, endpoint catalogue, critical request/response contracts, error codes | v3.0 (route-based, schedule-first model) |
| 5 | [CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) | Chapa/ArifPay capabilities, payment flows, ledger and chart of accounts, journal entries, cash-commission controls, wallets, payouts, reconciliation | v3.0 (route-based, schedule-first model) |
| 6 | [CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) | Sourced regulatory findings (transport, data protection, NBE payments, credit, tax, consumer) and market context; questions for counsel | v2.1 (unchanged — regulatory facts are independent of the product model) |
| 7 | [CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md) | Phase 0 validation, MVP milestones, pilot stages, Phase 2/3, decision register (`D-01`…`D-30`), assumption register | v3.0 (route-based, schedule-first model) |
| 8 | [CONDO_RIDE_RUNBOOKS.md](CONDO_RIDE_RUNBOOKS.md) | What to do when something breaks: first look, restore, lost keys, overload, messages, books, data breach, release | v1.0 |
| 9 | [INTERCITY_PRODUCT_PLAN.md](INTERCITY_PRODUCT_PLAN.md) | Plan for a second app for long journeys: licensed carriers, numbered seats sold by section, cash and online sales; questions for the Ministry and carriers | v0.1 (draft, not approved for build) |

**Single source of truth.** Each topic lives in one document; the others link to it:

- Product rules → document 1.
- Schema → document 3.
- Endpoints → document 4.
- Money → document 5.
- Legal facts → document 6.
- Open decisions and phasing → document 7.
- What to do when something breaks → document 8.

When code changes a contract, update the owning document in the same pull request.

## 2. Labels

| Label | Meaning |
|---|---|
| **[AGREED]** | A previously agreed business requirement. Preserved; it changes only with explicit business approval. |
| **[VERIFIED — primary/secondary]** | Checked against a cited source (see document 6). *Primary* = legal text or official provider docs read directly; *secondary* = reputable reporting or law-firm summary. |
| **[ASSUMPTION]** | Believed true, not yet confirmed; listed in the assumption register. |
| **[RECOMMENDATION]** | The design team's proposal, adopted as the working baseline until accepted or rejected. |
| **[OPEN D-xx]** | An unresolved decision with an owner in the decision register. |
| `MVP` / `P2` / `P3` | Delivery phase. |

## 3. Preserved agreements

These business decisions are carried forward into v3.0:

1. **Three discovery paths:** Browse rides, Smart search (ranked matching) and Route alerts. All three share criteria and the booking, pricing, seat, payment and safety rules.
2. **No silent assignment:** nothing is booked or charged without explicit passenger acceptance of a concrete ride. **[AGREED]**
3. **Exactly two driver reward types:** `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`. A commission-free journey applies per ride instance, not per seat or booking. **[AGREED]**
4. **Cash commission settlement rules:** **[AGREED]**
   - A liability is created only for a completed cash ride with collected fare.
   - Three settlement methods: driver-wallet deposit, direct online payment, and deduction from the next digital-ride proceeds.
   - Two independent thresholds (unsettled ride count and outstanding amount). Reaching either disables cash eligibility; settlement restores it automatically.
   - Enforcement is server-side and atomic.
5. Driver wallet as a first-class feature; optional passenger wallet with deposited and promotional balances kept separate. **[AGREED]**
6. Chapa and ArifPay behind a provider-independent interface, plus cash. ETB. Addis Ababa launch. **[AGREED]**
7. Passenger credit designed but disabled until legal approval. **[AGREED]**
8. Recurring schedules generate independent ride instances; skipping one day does not cancel the rest. **[AGREED]**
9. All commercial values (fares, commission, limits) are configurable. Illustrative figures (100/75 ETB, 12%) are never hardcoded. **[AGREED]**
10. Modular monolith: Spring Boot, PostgreSQL/PostGIS, React Native/Expo, Next.js. **[AGREED]**
11. **Platform-controlled pricing:** no driver fare adjustment, no open bidding. Fares are set by the platform per route, section and vehicle category. **[AGREED in v3.0]**
12. **Route-based model:** all rides operate on platform-defined registered routes. No route-undecided journeys, no flexible destinations. **[AGREED in v3.0]**

## 4. v3.0 update summary

v3.0 replaces the v2.1 two-mode operating model with a **route-based, schedule-first** design that aligns with the product's core purpose: simplifying peak-hour commuting on predefined routes in condominium areas.

### 4.1 What was removed (v2.1 → v3.0)

| v2.1 concept | Why removed |
|---|---|
| **Instant Mode** (on-demand driver availability and matching) | Condo Ride is not a taxi-hailing app. All rides are published on routes with departure times. |
| **Route-undecided journeys** (`FIRST_ACCEPTED_REQUEST` route selection) | All rides operate on platform-defined routes selected by the driver at publish time. |
| **Route-selection lifecycle** (`UNDECIDED → SELECTED → LOCKED → ACTIVE → COMPLETED → RELEASED`) | Unnecessary — the route is always known at publish. |
| **`MATCHING` ride state** | Was used for instant availability and route-undecided matching. No longer needed. |
| **Demand aggregation / journey opportunities** | Deferred to P2. The MVP focuses on published rides, not grouped-demand matching. |
| **Driver fare adjustment band** | Platform controls all pricing. No driver adjustment of fares. |
| **Journey-conflict rules for dual modes** | Only one operating model, so no cross-mode conflicts. |
| **Driver mode settings** (independent Schedule/Instant configuration) | Drivers publish rides on routes — no mode toggle needed. |
| **Request a Ride** (complex offer/counter-offer lifecycle) | Replaced by the simpler Route Alerts feature. |

### 4.2 What was added (v3.0)

| New concept | Purpose |
|---|---|
| **En-route booking** as a first-class MVP feature | Passengers book seats on active rides at upcoming stops, with driver confirmation for in-progress rides and waiting time/ETA display. |
| **Route alerts** | Passenger saves search criteria and gets notified when a matching ride is published. Replaces the complex Request a Ride offer lifecycle. |
| **Smart search** (renamed from Find me a ride) | Ranked ride results with explanation. No driver dispatch component — just search and rank published/active rides. |
| **Route timeline view** | Chronological "bus schedule" view of all upcoming departures on a route. |
| **Waiting time and ETA display** | Active rides show real-time vehicle position, estimated arrival at each stop, and estimated waiting time. |
| **Peak-hour features** | Peak-hour banner, quick rebook, demand indicator (passenger); earnings estimate, suggestions (driver); demand dashboard, unfulfilled alerts (operations). |
| **Two participation types** (`ADVANCE`, `EN_ROUTE`) | Simpler than the v2.1 three-type model (`SCHEDULED`, `INSTANT`, `JOINING_EXISTING`). |

### 4.3 What was preserved

All Ethiopian market adaptations, regulatory compliance, the financial architecture (ledger, settlement, wallets, payouts, reconciliation), safety features, segment-aware seat inventory, recurring schedules and seat bookings, the community model, directional analytics, and all [AGREED] business rules from earlier versions.

### 4.4 MVP scope (v3.0)

**MVP:** platform-defined routes, schedule-based ride publishing, en-route booking with driver confirmation, segment-aware seat inventory, three discovery paths (Browse, Smart search, Route alerts), peak-hour features, recurring schedules and seat bookings, directional analytics, platform-controlled pricing, cash/digital payment architecture with the agreed reward types, waiting time and ETA display.

**P2:** demand aggregation and driver matching optimisation, waitlist, commute groups, booking for others, multi-occurrence checkout, Afaan Oromo, assistant role, passenger deposited wallet if cleared, enhanced return-demand optimisation.

**P3:** flexible pooling, dynamic multi-stop optimisation, commuter passes, corporate accounts, family wallet, loyalty tiers, passenger credit only after approval.

### 4.5 Key risks and unresolved decisions

1. Transport permit coverage for the route-based model (`D-01`, `D-03`).
2. Fare levels, commission rate and tax treatment (`D-09`, `D-14`).
3. Launch communities and routes (`D-02`).
4. The pre-existing regulatory risks: wallet structure (`D-04`–`D-06`), data localisation (`D-25`) and demand/willingness to pay (`D-02`, `D-09`).

## 5. Revision history

| Version | Date | Summary |
|---|---|---|
| 1.0 | — | Initial product and technical baselines |
| 1.1 | — | Hybrid Browse / Find me a ride / Request a ride model |
| 2.0 | 2026-12-07 | Critical review: Ethiopian market and regulatory adaptation; unified demand model; financial architecture with ledger, payouts and reconciliation; database, API, payments, regulatory and roadmap documents added; MVP re-scoped |
| 2.1 | 2026-12-09 | Two independent driver modes; route-selection strategies and route locks; multiple collection points; registered route/location model; segment inventory; joining existing journeys; deterministic demand aggregation; directional demand/pricing/analytics; platform-controlled pricing; departure policies; roadmap and decision register updated |
| 3.0 | 2026-12-24 | **Route-based, schedule-first simplification.** Removed Instant Mode, route-undecided journeys, demand aggregation (deferred to P2), driver fare adjustment. Added en-route booking as first-class MVP, route alerts, smart search, peak-hour features, waiting time/ETA display, route timeline view. Simplified to two participation types (`ADVANCE`, `EN_ROUTE`). Platform controls all pricing. All companion documents updated for consistency |
| 3.1 | 2026-12-25 | **Joining a ride that has already started**, clarified after founder review: `EN_ROUTE` means a started ride only; the driver always accepts (never auto-added); rides on the way appear beside scheduled rides; answer and payment deadlines end before the vehicle reaches the pickup; route alerts also match started rides. Figma P03, P12, P12a, P12b, D05, D05a |
