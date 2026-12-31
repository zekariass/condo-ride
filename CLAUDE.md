# Condo Ride — notes for agent sessions

Route-based, schedule-first ride sharing for condominium communities in Addis Ababa. Passengers book ahead, or join a ride that has already started if seats are free going their way and the driver accepts. Not a taxi-hailing app.

## Start here

1. Read `IMPLEMENTATION_PLAN.md` and continue from the first unchecked task of the current milestone.
2. The contracts are in `docs/` (PRD, technical design, database, API, payments). Keep code and docs in step in the same change.
3. UI comes from Figma file `JF5ua71Lp0QpCaSaQte2sj` (pages: Passenger P01–P16, Driver D01–D07, Admin Console A00a–A03 + W01; a/b suffixes are states). Design missing screens there before building them. Build the approved frames as they are drawn: a simpler variant only after the founder agreed to it (plan, milestone MU).

## Apps

| Path | Stack | Commands |
|---|---|---|
| `condo-backend-api` | Spring Boot 4.2, Java 25, jOOQ, Flyway, PostGIS 18, Quartz, Redis, Spring Modulith | `./mvnw verify` (needs Docker); run: `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` → http://localhost:8095 (Swagger at `/swagger-ui.html`); after a migration: `scripts/jooq-codegen.sh` and commit `src/main/jooq`; after adding an endpoint: decide who may call it, `ENDPOINT_ACCESS=write ./mvnw test -Dtest=EndpointAccessTests`, and read the diff of `src/test/resources/endpoint-access.txt` |
| `condo-mobile` | Expo SDK 58, Expo Router, RN 0.88 — read its `AGENTS.md` first | development build (the map is native: no Expo Go), once per simulator and after native changes: `scripts/ios-dev-build.sh <udid>`; then `npx expo start --dev-client --port 8085`, `npm run typecheck`, `npm run lint`, `npm test`; after an API change: `npm run api:types` |
| `condo-admin` | Next.js 16.5 staff console — read `condo-website/AGENTS.md` (same Next version) | `npm run dev` (port 3100), `npm run lint`, `npm run typecheck`, `npm run build`; after an API change: `npm run api:types` |
| `condo-website` | Next.js 16.5 public site — read its `AGENTS.md` first | same as admin (`npm run dev -- --port 3101`), `npm test`; calls the API from the browser and its server; settings and where the texts are: `README.md` (terms and privacy: `lib/legal`, versions also in the API's `application.yaml`) |
| `infra` | docker-compose: PostGIS 18 (55432), Redis (56379), SeaweedFS S3 (58333), OSRM (55000, profile `routing`) | `docker compose -f infra/docker-compose.yml up -d`; OSRM: `infra/osrm/prepare.sh` once, then `--profile routing up -d`; security scans as in CI: `infra/security/scan.sh [dependencies\|code\|secrets]`; load test with a database of its own (port 55434, API on 8096; only meaningful on a quiet machine): `infra/load/run.sh`, `SCALE=0.2` for less; restore drill (own containers, API on 8097): `infra/backup/drill.sh`; the server (staging, production): `infra/deploy/README.md`, and after a change there `infra/deploy/rehearse.sh` (all of it on this machine, ports 8443 and 8880, about 6 GB; `BUILT=1` without building the images again) |

## Local machine

- JDK 25 is keg-only: `export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home` before `./mvnw`.
- Other projects on this machine use ports 8080, 8090, 3000, 8081–8084, 5432, 6379, 8333; keep to the ports above. Stop only processes you started.
- Simulator checks without tapping (dev builds only; with the API running under the `local` profile): connect the app to Metro with `xcrun simctl openurl <udid> "exp+condo-ride://expo-development-client/?url=http%3A%2F%2F<lan-ip>%3A8085"`; every `…/--/<path>` below is then `condoride://<path>`; sign in with `condoride://phone?phone=0911234567` (the code is read from the dev SMS inbox; open it once the app is running, since a cold start drops the query); driver onboarding with sample data (signed in, dev builds only): `…/--/drive?fixture=<new|started|documents|ready|review|changes|approved|expired|blocked|shared|rejected|off>&lang=am`; `then=drive` or `then=ride` switches between driver and passenger mode. Driver money with sample data: `…/--/driving/commission?money=<fine|near|paused|prepaid|none|off>` (all link parameters: `src/dev/trips-fixture.ts`). Messages and route alerts: `…/--/messages?alerts=<some|none|failed|off>` (`src/dev/messages-fixture.ts`); peak hours and quick rebook on Home: `…/--/riding/ride/tomorrow?rides=fresh&tab=home`; the driver's demand card: `…/--/driving/publish?trips=busy&tab=today`; repeating bookings: `…/--/riding/repeat/work?repeats=<some|none|full|offline|off>` (`src/dev/repeat-answers.ts`); emergency and trusted contacts, in both modes: `…/--/safety/emergency?ride=aboard&safety=<some|none|full|unseen|offline|refused|down|off>&press=<sos|safe>` and `…/--/safety/contacts?safety=…&open=<add|remove>` (`src/dev/safety-fixture.ts`); calls and chat: `…/--/chat/any?chat=<some|early|over|lost|quick|down|off>&press=send`, and with a trip of the driver open `…/--/driving/chats/run?chat=some` (`src/dev/contact-fixture.ts`); help, in both modes: `…/--/help?support=<some|none|quick|full|lost|down|off>`, `…/--/help/new?topic=UNSAFE_DRIVING&support=…&press=send` and `…/--/help/<answered|waiting|closed|over>?support=some` (`src/dev/support-fixture.ts`); rewards: `…/--/driving/rewards?rewards=<some|many|none|down|off>`, `…/--/driving/commission?money=rewards` and `…/--/riding/credit?credit=<some|new|entered|cashback|none|down|off>` (`src/dev/reward-answers.ts`); your data: `…/--/my-data?data=<free|full|down|off>&press=copy` and `…/--/my-data/delete?data=<free|credit|open|late>&press=delete`, which signs out (`src/dev/my-data-fixture.ts`); pushes of the `local` profile: `GET /dev/v1/push-inbox?phone=`. Several simulators may be booted for other projects: target the UDID, not `booted`. Home shows rides near the passenger: `xcrun simctl location <udid> set 9.0195,38.8745` and `simctl privacy <udid> grant location et.condoride.app`.
- Metro can miss file changes here. If its log says "Could not confirm … is being watched", restart it with `--clear` before trusting what the simulator shows. The console's dev server can miss them too (old styles, or 404 for a page that exists): stop it, delete the generated `condo-admin/.next/dev` and start it again.

## Rules

- No instant matching, flexible destinations, driver fare adjustment or driver dispatch. Joining a started ride is not instant matching: it is core MVP, always needs the driver's acceptance, and is never auto-added (TDR §8.3).
- Modular monolith; jOOQ only (no JPA); one schema per module; cross-module calls via application services or events.
- Money in santim (`bigint`) + currency; UTC timestamps; Ethiopian time only for display.
- Seat inventory is per segment with the locking algorithm in technical design §10.
- Idempotency keys on (I) endpoints; transactional outbox for side effects.
- Never log OTPs, tokens, full phone numbers, ID or payout account numbers.
- Commit only when the user asks; never push without being asked.
