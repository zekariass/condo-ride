# Condo Ride — Roadmap, MVP Plan and Decision Register

**Version:** 3.0 (supersedes the phase lists in the v1.1 product spec §23 and the technical spec §26)
**Date:** 2026-12-24
**Related:** [Product requirements](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) · [Technical design](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) · [Regulatory review](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md)

Durations and team sizes are **estimates [ASSUMPTION]** for planning, not commitments.

---

## 1. Delivery strategy

1. **Legal and operational validation runs in parallel with engineering, and gates the pilot, not the build.** Phase 0 starts now. Engineering can build against sandboxes, but no real passenger rides until the pre-pilot gates (regulatory review §7) are closed.
2. **Vertical slices.** Each milestone ends with a demonstrable end-to-end flow in staging.
3. **Online payment first** (`D-35`, founder 2027-01-02; it was cash first). Cash exists only where the platform and the driver both allow it. A pilot therefore needs the payment provider, or the founder's decision to switch cash on for it. The cash-commission control is built. Digital payments and payouts follow within weeks, once merchant onboarding and payouts are proven. All three discovery paths ship before the pilot.
4. **Route-based, schedule-first.** The MVP uses platform-defined routes, schedule-based ride publishing, en-route booking and segment-aware seat inventory. It does not include on-demand instant matching, route-undecided journeys, demand aggregation or machine learning.

## 2. Phase 0 — Validation and readiness (start immediately; about 8–12 weeks)

| Workstream | Activities | Exit evidence | Decisions |
|---|---|---|---|
| Legal and licensing | Engage Ethiopian counsel with the regulatory review §8 question list. Apply to the Transport Bureau for an operator permit or obtain category confirmation. Get ECA approval. Confirm vehicle and operator eligibility and insurance. | Written opinion; permit application filed or granted | D-01, D-03, D-26 |
| Payments and money model | Legal opinion on agent collection and wallets. Chapa and ArifPay merchant onboarding (live and sandbox keys, payouts, refunds, webhook secrets). | Signed merchant agreements; capability checklist (payments doc §13) completed | D-04, D-05, D-06, D-08, D-13 |
| Tax | Tax adviser on the VAT regime (commission vs full fare), registration, receipts and e-invoicing, and withholding on payouts. | Written tax memo; receipt template approved | D-14 |
| Data protection | DPO appointed; DPIA (location, vetting); ECA registration (or documented portal status); privacy policy (AM/EN); hosting provider in Ethiopia contracted. | DPIA signed off; hosting contract | D-21, D-25 |
| Demand research | Resident surveys and intercepts at 3–5 condominium sites; departure-time and destination mapping by direction; willingness to pay versus minibus and ride-hailing; Ethiopian-time UX test; return-demand imbalance baseline; **peak-hour demand profiling**. | Route shortlist with directional demand estimates; target fares; peak-hour demand curves | D-02, D-09, D-22 |
| Supply | Recruit 40–80 candidate drivers (cars, plus contract minibuses if eligible); test commission and cash-limit acceptability. | Signed driver letters of intent | D-09, D-28 |
| Gazetteer and routes | Map hubs, landmarks, aliases (AM/EN) and optional pickup zones for pilot communities; hub stopping-compliance checks; registered-route geometry, ordered locations, direction and return links. | Approved places, zones and route versions loaded in staging | D-02 |
| Operations | Support, safety desk and SOS procedures; refund and dispute SOPs; staff roles; emergency numbers confirmed. | Runbooks; staffed rota | D-20 |

## 3. Phase 1 — MVP build (about 6–7 months to pilot with a team of 2–3 backend, 2 mobile, 1 web/admin, 1 QA and 1 product/design [ASSUMPTION])

| Milestone | Scope (vertical slice) | Depends on | Exit criteria |
|---|---|---|---|
| **M0 — Foundations** (2–3 wks) | Repository layout (`infra/`, `api/`, CI); docker-compose (PostGIS, Redis, OSRM with an Addis extract); Flyway baseline; jOOQ codegen; module skeleton (Spring Modulith or ArchUnit); OpenAPI generation and TS client; mobile shell with Expo Router groups and i18n (AM/EN); Ethiopian time/calendar utility with tests; `condo-admin` scaffold | — | CI green; staging deploys; the time utility passes its reference tests |
| **M1 — Identity and reference data** (3 wks) | OTP login (SMS adapter + mock), JWT/refresh, profiles, consents; staff auth with MFA, RBAC and audit log; communities, places and aliases, pickup zones, hub compliance flag, registered routes/versions/ordered locations/directions; admin CRUD for these | M0 | A user logs in by OTP in AM/EN; admin creates a directional route with ordered locations and permissions; place search finds Amharic and transliterated names |
| **M2 — Drivers, vehicles and verification** (3–4 wks) | Driver application, document upload (pre-signed), verification queue, vehicle approval with capacity, expiry job, driver status history; driver preferences, availability windows | M1 | AC-22; a verification officer approves a driver and vehicle end-to-end |
| **M3 — Ride publishing, Browse, booking and segment inventory (cash)** (6 wks) | Route fare tables and quotes; ride publishing on registered routes with multiple pickup locations; recurring schedules and generation; Browse search with tabs, ranking and **route timeline view**; segment-aware booking creation (cash) with atomic multi-section allocation; cancellation preview/cancel; manifest with offline boarding; ride lifecycle; drop-off recording; cash-collection recording; **en-route booking with driver confirmation** | M2 | AC-01–04, AC-10, AC-21, AC-24, AC-28, AC-29; segment concurrency tests pass |
| **M4 — Cash commission control** (3 wks) | Ledger core (accounts, journals, balances, invariant checks); ride completion settlement (J4); liabilities; cash positions with both thresholds and enforcement; driver wallet screen; finance admin (liabilities, overrides via approvals) | M3 | AC-12, AC-13, AC-14; financial invariants hold in a soak test |
| **M5 — Smart search, route alerts and peak-hour features** (4 wks) | Smart search with ranking and explanations; route alerts (saved searches with notifications on matching ride publish); **peak-hour banner, quick rebook, demand indicator**; recurring seat bookings; **waiting time and ETA display for en-route booking**; WebSocket/push/SMS updates | M3 | AC-05–07, AC-09, AC-25, AC-27, AC-29, AC-30, AC-33 |
| **M6 — Digital payments, deposits, payouts** (5 wks) | `PaymentProvider` port; Chapa adapter (direct charge + hosted, verify, webhook HMAC, refunds, transfers); ArifPay adapter (session/direct, verify polling, manual refunds, B2C if available); booking holds and late-success handling; driver prepaid deposits and direct settlement; FIFO allocation from digital proceeds; payouts with approvals; reconciliation imports and exceptions; promotional balance | M4; Phase 0 merchant onboarding | AC-10, AC-15, AC-18; sandbox plus a small live-money test |
| **M7 — Pricing, rewards, safety, directional analytics** (3–4 wks) | Directional pricing rules and earnings estimates; driver programmes (both types), waivers at completion, budgets; cashback and referral; ratings, support cases, SOS, trip-share page; directional demand/supply dashboards; **peak-hour demand dashboard**; promotion/reward spend versus contribution margin; regulatory exports | M4, M6 | AC-16, AC-17, AC-21, AC-26, AC-30 |
| **M8 — Hardening and pilot readiness** (3–4 wks) | Penetration test (INSA requirements baseline); load test at simulated morning peak including location ingestion; low-end device testing; restore drill; runbooks; production deployment in Ethiopian hosting; staff training | All | Technical readiness (technical design §27) plus regulatory gates closed |

**Critical path:** Phase 0 legal and merchant onboarding → M6 → pilot digital stage. Within M6, deliver the driver-side Chapa flows first (prepaid deposit and direct settlement), then passenger checkout, refunds and payouts. If merchant onboarding slips, the pilot can start with passenger cash (stage A), the full commission controls, and the manual settlement fallback.

**What changed from v2.1:** M5 was previously "Two-mode matching, route locking, joining and demand aggregation" (6 weeks). It is now "Smart search, route alerts and peak-hour features" (4 weeks) — simpler scope that removes instant dispatch, route-undecided locking, demand aggregation and journey opportunities. En-route booking is now part of M3. Total estimated build time is reduced by about 4–6 weeks.

## 4. Pilot plan (Addis Ababa)

| Stage | Duration | Scope | Go/no-go to next stage |
|---|---|---|---|
| A — Closed cash pilot *(written before `D-35`: to be planned again with the founder, online first)* | 3–4 weeks | 1–2 communities, 3–5 routes, 20–40 drivers, invited residents (about 300–800); passengers pay cash; all three discovery paths (Browse, Smart search, Route alerts); recurring seat bookings; en-route booking. Drivers settle commission through Chapa prepaid deposits or direct settlement. This needs the driver-side part of M6 (Chapa adapter, deposits, settlements), which is built first. If it is not ready, finance records verified bank transfers as manual settlements under dual approval (payments doc §6.5a) | Zero overbookings; liability accuracy 100% against manual audit; ≥ 60% of rides with ≥ 2 passengers (target to confirm, `D-22`); no unresolved safety incidents |
| B — Digital payments *(as for A)* | 4 weeks | ArifPay first, then Chapa; deposits, settlements, payouts; promotional cashback and referrals | Daily reconciliation clean for 10 consecutive days; payouts on time; refund SLA met |
| C — Open pilot | 6–8 weeks | 2–3 communities, more routes, open sign-up in those communities; driver reward programmes; **peak-hour focus campaigns** | Repeat rate, occupancy and driver earnings meet the `D-22` targets → Phase 2 investment decision |

**Pilot metrics** (product §23) are reviewed weekly, including outbound/return demand imbalance, en-route booking acceptance rate, section occupancy, peak-hour occupancy versus off-peak, and unfulfilled route alerts. Matching weights, cutoffs, hold durations, pickup/detour limits and cash thresholds are tuned through configuration, never through code changes.

## 5. Phase 2 — Growth (after a successful pilot)

Waitlist; commute groups; booking for another person; demand aggregation and driver matching optimisation; material-change passenger consent workflows; broader multi-zone demand clustering; finer point-level/sub-segment inventory; multi-occurrence checkout for recurring bookings; Afaan Oromo; minibus assistant role; wallet-credit and group-discount campaigns; passenger deposited wallet (if `D-05` is cleared); routed walking distances and time-of-day ETA multipliers; enhanced return-demand optimisation; masked calling; e-invoicing integration (if in scope); more communities.

## 6. Phase 3 — Advanced

Flexible pickup and drop-off pooling; dynamic multi-stop insertion optimisation; commuter passes; corporate accounts and billing; family wallet funding; loyalty tiers; passenger credit only after `D-07`; additional cities.

## 7. Decision register

**Owners:**

- **CEO** — founder/CEO
- **LEG** — legal counsel
- **FIN** — finance lead
- **PRD** — product lead
- **CTO** — technical lead
- **OPS** — operations lead
- **SAF** — safety lead
- **TAX** — tax adviser

**Status:**

- **Open** — not decided.
- **Proposed** — a recommendation adopted as the working baseline, pending approval.
- **Decided** — approved.

| ID | Question | Options | Recommendation | Impact if wrong | Owner | Evidence needed | Needed by | Status |
|---|---|---|---|---|---|---|---|---|
| D-01 | Under which legal category and permit does Condo Ride operate (ride-hailing platform, route service, contract transport)? | Ride-hailing permit; contract/charter; partner with a licensed operator | Seek a Transport Bureau ride-hailing operator permit and confirm that the route-based schedule model fits | Fines, suspension, inability to operate | LEG, CEO | Counsel opinion; Bureau permit | Before pilot stage A | Open |
| D-02 | Launch communities and routes | Shortlist from research | 1–2 large condominium sites with ≥ 2 strong destinations each; 3–5 routes | Low demand → failed pilot | PRD, OPS | Demand research | End of Phase 0 | Open |
| D-03 | Which operator and vehicle types are eligible (licensed ride-hailing cars, taxis, contract minibuses, private cars)? | See product §9.2 | Licensed commercial cars and contract-permitted minibuses only; private-car carpooling disabled | Illegal operation; insurance gaps | LEG | Counsel opinion; Bureau confirmation | Before pilot A | Proposed |
| D-04 | Legal model of money flows | Agent collection; merchant of record; Chapa split to drivers | Agent collection through licensed gateways; split as fallback | Payment-regulation breach; tax exposure | LEG, FIN | Counsel opinion | Before pilot B | Proposed |
| D-05 | Passenger deposited wallet structure | Disabled; limited-use registration; partner-held wallet; commuter pass | Disabled at pilot; decide in Phase 2 between limited-use registration and a partner | Unlicensed e-money issuance | LEG, FIN | NBE route confirmed | Phase 2 | Proposed |
| D-06 | Driver prepaid deposits: limited-use registration? cap? refund process? | Register as limited-use issuer; treat as receivable prepayment; disable deposits | Cap at ETB 5,000; refundable on request; obtain a counsel view on registration | Regulatory breach; driver complaints | LEG, FIN | Counsel opinion | Before pilot A (deposits) | Proposed |
| D-07 | Passenger credit | Never; licensed lender partner; interest-free trade credit | Disabled; explore a lender partnership in Phase 3 | Unlicensed lending | LEG, CEO | Counsel opinion; partner contract | Phase 3 | Open |
| D-08 | Provider capabilities and terms (webhook HMAC key, refund window, wallet payout codes, ArifPay refunds and webhook authenticity, fees, settlement timing) | — | Complete the onboarding checklist (payments doc §13) | Integration rework; reconciliation gaps | CTO, FIN | Provider confirmation, sandbox tests | Before M6 | Open |
| D-09 | Fare levels, commission rate and base, who bears gateway fees | Commission 8–15%; base = driver fare; platform or driver bears fees | Commission on the driver fare; platform-funded promotions excluded from the base; platform bears gateway fees in the pilot; model both VAT regimes | Uncompetitive or unprofitable | CEO, FIN, PRD | Research, driver interviews, tax memo | End of Phase 0 | Proposed |
| D-10 | Cancellation, no-show, waiting and refund values | Product §13.7 defaults | Adopt the defaults and tune in the pilot | Disputes; driver churn | PRD, OPS | Pilot data | Before pilot A | Proposed |
| D-11 | Promotional credit redemption on cash rides | Digital only; netting against the driver liability | Digital only in MVP (feature flag for netting) | Low promo effectiveness or driver confusion | PRD, FIN | Pilot data | MVP | Proposed |
| D-12 | Multi-occurrence checkout for recurring bookings | Per-day checkout; weekly bundle | Per day in MVP; weekly bundle in P2 | Payment friction for commuters | PRD | Pilot data | P2 | Proposed |
| D-13 | Payout schedule, minimum, fee bearer, destinations | Daily, weekly or on request | Weekly plus on request ≥ ETB 200; bank, telebirr or M-Pesa where the provider supports it; platform bears payout fees in the pilot | Driver dissatisfaction; cost | FIN | Provider fees; driver feedback | Before pilot B | Proposed |
| D-14 | VAT regime (commission vs full fare), registration, withholding, receipts and e-invoicing | NONE / COMMISSION / FULL_FARE | Obtain a tax memo; configure accordingly; fares display tax-inclusive | Tax liabilities and penalties; repricing | TAX, FIN | Tax memo; Ministry of Revenues position | Before pilot A | Open |
| D-15 | Admin console placement | Inside `condo-website`; separate `condo-admin` | Separate `condo-admin` app and hostname | Security exposure | CTO | — | M0 | Proposed |
| D-16 | Fayda eKYC for drivers | Manual review; Fayda relying party | Manual in the pilot; Fayda when an agreement is signed | Fraud risk; onboarding speed | OPS, LEG | Relying-party agreement, fees | P1/P2 | Open |
| D-17 | Afaan Oromo timing | MVP; P2 | P2 | Reach in Oromia-adjacent sites | PRD | Research | P2 | Proposed |
| D-18 | Community membership as a gate | Open; verified only | Open in MVP; used for alerts and ranking | Trust versus growth | PRD | Research | MVP | Proposed |
| D-19 | Driver approval of bookings by default | Instant confirm; approval required | Instant confirm for advance bookings; driver approval required for en-route bookings on active rides | Conversion versus driver control | PRD | Driver interviews | MVP | Proposed |
| D-20 | Emergency numbers, safety desk hours and SOS procedure | — | Use 991/907/939 once confirmed locally; staff the desk during operating hours | Safety failure | SAF | Local confirmation; SOP | Before pilot A | Open |
| D-21 | Data retention periods; contact privacy (masked calling) | Product §20, DB §18 | Adopt the proposed retention; phone reveal within the window until masked calling is available. **Founder, 2026-12-31:** normal phone calls from 30 minutes before departure until 1 hour after getting off; chat from the booking until the same end; staff read a chat only after a report or a call for help; chats are kept for 90 days after the last message, also when an account is deleted | Privacy breach or loss of needed evidence | LEG, CTO | Counsel input (PDP) | Before pilot A | Proposed |
| D-22 | Pilot targets (repeat rate, occupancy, driver earnings, NPS, peak-hour metrics) | — | Set after Phase 0 baselines | Unclear go/no-go | CEO, PRD | Research baseline | End of Phase 0 | Open |
| D-23 | Routing and map provider | Self-hosted OSRM/Valhalla; Google; Mapbox | Self-hosted OSRM on OSM for routing; the app shows OpenStreetMap with MapLibre (2026-12-30, tried on iOS); where the production tiles come from is chosen with hosting | Cost or ETA quality | CTO | Route ETA validation; the map on an Android phone | M0/M3 | Proposed |
| D-24 | SMS/OTP provider | Local aggregators; direct operator | A local aggregator delivering to both operators with Amharic Unicode and a registered sender ID | OTP failures block sign-up | CTO, OPS | Delivery tests | M1 | Open |
| D-25 | Hosting in Ethiopia; ECA registration timing | Ethiopian data centre or cloud; foreign cloud with authorisation | Ethiopian hosting for all personal data | PDP Art. 22 breach | CTO, LEG | Hosting contract; ECA status | Before pilot A | Proposed |
| D-26 | Passenger accident insurance | Rely on third-party cover; platform policy | Obtain quotes; decide with counsel | Uninsured passenger harm | LEG, CEO | Proclamation 799/2013 limits; quotes | Before pilot A | Open |
| D-27 | Security audit (INSA) as a permit condition | Independent pen test; INSA audit | Pen test against INSA requirements; INSA audit if required | Permit delay | CTO | Bureau/ECA confirmation | M8 | Open |
| D-28 | Cash-limit threshold values | e.g. 5–15 rides; ETB 500–2,000 | Start at 10 rides / ETB 1,000 (illustrative); adjust by driver tenure | Revenue leakage or driver churn | FIN, OPS | Pilot data | Before pilot A | Open |
| D-29 | Matching defaults (weights, radii, timeouts, batch sizes) | Technical design §9 defaults | Adopt the defaults; tune weekly in the pilot | Poor match quality | PRD, CTO | Pilot data | MVP | Proposed |
| D-30 | Women-only rides or female-driver preference | Later only with safeguards **[AGREED]** | Defer; research demand and supply | Safety or discrimination risk | PRD, SAF | Research | P3 | Open |
| D-35 | How passengers and drivers pay | Cash first; online first | **Founder, 2027-01-02:** passengers pay online through one provider set by the platform, ArifPay by default or Chapa. Cash only when the platform has it on and the driver accepts it, both off by default. Drivers pay commission online the same way, or by bank transfer checked with Veritas | — | CEO | — | M6 | Decided |

**Decisions resolved or removed in v3.0:**

| Former ID | Topic | v3.0 resolution |
|---|---|---|
| D-31 | Matching-limit defaults and conflict buffers for dual modes | **Removed.** Single route-based model has no cross-mode conflicts. Matching limits (pickup distance, detour) remain configurable per route/category (D-29). |
| D-32 | Demand-aggregation grouping and confirmation values | **Deferred to P2.** Demand aggregation is not in the MVP. |
| D-33 | Recurring schedules with `FIRST_ACCEPTED_REQUEST` | **Removed.** No route-undecided model. All schedules use driver-selected routes. |
| D-34 | Driver fare-adjustment band under platform-controlled pricing | **Resolved: no driver fare adjustment.** Platform controls all pricing. Fares are set by route, section and vehicle category. |

## 8. Assumption register

| ID | Assumption | How to validate | Owner |
|---|---|---|---|
| A-01 | Condominium residents will pay a per-seat premium over minibus fares for reliability and comfort | Phase 0 willingness-to-pay research; pilot conversion | PRD |
| A-02 | Enough licensed drivers will accept registered-route journeys and the commission | Driver letters of intent; pilot retention | OPS |
| A-03 | Most users are on Android with intermittent data | Research; app analytics | PRD |
| A-04 | Ethiopian-time display reduces missed rides | A/B test in the pilot | PRD |
| A-05 | Enough passengers can and will pay online before the ride (`D-35`; before, a cash share above 70% was assumed) | Pilot data | FIN |
| A-06 | Neither gateway supports authorise-then-capture for mobile money | Provider confirmation (D-08) | CTO |
| A-07 | Self-hosted OSRM on OSM gives acceptable ETAs on pilot routes | Compare with recorded trips | CTO |
| A-08 | Pilot load stays below the technical design §23 sizing | Monitoring | CTO |
| A-09 | Telebirr direct charge (USSD push) gives the best digital conversion | Pilot payment funnel | PRD |
| A-10 | Hubs at condominium gates are lawful stopping places | Hub compliance checks (REG-04) | OPS |
| A-11 | En-route booking will account for 10–30% of bookings during peak hours | Pilot data | PRD |
| A-12 | Peak-hour demand is concentrated enough to fill vehicles on 3–5 routes | Phase 0 demand profiling | PRD, OPS |

---

**End of Roadmap and Decision Register**
