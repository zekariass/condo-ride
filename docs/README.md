# Condo Ride — Design Documentation

**Documentation set version:** 2.0 · **Date:** 2026-12-07 · **Market:** Addis Ababa, Ethiopia (ETB)

## 1. Document map

| # | Document | Purpose | Status |
|---|---|---|---|
| 1 | [CONDO_RIDE_PRODUCT_REQUIREMENTS.md](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) | What the product must do: users, discovery paths, booking, pricing, payments rules, rewards, safety, admin, acceptance criteria | v2.0 (revised from v1.1) |
| 2 | [CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) | How it is built: repository assessment, architecture, modules, state machines, matching, concurrency, real-time, mobile, security, testing, deployment | v2.0 (revised from v1.1) |
| 3 | [CONDO_RIDE_DATABASE_DESIGN.md](CONDO_RIDE_DATABASE_DESIGN.md) | PostgreSQL/PostGIS schema, constraints, indexes, invariants, retention | v2.0 (new) |
| 4 | [CONDO_RIDE_API_SPECIFICATION.md](CONDO_RIDE_API_SPECIFICATION.md) | API conventions, endpoint catalogue, critical request/response contracts, error codes | v2.0 (new) |
| 5 | [CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) | Chapa/ArifPay capabilities, payment flows, ledger and chart of accounts, journal entries, cash-commission controls, wallets, payouts, reconciliation | v2.0 (new) |
| 6 | [CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) | Sourced regulatory findings (transport, data protection, NBE payments, credit, tax, consumer) and market context; questions for counsel | v2.0 (new) |
| 7 | [CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md) | Phase 0 validation, MVP milestones, pilot stages, Phase 2/3, decision register (`D-01`…`D-30`), assumption register | v2.0 (new) |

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

## 4. v2.0 review summary

This section summarises the critical review of the v1.1 documents and how v2.0 resolves each finding.

### 4.1 Contradictions resolved

| v1.1 issue | v2.0 resolution |
|---|---|
| The waitlist was a Phase 2 item but also a critical acceptance criterion (#13) and an unphased requirement | Consistently `P2` (AC-26) |
| Commute groups were called "first-class" and the "key differentiator" but scheduled for Phase 2 | MVP delivers **recurring seat bookings** (subscribe to a driver's recurring schedule, with per-day bookings and skips); full commute groups in P2 |
| In-progress joining was in the MVP list but in milestone M7 | `P2`, behind a feature flag |
| Digital payment was "collected/authorised", assuming card-style holds | Verified: the gateways provide no authorise-then-capture for mobile money. Fares are **captured at booking and held in the ledger** until completion or refund; late-success handling is added |
| Digital earnings had to reach drivers, yet "payout is a separate decision" | **Driver payouts are an MVP requirement** (weekly and on request, via Chapa transfers or ArifPay B2C, with a manual fallback) |
| Two parallel driver-response mechanisms (`ride_match_offers` and `ride_request_offers`) | **One demand model:** ride requests (`INSTANT` from Find me a ride, `SCHEDULED` from Request a ride) answered by ride offers |
| "Driver cannot accept cash rides", while bookings are instant and drivers don't accept each one | The enforcement point is **cash booking confirmation** (plus offers), under a lock on the driver's cash position; already-confirmed cash bookings are honoured |
| Driver deposits were treated as non-withdrawable | The NBE limited-use rules require refund on request: deposits are **refundable on request**, with a configurable cap |
| `condo-website` had no defined role, and the admin console was assumed to be "Next.js" | `condo-website` is the public site, trip-share page and payment return; a **separate `condo-admin`** app is recommended (`D-15`) |

### 4.2 Gaps filled

- The cash-collection confirmation step, passenger dispute window, and mixed cash/digital rides on the same vehicle.
- The commission base and who funds discounts (platform-funded promotions do not reduce driver earnings or commission).
- How a commission-free journey is redeemed (automatic, oldest expiry first, cash portion first, optional per-journey cap).
- Cash no-shows (reliability restriction instead of uncollectable fees); the minimum-occupancy decision deadline; stale in-progress rides (no auto-completion).
- Offline boarding (signed QR codes and PINs), an offline driver event queue, and SMS fallback.
- Full state machines with transition tables; the FIFO allocation algorithm; the chart of accounts and journal entries; reconciliation checks.
- A repository assessment: jOOQ, Quartz and the resource server are already present; Spring Boot 4.2/Java 25; Expo SDK 58.

### 4.3 Ethiopian adaptations added

- **Language and time:** Amharic and English UI with Afaan Oromo in P2; **Ethiopian time and calendar display**.
- **Places:** a landmark-based gazetteer with aliases.
- **Phone numbers:** `+2519` and `+2517` validation.
- **Payments UX and limits:** whole-birr rounding; telebirr USSD-push payment UX; method limits (for example the M-Pesa minimum of 20 ETB); payout hours.
- **Hub compliance:** with the Addis Ababa ban on ride-hailing cars stopping at terminals and on main roads.
- **Regulator reporting** for Transport Bureau and Ministry data sharing.
- **Privacy:** data localisation and ECA registration under Proclamation 1321/2024.
- **Consumer and tax rules:** tax-inclusive price display; dual VAT regimes (commission vs full fare); receipts designed for e-invoicing.
- **Driver documents:** libre, bolo, licence grade, owner authorisation.

### 4.4 Complexity removed from the MVP

- No separate match-offer entity.
- No segment-aware seat inventory, split payments, per-ride gateway splits or passenger deposited top-ups.
- Two of the four passenger campaign types deferred.
- Gateways sequenced: Chapa first, ArifPay before digital payments go live in the pilot.
- The pilot is staged so it starts with passenger cash.

### 4.5 Highest risks (see document 7)

1. **Transport licensing fit** for fixed-corridor per-seat rides, and eligible vehicle types (`D-01`, `D-03`).
2. **VAT on the full fare** (`D-14`), which could change unit economics by up to 15%.
3. **Wallet and fund-holding regulation** (`D-04`, `D-05`, `D-06`).
4. **Data localisation** and Ethiopian hosting (`D-25`).
5. **Demand and willingness to pay** per corridor (`D-02`, `D-09`).

## 5. Revision history

| Version | Date | Summary |
|---|---|---|
| 1.0 | — | Initial product and technical baselines |
| 1.1 | — | Hybrid Browse / Find me a ride / Request a ride model |
| 2.0 | 2026-12-07 | Critical review: Ethiopian market and regulatory adaptation; unified demand model; financial architecture with ledger, payouts and reconciliation; database, API, payments, regulatory and roadmap documents added; MVP re-scoped |
