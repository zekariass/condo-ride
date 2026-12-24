# Condo Ride — Implementation Plan (working plan)

**Owner of this file:** Claude (the implementing agent). Updated at the end of every work session.
**Created:** 2026-12-24 · **Baseline:** docs v3.0 (commit `7541f75`) + Figma designs (file `JF5ua71Lp0QpCaSaQte2sj`)

This is the build order and the progress tracker. The documents in `docs/` remain the contracts (what and how);
this file says **in which order, in which slices, and how each slice is proven done**. When code and a contract
disagree, fix one of them in the same change — never leave them drifting.

---

## 0. How I use this plan

1. At the start of a session: read this file, find the first unchecked task in the current milestone, and re-read the doc sections it cites.
2. Work in **vertical slices**: migration → domain/service → API → client screen → tests, for one capability at a time.
3. A task is checked only when its tests pass and the screen (if any) has been run and looked at (simulator, Expo web or browser).
4. At the end of a session: tick boxes, add notes under "Session log", record any new decision in §3.
5. Commit only when the user asks. Never push without being asked.

## 1. Non-negotiable rules (from the docs and the founder)

- **Route-based, schedule-first.** No instant/on-demand matching, no flexible destinations, no driver dispatch. Every ride has a platform route and a departure time. En-route booking is first-class but needs driver acceptance. (TDR §1.7, PRD)
- **Pricing is platform-controlled.** Minimum + distance, or fixed fare per route/section. No driver fare adjustment. (TDR §12, D-34)
- **Modular monolith**, one Spring Boot artifact, one PostgreSQL schema per module, cross-module access only through application services or events. (TDR §6)
- **jOOQ, not JPA.** Flyway forward-only migrations. jOOQ classes generated from the migrated schema.
- **Money** in `bigint` santim + currency; integer maths only; basis points for rates. **Times** UTC `timestamptz`; Ethiopian time is display-only.
- **Seats** are segment inventory with the atomic reservation algorithm (TDR §10). Never a journey-level counter.
- **Idempotency-Key** on every (I) endpoint; transactional outbox for every side effect; consumers idempotent.
- **No real money, real SMS or real personal data** until the matching decision gates are closed. Adapters + mocks first.
- **UI follows the Figma designs** (Option A: teal `#0D7377`, amber `#F5A623`, Inter, 12–16 px radius, Uber-like map + bottom sheet). Any screen not yet in Figma gets designed there first, then built.
- **Expo SDK 58 / Next.js 16.5 / Spring Boot 4.2 are newer than my training data.** Read the versioned docs (see each app's `AGENTS.md`) before using an API; pin every library and check compatibility before adding it.

## 2. Current state (2026-12-24, end of M0 session)

| Area | State |
|---|---|
| `condo-backend-api` | M0 foundations: shared kernel, 17 module skeletons + Modulith verification, Flyway V1–V4, jOOQ codegen (checked in), outbox, idempotency, problem details, OpenAPI export, `GET /v1/app-config`. 46 tests green. Runs on port **8095**. |
| `condo-mobile` | Brand theme, base components, i18n AM/EN, Ethiopian time/calendar utility, API client, `(auth)`/`(passenger)`/`(driver)` shells. Checked on the iOS simulator in both languages. |
| `condo-website` | Tokens + header/hero/footer shell (W01 hero). |
| `condo-admin` | Scaffolded: A01 sidebar shell + placeholder pages for every section. Port 3100. |
| Infra / CI | `infra/docker-compose.yml` (PostGIS, Redis, SeaweedFS S3, OSRM); GitHub Actions written for backend, jOOQ drift, OpenAPI drift, mobile and web — **not yet run on GitHub** (nothing pushed). |
| Design | 26 screens in Figma: passenger P01–P15, driver D01–D07, admin A01–A03, website W01. |

**Local machine prerequisites found:**
- [x] JDK **25** — Homebrew `openjdk@25` (keg-only): `export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`.
- [x] Docker 29 + Compose v5 (Testcontainers and docker-compose OK).
- [x] Node 26 / npm 11, `psql`, `gh`.
- [x] Apple silicon (arm64): `imresamu/postgis:18-3.6.1-bookworm` and `osrm-backend:v26.11.0-debian` run natively.
- [ ] Android emulator: the SDK is present but no emulator binary — needed for W-9 and the Ethiopic font check on Android.
- Ports in use by other projects on this machine: 8080, 8090, 3000, 8081, 8082, 8083, 5432, 6379, 8333 — hence 8095 (API), 55432/56379/58333/55000 (infra), 3100/3101 (admin/website), 8084 (Metro).

## 3. Working decisions (my defaults — the founder can override any of them)

| # | Topic | Default I will use | Why / when to revisit |
|---|---|---|---|
| W-1 | Admin placement (D-15) | Separate **`condo-admin`** Next.js app; `condo-website` stays public-only (landing, legal, payment return, trip-share page) | Security separation per TDR §18. The founder said "website = admin console + informational site" — confirm separate hostnames are fine. |
| W-2 | Module boundaries + outbox | **Adopted:** Spring Modulith 2.2 (verification + JDBC event publication registry in `platform`) + ArchUnit own-schema rule | Worked with Boot 4.2 in M0. TDR §4, §11.1 |
| W-3 | jOOQ codegen | **Changed:** `scripts/jooq-codegen.sh` migrates a throwaway DB and regenerates `src/main/jooq`; generated code **is committed**; CI regenerates and fails on drift | Normal builds need no database; reviewers see schema changes in the diff |
| W-4 | PostGIS in jOOQ | Custom `Binding` to JTS geometries; spatial predicates as typed SQL helpers | TDR §19 assumption: no built-in PostGIS in jOOQ OSS |
| W-5 | API contract | springdoc (or the Boot-4-compatible equivalent) → `api/openapi.json`, checked in; TS types via `openapi-typescript` + `openapi-fetch` for mobile and admin | TDR §4 |
| W-6 | Auth tokens | EdDSA-signed JWT (15 min) issued by the backend, validated by the resource-server starter; rotating hashed refresh tokens with family reuse detection | TDR §20.1 |
| W-7 | SMS / OTP | `SmsProvider` interface; `LoggingSmsProvider` locally (OTP printed to the log in `local` only) | D-24 still open |
| W-8 | Routing | `RoutingProvider` interface; OSRM container with an Ethiopia/Addis OSM extract locally; straight-line fallback clearly labelled | D-23 |
| W-9 | Mobile maps | Spike both **MapLibre React Native** (OSM tiles) and **react-native-maps** in M0 on an Android dev build; pick one and record it | D-23; maps need a dev build, not Expo Go |
| W-10 | Admin web maps | MapLibre GL JS | Same tiles/geometry as mobile |
| W-11 | Object storage | **SeaweedFS** S3 gateway locally (MinIO stopped publishing images), S3-compatible API everywhere, pre-signed URLs | TDR §4 |
| W-12 | Push | Expo push service behind `PushProvider` (payloads carry no personal data) | TDR §4, §20.3 |
| W-13 | Mobile data layer | TanStack Query, `expo-secure-store` for tokens, i18n with AM/EN catalogues, `jest-expo` for unit tests | TDR §17 |
| W-14 | One mobile app, two roles | Route groups `(auth)`, `(passenger)`, `(driver)`; driver tabs appear only when `/v1/me` capabilities allow. Figma's driver screens become the `(driver)` group | TDR §17 |
| W-16 | Database version | PostgreSQL **18** + PostGIS 3.6 | Open-source jOOQ supports only the latest PostgreSQL; hosting (D-25) must offer 18 |
| W-17 | Dev preview sign-in | `__DEV__`-only "Developer preview" buttons and `…/--/welcome?dev=passenger\|driver&lang=am\|en` deep link until OTP sign-in (M1) | Removed when M1 lands |
| W-15 | Seed data | Dev-only seed (Ayat, CMC, Megenagna, Meskel Sq., Bole, Summit, Piassa; routes R-12/R-07/R-15/R-03) with **sample** coordinates, loaded by a `local` profile, never in production | Real gazetteer comes from Phase 0 (D-02) |

## 4. Target repository layout

```text
condo-ride/
├── IMPLEMENTATION_PLAN.md      this file
├── CLAUDE.md                   pointers + conventions for agent sessions
├── docs/                       contracts (PRD, TDR, DB, API, payments, regulatory, roadmap)
├── api/openapi.json            generated, checked in, diffed in CI
├── infra/
│   ├── docker-compose.yml      postgis, redis, seaweedfs (S3), osrm
│   └── osrm/                   extract download + preprocessing script
├── condo-backend-api/          Spring Boot modular monolith (com.condoride.api.<module>)
├── condo-mobile/               Expo app: passenger + driver
├── condo-admin/                Next.js staff console (new)
├── condo-website/              Next.js public site
└── .github/workflows/          backend, mobile, admin, website pipelines
```

## 5. Definition of done (every slice)

- [ ] Flyway migration reviewed: constraints, `CHECK` state lists, indexes from DB design.
- [ ] Application service owns the transaction, authorisation and ownership checks (no IDOR).
- [ ] Endpoint matches the API spec (paths, RFC 9457 errors, idempotency, money object, cursor paging) and appears in `api/openapi.json`.
- [ ] Unit tests for rules/state machines; integration tests (Testcontainers PostGIS + Redis) for SQL, locking and events.
- [ ] Client screen matches its Figma frame, in English **and** Amharic, with loading, empty and error states.
- [ ] No secrets, OTPs, tokens or full phone numbers in logs.
- [ ] Contract docs updated in the same change if behaviour differs.
- [ ] Backend `./mvnw verify`, mobile `tsc` + lint + tests, web `lint` + `build` all green.

---

## 6. Milestones

Order follows the roadmap (cash first, then digital). Each milestone ends with a demo I can run locally.
Figma screen IDs are in brackets.

### M0 — Foundations

**Infra**
- [x] `infra/docker-compose.yml`: PostgreSQL 18 + PostGIS 3.6 (native arm64), Redis 8, SeaweedFS S3, OSRM (profile `routing`).
- [x] `infra/osrm/prepare.sh`: download the Ethiopia OSM extract, run `osrm-extract/partition/customize` (whole country: 1 GB, 0.7 GB RAM, so no clipping needed). Ayat → Megenagna: 13.0 km / 11.7 min.

**Backend**
- [x] JDK 25 toolchain; `application.yaml` with `local`, `test`, `staging`, `prod` profiles; secrets only from the environment.
- [x] Flyway V1 extensions + schemas, V2 `platform.event_publication` / `processed_events` / `idempotency_records`, V3 Quartz, V4 `admin.feature_flags` (seeded).
- [x] jOOQ codegen (W-3) + JTS binding (W-4), round-trip tested against PostGIS.
- [x] Module package skeleton for all 17 MVP modules (TDR §6.1/§6.2) + Modulith/ArchUnit verification test (W-2).
- [x] Shared kernel: UUIDv7 ids, `Money`, `Clock`, correlation-ID filter, RFC 9457 problem handler with error codes (API §4), idempotency filter, cursor pagination, JSON logging with redaction.
- [x] Outbox publisher + idempotent consumer base; Quartz clustered JDBC store in the `quartz` schema.
- [x] OpenAPI export to `api/openapi.json`; Actuator health/readiness. Plus `GET /v1/app-config` (client-visible flags, versions, emergency numbers).

**Mobile**
- [x] `app.json`: name "Condo Ride", scheme `condoride`, teal splash/icon placeholders; remove template screens.
- [x] Theme tokens from Figma (colours, type scale, radii, shadows); base components: Button, Chip, Card, Avatar, SeatIndicator, StatusPill, RouteLine, Plate, ListRow, EmptyState. (BottomSheet and Toggle move to M3/M1 where first used.)
- [x] Route groups `(auth)` / `(passenger)` / `(driver)` with placeholder tabs (Home, My Rides, Alerts, Account / Today, Trips, Earnings, Account).
- [ ] i18n (AM/EN) done and checked on iOS; **Ethiopic font check on Android still open** (no emulator).
- [x] **Ethiopian time + calendar utility** with reference-date tests (TDR §17).
- [x] API client generation script + TanStack Query provider + secure token storage.
- [ ] Map spike (W-9) on an Android dev build → decision recorded. **Blocked:** no Android emulator on this machine (install the emulator via Android Studio, or use a device).

**Web**
- [x] Scaffold `condo-admin` (Next.js 16.5, Tailwind 4, same tokens): sidebar shell from [A01].
- [x] `condo-website`: tokens + layout shell.

**CI**
- [ ] GitHub Actions: backend verify (Testcontainers), jOOQ drift, OpenAPI diff, mobile typecheck/lint/test + API types drift, admin + website lint/typecheck/build. **Written; green only after the first push.**

**Done when:** `docker compose up` + `./mvnw verify` pass; the app boots with the brand theme and an AM/EN toggle; time-utility tests pass; CI is green.

### M1 — Identity and reference data

**Backend**
- [ ] `identity`: OTP challenges (hashed code, 5 min expiry, 5 attempts), Redis rate limits per phone/device/IP, user creation on first verify, JWT issue (W-6), refresh rotation + reuse detection, logout, `/v1/me` with roles + capabilities, devices, consents, `/v1/app-config`.
- [ ] Staff realm: email + password + TOTP MFA, staff roles/scopes, `admin.audit_logs` on every admin mutation.
- [ ] `geo`: communities, places (`HUB|LANDMARK|DESTINATION|STOP`), aliases with trigram search (AM/EN/transliteration), pickup zones, routes → versions → ordered locations with pickup/drop-off permissions and offsets (`ST_LineLocatePoint`), reverse-route link, hub-compliance flag.
- [ ] `RoutingProvider` + OSRM adapter (route geometry, duration, matrix) with timeouts and the labelled fallback.
- [ ] Public read APIs: `/v1/communities`, `/v1/places`, `/v1/pickup-zones`, `/v1/routes`, `/v1/routes/{id}/locations`, `/v1/vehicle-categories`.
- [ ] Admin CRUD for communities, places, zones, routes/versions/locations.
- [ ] Dev seed (W-15).

**Mobile**
- [ ] [P01] Welcome (language picker), [P02] phone + OTP with resend timer, token refresh interceptor, sign-out.
- [ ] Profile settings: language, time display (Ethiopian/international), calendar.

**Admin**
- [ ] Staff login + MFA enrolment.
- [ ] [A03] Routes & stops editor: route list, MapLibre map with stops and pickup radius, ordered stop table (drag to reorder), service hours. (Pricing panel is wired in M3.)

**Tests:** OTP expiry/attempts/rate limit; refresh-token reuse revokes the family; place search finds Amharic and transliterated names; route offsets increase along the route.
**Done when:** a user signs in by OTP in Amharic or English; an admin creates a directional route with ordered stops (AC per roadmap M1).

### M2 — Drivers, vehicles and verification

**Backend**
- [ ] `driver`: application `{operatorType}`, profile, verification case state machine (TDR §8.6), document metadata + pre-signed upload/submit (MinIO), expiry dates, field-level encryption for licence/ID numbers with keyed hashes.
- [ ] `fleet`: vehicle categories, vehicles, owner authorisation, approved capacity.
- [ ] Daily document-expiry job → reminders and suspension; status history rows.
- [ ] Capabilities (`CAN_PUBLISH_RIDES`, …) computed server-side and returned by `/v1/me`.
- [ ] Admin: driver queue, review, request changes, approve/reject, suspend; vehicle approval.

**Mobile**
- [ ] Entry from [P15] "Drive with Condo Ride" → application steps (personal, licence, vehicle, libre, insurance, photos) with camera/image picker.
- [ ] [D01] Application status with per-step state and re-upload.
- [ ] Role switch: driver tabs appear once approved.

**Admin**
- [ ] [A02] Driver approvals: queue tabs, application detail, documents with signed previews, reviewer note, request info / reject / approve (approve disabled until all documents are verified).

**Done when:** AC-22 passes — an officer approves a driver and a vehicle end to end, and the approved driver sees driver tabs.

### M3 — Rides, Browse, booking and segment inventory (cash)

Split into three slices; each is demoable.

**M3a — Fares, ride publishing, schedules**
- [ ] `pricing`: fare tables (draft → approve → activate), distance rule (minimum + per km), fixed fare per route section, doorstep surcharge, rounding; fare quotes with lines, rule versions and 10-min expiry.
- [ ] Admin [A03] pricing panel wired to fare tables (minimum + distance / fixed fare, preview of full-route fare).
- [ ] `ride`: publish on a route version (TDR §8.1 preconditions), ride stops with planned times, **segment generation**, service locations, en-route and doorstep toggles.
- [ ] Recurring schedules + hourly Quartz generation (idempotent on `(schedule_id, occurrence_date)`).
- [ ] Driver earnings estimate endpoint.
- [ ] Mobile [D03] Publish a trip, [D02] Today (next trip card, later trips; peak banner placeholder until M5).

**M3b — Browse, ride details, cash booking, cancellation**
- [ ] `demand`/search: candidate SQL (TDR §9.4) with tabs (NEW, SCHEDULED, DEPARTING_SOON, ON_THE_WAY, AVAILABLE_SEATS), default ranking, place resolution by walking radius (§9.2).
- [ ] `/v1/rides/{id}`, `/stops`, `/v1/routes/{id}/timeline`.
- [ ] `booking`: **atomic multi-segment reservation** (§10.1), release exactly once (§10.2), duplicate guard, idempotency; cash booking → `CONFIRMED`; hold-expiry job (30 s, `SKIP LOCKED`); cancellation preview token + cancel with policy.
- [ ] Mobile [P03] Home (map, Where to?, departing soon), [P04] Search, [P05] Results, [P06] Ride details (pickup at stop vs block), [P07] Confirm (cash only for now), [P08] Booking confirmed (code + QR), [P13] My Rides.
- [ ] **Concurrency tests:** N threads racing for the last seat on overlapping segments → no overbooking; non-overlapping sections reuse the same seat.

**M3c — Ride lifecycle, manifest, boarding, live tracking, en-route**
- [ ] Ready / start / events (board, no-show, drop-off, cash collected) / complete / cancel / not-operated transitions with history + outbox.
- [ ] Manifest with Ed25519-signed QR payload + PIN; offline queue on the driver app with replay via idempotency keys.
- [ ] Driver location batches → Redis latest + sampled trail; WebSocket `/topic/rides/{id}/location` with authorised subscriptions; polling fallback `/v1/rides/{id}/live`.
- [ ] ETA recompute while `IN_PROGRESS`; waiting time per stop.
- [ ] En-route booking (TDR §8.3): reachability + detour checks, `PENDING_DRIVER_APPROVAL`, accept/reject, 15 s response-deadline job.
- [ ] Mobile driver: [D04] Manifest, [D05] Navigation (in-app map + next stop + en-route toast; hand-off to external turn-by-turn), [D06] Stop check-in (grace timer, PIN/QR verify, no-show after grace).
- [ ] Mobile passenger: [P09] Live tracking (ETA, leave-now, driver waits until), [P10] On trip, [P11] Rate & receipt, [P12] En-route booking.
- [ ] Admin [A01] first cut: live map + rides by status (KPIs and charts filled in M7).

**Done when:** AC-01–04, AC-10, AC-21, AC-24, AC-28, AC-29 pass; a full cash trip runs locally: publish → book → board offline → en-route join → complete.

### M4 — Cash commission control

- [ ] `ledger`: accounts, journals, postings (append-only, triggers), materialised balances, invariant checks.
- [ ] `settlement`: ride earnings and commission liability at completion (J4), cash position with both thresholds, enforcement locked inside cash booking confirmation, FIFO allocation.
- [ ] Driver wallet API + mobile [D07] Earnings (week chart, breakdown, payout card shows "manual" until M6).
- [ ] Admin finance pages (liabilities, cash positions, overrides through dual-control approvals) — **design in Figma first**.
- [ ] Nightly invariant job + soak test with simulated rides.

**Done when:** AC-12, AC-13, AC-14 pass and the invariants hold through a soak run.

### M5 — Smart search, route alerts, peak hours, notifications

- [ ] `notification`: templates keyed by (event, channel, language), inbox, Expo push adapter, SMS fallback rules, delivery records.
- [ ] Smart search ranking with `reasons[]` / `tradeOffs[]` and versioned weights (§9.5).
- [ ] Route alerts: saved routes with windows/days, matching on `RidePublished` + 1-min catch-up, dedup (§9.6–9.7); mobile [P14] Alerts and the push in [P12].
- [ ] Peak-hour config per route (admin) → [P03] peak pill, [D02] demand prompt, quick rebook.
- [ ] Recurring seat bookings ("Repeat on weekdays" in [P04]), skips, pause.
- [ ] Reminders and "leave now" alerts from walk time ([P08] toggle).

**Done when:** AC-05–07, AC-09, AC-25, AC-27, AC-29, AC-30, AC-33 pass.

### M6 — Digital payments, deposits, payouts *(blocked on merchant sandboxes — see §7)*

- [ ] `PaymentProvider` port; payment intents and state machine (TDR §8.4); webhook endpoints with verification; polling job; late-success handling.
- [ ] Chapa adapter first (driver deposits + direct settlement, then passenger telebirr checkout, refunds, transfers); then ArifPay.
- [ ] Mobile [P07] telebirr / CBE Birr options, "waiting for confirmation" state, [P15] wallet card; driver deposits and payout destination with OTP step-up.
- [ ] Payout batches with approval; reconciliation imports and exception queue (admin; design in Figma first).

**Done when:** AC-10, AC-15, AC-18 pass in sandbox; a small live-money test is run by the founder.

### M7 — Rewards, safety, analytics, public website

- [ ] Safety: SOS (→ safety desk + trusted contacts), incidents, support cases, trip-share links + `condo-website` share page `/t/{token}`.
- [ ] Ratings aggregation into reliability; driver reward programmes (both types), commission waivers, budgets; passenger cashback and referrals.
- [ ] Admin [A01] full: KPIs, bookings-by-hour peak chart, route performance table, delay alerts; directional demand/supply and unfulfilled-alert reports; regulatory exports.
- [ ] `condo-website` [W01] landing, driver recruitment, terms/privacy (AM/EN), payment-return page.

**Done when:** AC-16, AC-17, AC-21, AC-26, AC-30 pass.

### M8 — Hardening and pilot readiness

- [ ] Authorisation/IDOR test suite; rate-limit tests; dependency scanning and SAST in CI.
- [ ] Load test at simulated morning peak (search, booking bursts, location ingestion).
- [ ] Low-end Android pass (performance, offline boarding in airplane mode, SMS fallback).
- [ ] Backup/restore drill; runbooks; staging deployment on Ethiopian hosting (D-25).
- [ ] Pen test against INSA requirements (D-27) — external.

**Done when:** TDR §27 checklist is complete.

---

## 7. What I need from the founder (blockers by milestone)

| Needed for | Item |
|---|---|
| M0 | OK to install JDK 25; OK for a separate `condo-admin` app (W-1); a GitHub remote for CI |
| M0 (map spike) | An Android phone or emulator for a dev build; later Google Maps API key **only if** react-native-maps wins |
| M1 | SMS aggregator choice + test account (D-24) — until then OTP is logged locally |
| M1/M3 | Pilot gazetteer: real hub/stop coordinates and route list (D-02) — until then sample seed data |
| M3 | Fare values, cancellation/no-show/wait values (D-09, D-10) — until then the PRD defaults |
| M4 | Commission rate and cash-limit thresholds (D-09, D-28) |
| M6 | Chapa and ArifPay sandbox keys and webhook secrets (D-08) |
| M8 | Ethiopian hosting account (D-25); Apple/Google developer + Expo/EAS accounts for store builds |
| Any | Figma review of the 26 screens; new screens I design for finance/support/settings |

## 8. Screens still to design in Figma before they are built

- Passenger: cancellation flow with fee preview, payment "waiting for telebirr" state, receipt detail, saved places editor, recurring commute management, support case chat, SOS confirmation, empty/error/offline states, Amharic versions of key screens.
- Driver: vehicle & documents management, trip history list, cash collection prompt at drop-off, deposits/settlement payment, payout destination.
- Admin: bookings, passengers, payments & payouts, reconciliation exceptions, liabilities & cash positions, approvals inbox, pricing/fare tables, peak hours & alerts, support/incidents/SOS, settings & feature flags, audit log.
- Website: driver requirements page, terms/privacy, trip-share page, payment-return page.

## 9. Main risks

| Risk | Mitigation |
|---|---|
| New framework versions break remembered APIs | Read versioned docs first (AGENTS.md); pin versions; small spikes before adoption |
| Spring Modulith / springdoc / jOOQ codegen not yet compatible with Boot 4.2 | Resolved in M0: all three work |
| PostGIS / OSRM images on arm64 | Use multi-arch images or emulation; CI runs on amd64 anyway |
| Segment-inventory race conditions | Locking order fixed by `seq`; N-thread integration tests in M3b before any UI work depends on it |
| Maps cost and quality in Addis | W-9 spike; OSM + self-hosted OSRM; degraded labelled ETAs |
| Payments blocked by onboarding | Cash-first plan; M6 isolated behind the `PaymentProvider` port |

---

## Session log

- **2026-12-24** — Plan created from docs v3.0 and the Figma designs. Nothing implemented yet. Next: M0 prerequisites (JDK 25), then `infra/docker-compose.yml`.
- **2026-12-24 (M0)** — Foundations built (see §2). Decisions: W-2 Modulith adopted, W-3 generated code committed, W-11 SeaweedFS, W-16 PostgreSQL 18, W-17 dev preview sign-in. Contracts updated: DB design §15 (event_publication, idempotency_records, feature_flags), TDR §4 + §11.1, API §1.4/§1.5/§2.1/§4. Found and fixed during the simulator run: an i18n setter loop (setters now stable and no-op on unchanged values). **Open in M0:** W-9 map spike and Android Ethiopic check (need an Android emulator), first CI run (needs a push), Amharic catalogue review by a native speaker (mobile `src/i18n/am.ts`; backend `messages_am` not written yet, so problem texts fall back to English). Next: M1 identity (OTP, JWT, `/v1/me`) once the open M0 items are cleared or explicitly deferred.
