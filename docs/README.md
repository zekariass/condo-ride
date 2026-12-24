# Condo Ride — Design Documentation

**Documentation set version:** 2.1 · **Date:** 2026-12-09 · **Market:** Addis Ababa, Ethiopia (ETB)

## 1. Document map

| # | Document | Purpose | Status |
|---|---|---|---|
| 1 | [CONDO_RIDE_PRODUCT_REQUIREMENTS.md](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) | What the product must do: users, discovery paths, booking, pricing, payments rules, rewards, safety, admin, acceptance criteria | v2.1 (two-mode requirements update) |
| 2 | [CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) | How it is built: repository assessment, architecture, modules, state machines, matching, concurrency, real-time, mobile, security, testing, deployment | v2.1 (two-mode requirements update) |
| 3 | [CONDO_RIDE_DATABASE_DESIGN.md](CONDO_RIDE_DATABASE_DESIGN.md) | PostgreSQL/PostGIS schema, constraints, indexes, invariants, retention | v2.1 (two-mode requirements update) |
| 4 | [CONDO_RIDE_API_SPECIFICATION.md](CONDO_RIDE_API_SPECIFICATION.md) | API conventions, endpoint catalogue, critical request/response contracts, error codes | v2.1 (two-mode requirements update) |
| 5 | [CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) | Chapa/ArifPay capabilities, payment flows, ledger and chart of accounts, journal entries, cash-commission controls, wallets, payouts, reconciliation | v2.1 (two-mode requirements update) |
| 6 | [CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) | Sourced regulatory findings (transport, data protection, NBE payments, credit, tax, consumer) and market context; questions for counsel | v2.1 (two-mode requirements update) |
| 7 | [CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md) | Phase 0 validation, MVP milestones, pilot stages, Phase 2/3, decision register (`D-01`…`D-30`), assumption register | v2.1 (two-mode requirements update) |

**Single source of truth.** Each topic lives in one document; the others link to it:

- Product rules → document 1.
- Schema → document 3.
- Endpoints → document 4.
- Money → document 5.
- Legal facts → document 6.
- Open decisions and phasing → document 7.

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

These v1.1 business decisions are unchanged in substance:

1. **Hybrid discovery:** Browse rides, Find me a ride (automatic ranked matching) and Request a ride. All three share criteria and the booking, pricing, seat, payment and safety rules.
2. **No silent assignment:** nothing is booked or charged without explicit passenger acceptance of a concrete proposal.
3. **Exactly two driver reward types:** `CASH_REWARD` and `COMMISSION_FREE_JOURNEY`. A commission-free journey applies per ride instance, not per seat or booking.
4. **Cash commission settlement rules:**
   - A liability is created only for a completed cash ride with collected fare.
   - Three settlement methods: driver-wallet deposit, direct online payment, and deduction from the next digital-ride proceeds.
   - Two independent thresholds (unsettled ride count and outstanding amount). Reaching either disables cash eligibility; settlement restores it automatically.
   - Enforcement is server-side and atomic.
5. Driver wallet as a first-class feature; optional passenger wallet with deposited and promotional balances kept separate.
6. Chapa and ArifPay behind a provider-independent interface, plus cash. ETB. Addis Ababa launch.
7. Passenger credit designed but disabled until legal approval.
8. Recurring schedules generate independent ride instances; skipping one day does not cancel the rest.
9. All commercial values (fares, commission, limits) are configurable. Illustrative figures (100/75 ETB, 12%) are never hardcoded.
10. Modular monolith: Spring Boot, PostgreSQL/PostGIS, React Native/Expo, Next.js.

## 4. v2.1 requirements update summary

v2.1 integrates the two-driver-mode operating model into the v2.0 Ethiopian market, payments, rewards and compliance baseline.

### 4.1 Major incorporated requirements

- **Two independent driver modes:** Schedule Mode and Instant Mode can be enabled independently, with mode-specific configuration, availability, lifecycle, matching and journey-conflict rules.
- **Two route-selection strategies:** `DRIVER_SELECTED` and `FIRST_ACCEPTED_REQUEST` for both modes, including contingent route locking, passenger confirmation and correct lock release.
- **Multiple collection points:** Schedule Mode drivers select one or more eligible platform-defined initial collection locations and additional service locations.
- **Registered routes as templates:** routes have ordered locations, direction, reverse links and pickup/drop-off permissions; optional pickup zones support operations without hiding the exact boarding place.
- **Segment seat inventory:** capacity is enforced per route section, enabling passengers to board and alight on different sections without whole-journey seat blocking.
- **Joining existing journeys:** compatible passengers may join published or operating journeys only after route, direction, reachability, segment-seat, pickup-distance and detour checks, with driver confirmation.
- **Deterministic demand aggregation:** compatible requests can be grouped into journey opportunities in the MVP. Drivers see sequence, route, duration, fares, commission, net earnings and detours; passengers must still confirm before booking or charging.
- **Outbound/return independence:** return journeys can be linked for convenience but retain independent inventory, pricing, bookings, cancellation and completion. Directional analytics expose imbalance.
- **Platform-controlled pricing:** no open bidding or arbitrary driver prices. Bounded driver adjustment remains only within an admin-controlled band that may be zero. Directional pricing rules are transparent and constrained.
- **Departure policies:** guaranteed and conditional departures are distinguished; conditional departures can depend on minimum passengers or journey revenue and have explicit decision deadlines. Instant matching time is separate from pickup ETA.

### 4.2 Contradictions resolved

| Older v2.0 assumption | v2.1 resolution |
|---|---|
| In-progress joining, segment inventory and automatic request clustering were deferred | Core constrained joining, segment inventory and deterministic basic demand aggregation are now MVP; advanced material-change consent, broad clustering and dynamic optimisation remain deferred |
| Rides required a preselected fixed route before publication | A journey may start route-undecided under `FIRST_ACCEPTED_REQUEST`; the first driver-accepted compatible request establishes a contingent route lock |
| Whole-ride `seats_reserved` was authoritative | `ride_segments` plus booking segment allocations are authoritative; no journey-level count is relied on for availability |
| Driver availability and instant matching were preference/presence concepts without a journey lifecycle | Instant availability now opens a `MATCHING` journey with mode, route-selection state, limits and expiry |
| Fixed routes implied fixed pickup points | Registered routes are directional templates; pickup/drop-off locations, driver-enabled service locations and passenger-specific boarding points are modelled separately |
| Instant matching conflated matching time with pickup arrival | Matching windows and driver pickup ETAs are separate fields and UI concepts |
| Fare adjustment coexisted unclearly with platform-controlled pricing | The platform owns reference fares, rules, bounds and quotes; any driver adjustment is capped and may be disabled |

### 4.3 MVP and deferred scope

**MVP:** two modes, both route-selection strategies for single journeys, multiple collection points, registered route/location permissions, basic pickup zones, deterministic route-compatible matching, road-network distance/time where available, segment inventory, constrained joining, basic demand aggregation, return-journey linking and reverse-demand opportunities, directional analytics, platform-controlled pricing, departure policies, cash/digital payment architecture and the agreed reward types.

**P2:** recurring route-undecided schedules, material-change consent, broader multi-zone clustering, finer point-level inventory, waitlist, commute groups, booking for others and other previously deferred growth capabilities.

**P3:** arbitrary flexible pooling, dynamic multi-stop insertion optimisation, corporate/pass/loyalty expansions and passenger credit only after approval.

### 4.4 Highest risks and unresolved decisions

1. Transport permit coverage for both Schedule Mode and Instant Mode, especially first-accepted-request route establishment (`D-01`, `D-03`).
2. Matching-limit defaults and conflict buffers (`D-31`) and aggregation grouping/confirmation values (`D-32`).
3. Whether and how recurring schedules should support `FIRST_ACCEPTED_REQUEST` (`D-33`).
4. The pilot driver fare-adjustment band under platform-controlled pricing (`D-34`).
5. The pre-existing regulatory risks: full-fare VAT (`D-14`), wallet/fund-holding structure (`D-04`–`D-06`), data localisation (`D-25`) and demand/willingness to pay (`D-02`, `D-09`).

## 5. Revision history

| Version | Date | Summary |
|---|---|---|
| 1.0 | — | Initial product and technical baselines |
| 1.1 | — | Hybrid Browse / Find me a ride / Request a ride model |
| 2.0 | 2026-12-07 | Critical review: Ethiopian market and regulatory adaptation; unified demand model; financial architecture with ledger, payouts and reconciliation; database, API, payments, regulatory and roadmap documents added; MVP re-scoped |
| 2.1 | 2026-12-09 | Two independent driver modes; route-selection strategies and route locks; multiple collection points; registered route/location model; segment inventory; joining existing journeys; deterministic demand aggregation; directional demand/pricing/analytics; platform-controlled pricing; departure policies; roadmap and decision register updated |
