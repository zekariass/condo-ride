# Condo Ride — Runbooks

**Version:** 1.0 · **Date:** 2026-12-27 · For whoever keeps the service running. What to do, in the order to do it, when something breaks. How things work is in the [technical design](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md); this document links to it. How the server is set up, and its commands: [infra/deploy](../infra/deploy/README.md). Commands below run in that folder on the server.

Names, telephone numbers and addresses in *[brackets]* are open until the hosting (`D-25`) and the safety desk (`D-20`) are decided. Fill them in before the pilot; the pilot does not start with a bracket in §1.

## 1. Who and where

| | |
|---|---|
| On call (technical) | *[name, telephone; second person]* |
| Safety desk | *[name, telephone, hours]*; the numbers in `CONDO_SAFETY_DESK_PHONES` get an SMS for each call for help |
| Finance | *[name]* |
| Data protection officer | *[name]* |
| Hosting provider | *[support number, contract number]* |
| Where secrets are kept | *[secret manager]*; a sealed copy of the keys marked **K** in §5 *[place outside the data centre]* |

**What is urgent.** A call for help that nobody took, passengers or drivers who cannot use the app, wrong money, a leak of personal data: at once, day or night. Everything else: the next working day.

## 2. First look

1. `docker compose ps`: every part, and whether it is healthy. From outside only `https://api.<domain>/actuator/health/readiness` answers.
2. The charts and the log in Grafana (how to get there: [infra/deploy](../infra/deploy/README.md)).
3. The log, from the time it began. Every problem that a user sees carries a `correlationId`; the log line has the same one.
4. What changed last: a release (`deployments.log`), a rule in the console (Settings > Audit log), the provider.

Log lines that the monitoring alerts on (`infra/deploy/monitoring/log-alerts.yml`; a new line here goes there too, and into `rehearse.sh`). It also alerts on what numbers show: no or only one API instance, many errors, slow answers, a full disk, database, Redis, the log archive, a missing backup, a certificate that ends, and what the API says about itself (second table; all in `alerts.yml`).

| Line | Meaning | Go to |
|---|---|---|
| starts with `SOS:` | Somebody calls for help | §3 |
| `Text … of call for help … given up` | An SMS about a call for help did not go out | §3: call the contacts and the desk by telephone |
| `No database connection within the time allowed` | More requests than the database serves; people get `503` | §6 |
| `Redis failed` | Redis is gone; sign-in is closed, rides go on | §7 |
| `Finance check … failed` | The books do not agree | §10 |
| `Object storage failed` | Documents and photos cannot be opened or uploaded | §8 |
| `Messages by SMS have reached the ceiling of the platform` | Far more SMS than expected; the rest waits | §9 |
| `The push credentials of the Expo project are wrong` | No push notifications at all | §9 |
| `was not erased; it will be tried again`, or `cannot be erased yet` for more than a week | A person who deleted the account is still in our data | The line says why. Money or a trip that is still open: settle it in the console. Everything else is a defect |
| `Unhandled exception` | A defect: report it with the `correlationId` | |

| Alert on a number of the API | Meaning | What to do |
|---|---|---|
| `EventsWait` | An event has waited for more than 10 minutes; what should follow a booking or a ride does not happen (messages, books) | It is tried again every minute. The log names the listener that fails: a defect, unless the database or Redis is in trouble |
| `JobsStopped` | No job runs: seats stay held, messages wait, rides do not get ready | `docker compose restart api-1`, wait until it is healthy, then `api-2`. Nothing is lost; the jobs catch up |
| `JobFails` | One job fails again and again | The log line after `threw an` says why: a defect |
| `SeatsNotReleased` | Requests whose time is over still hold seats | As `JobsStopped`; if the jobs run, the log says `Could not expire holds of ride` |
| `MessagesLate`, `SmsFails` | Pushes or SMS do not go out | §9 |
| `PaymentNeedsALook`, `WebhooksRefused` | A payment that does not add up, or webhooks with a wrong signature | §14 |
| `RideNotEnded` | A ride is on its way long after its planned arrival | Console, Rides: call the driver. Usually the button was forgotten |

## 3. The app or the console is down, and somebody may need help

People in a car matter first.

1. Tell the safety desk **by telephone** that calls for help from the app may not arrive. They answer the emergency number of the company, and tell drivers under way.
2. The app itself always shows 991 (police), 907 and 939 (ambulance, fire); these calls do not need us.
3. After it works again, open the console's safety page and take every call that waits. A phone repeats its call every few seconds until the server has it, so late calls arrive by themselves.

## 4. The database is lost, or somebody destroyed data

**What there must be** (technical design §23): a full backup each night and the write-ahead log archived all the time, on another machine in Ethiopia (REG-08), encrypted, kept 30 days. With `archive_timeout=60` a dead server takes at most the last minute with it. [pgBackRest](https://pgbackrest.org) does all of this in `infra/deploy` (`docker compose exec -u postgres postgres pgbackrest info` lists the backups); a provider's managed PostgreSQL with point-in-time recovery is as good.

**Restore.** `./restore.sh "<moment>"` does steps 3 and 4 and says how to do step 5.

1. **Stop the API** (all instances: `docker compose stop api-1 api-2`). Whatever is written from now on would be lost. Tell the safety desk (§3).
2. **Choose the moment.** The server died: the latest possible. Somebody destroyed data: one second before it. The audit log and the API's log say when.
3. **Restore beside the old database, never over it**, to that moment (`recovery_target_time`, `recovery_target_action=promote`). Keep the old one until everything is checked: what was written after the moment can only be read there.
4. **Check** the new one. Every number must be 0:
   `psql … < infra/backup/verify.sql` and `psql … < infra/load/check.sql`.
5. **Point the API at it** (`POSTGRES_VOLUME`, as `restore.sh` says, and `./deploy.sh`), and sign in to the console: open a trip, a driver with documents, and run the finance checks (Payments > Checks).
6. Tell the safety desk.
7. **Afterwards:** compare with the old database what happened between the moment and the stop, above all bookings, cash collected and settlements. Finance enters missing transfers again. Passengers whose booking is gone get a call from support. If personal data was lost for good or seen by others, also §11.

Accounts that were erased after the chosen moment come back with a restore, and the daily job erases them again by itself. Only a deletion that was asked for after that moment is lost: that person has to ask again.

Sign-ins survive a restore only up to the chosen moment: phones that renewed their session later are signed out and ask for a code again.

**Rehearse it every month**, and write down the date and the minutes it took. `infra/backup/drill.sh` plays the whole day on a developer's machine: a backup, bookings that go on, a deleted table, a dead server, the restore, all checks, and the API on top. It proves the method and the checks. It does not prove the real backups: once a month, restore the newest real one with `./restore.sh`, which checks it as in step 4.

| Date | What | Database | Lost | Back after |
|---|---|---|---|---|
| 2026-12-27 | `drill.sh` on a developer's machine, 1.2 million rows deleted, then the server killed | 878 MB, sample data without money | nothing before the chosen second | 16 s (database), 37 s (API) |
| 2026-12-30 | `infra/deploy/rehearse.sh` on a developer's machine: restore from the backup machine to a chosen moment, the switch to it, then a second restore | 38 MB, almost empty | nothing before the chosen moment | 10–17 s (database); with a real amount of data longer |

## 5. Keys and passwords

All come from the environment (`application.yaml` names them). **K** = cannot be made again; without it, a backup is worth less than you think.

| Secret | If it is lost | If somebody else has it |
|---|---|---|
| `CONDO_DATA_ENCRYPTION_KEY` **K** | ID and licence numbers, boarding PINs and stored answers can never be read again. Drivers must enter their documents anew | A breach (§11). There is no tool yet that encrypts everything with a new key; it has to be written first |
| `CONDO_JWT_SIGNING_JWK` | Make a new one. Phones get new access by themselves within minutes | Replace it **at once**: whoever has it can be anybody. Then check the audit log |
| `CONDO_OTP_PEPPER` | Make a new one. Codes on their way stop working; people ask for another | Replace it |
| `CONDO_BOARDING_SIGNING_KEY` | Make a new one. QR codes already on phones stop working; the PIN still does | Replace it: false QR codes would be accepted |
| `CONDO_METRICS_TOKEN` | Make a new one, `./deploy.sh`. Until then the charts of the API stand still | Replace it. It opens numbers only, no personal data |
| `CONDO_DB_PASSWORD`, `CONDO_S3_*`, `CONDO_EXPO_ACCESS_TOKEN`, SMS provider | Make a new one at the provider | Replace it, then read the provider's access log; probably a breach (§11) |

A member of staff leaves, or loses the phone with the authenticator: console, Settings > Staff. Disabling an account ends its sessions at once.

## 6. The database is slow, or people get "try again shortly"

A request waits 5 s for a database connection and is then answered `503`. The phone may try again; nothing was done twice.

1. Is it more traffic than usual, or one address? The proxy refuses more than 100 requests a second from one address (`proxy/routes.yml`; a change counts as soon as it is saved).
2. In PostgreSQL: `SELECT pid, now() - query_start AS since, state, wait_event_type, left(query, 100) FROM pg_stat_activity WHERE state <> 'idle' ORDER BY since DESC;`. One query that blocks the others: `SELECT pg_cancel_backend(pid)`.
3. Disk full? Free space first; PostgreSQL stops when it cannot write its log. A failing archive (§4) also fills the disk: `SELECT * FROM pg_stat_archiver`.
4. More instances of the API do **not** help when the database is the limit; each one brings 20 more connections (`CONDO_DB_POOL_SIZE`). `max_connections` must be larger than all pools together.

## 7. Redis is gone

Nothing is lost: Redis holds only counters and messages in flight.

- **Goes on, uncounted:** search, booking, boarding, driver positions, calls for help, staying signed in.
- **Closed (`503`):** new sign-in codes and signing in to the console, because without the counters anybody could guess codes or send SMS at our cost. Staff who are signed in stay signed in.
- **Slower:** live positions reach the phones when they next ask, not at once.

Start Redis again; the API connects by itself. No order to follow, no data to restore.

## 8. The object storage is gone

Documents, photos and transfer receipts cannot be opened or uploaded; new drivers cannot finish their application. Rides and bookings go on. The files need a backup of their own, daily, kept as long as that of the database: a driver's document that is in the database but not in the storage cannot be checked by anybody. After a restore, compare a few drivers in the console.

## 9. Messages do not arrive

- **SMS:** the provider's status and our credit there first. While it fails, nobody can sign in anew; those who are signed in notice nothing. Messages wait and are tried again.
- **Push:** important messages go by SMS when a push cannot be delivered. Wrong credentials: *[Expo account]*.
- **The ceiling** (`condoride.notification.*`) stops a defect or an attack from costing money. Find out why before raising it: console, Reports, and the log.

## 10. The books do not agree

The finance checks run each night and when finance asks (payments document §10). A finding names what differs.

1. Do not correct anything in the database by hand. The ledger only ever grows; a mistake is corrected with another entry.
2. A wrong cash position repairs itself, because it only repeats what the liabilities say. All others need a developer.
3. Until it is understood: make no payouts and record no transfers for the drivers named.

## 11. Personal data was seen, lost or changed by somebody who must not

The law gives **72 hours** from the moment we know (Proclamation 1321/2024, Arts. 43–44; REG-08).

1. Stop it: disable the account, replace the key (§5), close the address. Do not delete logs.
2. A platform admin opens an entry in the console, Settings > Data protection > Breaches: when it was known, what happened, whose data. From here the clock is visible.
3. The data protection officer decides whom to tell and tells them: the authority within 72 hours, the people concerned when it may harm them. If not, the entry says why.
4. Close the entry when the measures are in place.

## 12. A new version

`./deploy.sh <version>` does steps 2 and 3; the version before keeps working until the new one is ready.

1. All checks on GitHub are green, the security scans too.
2. **Migrations first**, as a step of their own. They only go forward, and the old version must work with the new schema: a column is removed one release after nobody uses it.
3. Replace one instance, wait until it is ready, look at the log for five minutes, then the next. An instance that stops finishes what it is doing; phones connect to another.
4. **Back:** `./deploy.sh <version before>`. The schema stays. Only a migration that destroyed data needs §4.
5. The app in the stores updates slowly. An API change must work with versions of the app that are months old, or the minimum version in the API's `application.yaml` (`min-supported-version`) has to be raised, which locks people out until they update; only a trip under way, or within the hour, can still be finished. First make sure that the new version is in both stores and that `APP_STORE_URL` and `PLAY_STORE_URL` are set. Phones keep the answer for five minutes: raising the version, and lowering it again after a mistake, reaches them that much later.

Not in the morning (5:30–9:30) or evening (16:00–20:00) peak, and not on a Friday afternoon.

## 13. New terms or a new privacy policy

Correcting a spelling mistake is not a new version. Anything that changes what people may expect is, and needs counsel first.

1. Choose the first day it applies to people who already have an account. Counsel says how long before that they have to know.
2. In one change: the text in `condo-website/lib/legal/en.ts` and `am.ts`; the version and `APPLIES_FROM` in `versions.ts`; and in the API's `application.yaml` the same version and `terms-change` or `privacy-change` with that day and what changes, in one or two sentences in both languages. The website's test fails if they differ.
3. Deploy (§12). From then on new accounts agree to the new version, and everybody else sees a sheet in the app until they press OK. The app reads this when it starts, so not everybody sees it on the first day.
4. Before the day it applies, count who has not seen it, and decide with counsel whether they get an SMS too:

   ```sql
   SELECT count(*) FROM identity.users u
   WHERE u.status = 'ACTIVE' AND NOT EXISTS (
     SELECT FROM identity.consents c
     WHERE c.user_id = u.id AND c.consent_type = 'TERMS' AND c.document_version = '<version>' AND c.withdrawn_at IS NULL);
   ```

## 14. An online payment does not add up

Only for payments through Chapa or ArifPay; until their adapters are built, none of this can happen. To stop new online payments at once, switch the feature flag `digital_payments` off; payments that have started are still finished.

1. **What it is.** There is no page in the console yet, so a developer reads it:

   ```sql
   SELECT e.created_at, e.exception_type, e.provider, e.reference, i.id, i.payer_user_id, i.amount_minor, i.verified_amount_minor
   FROM payment.reconciliation_exceptions e LEFT JOIN payment.payment_intents i ON i.id = e.payment_intent_id
   WHERE e.status IN ('OPEN', 'INVESTIGATING') ORDER BY e.created_at;
   ```
2. `AMOUNT_MISMATCH`: the provider confirmed another amount than we asked for. Nobody has been given anything for it: a seat is given up when its time is over, a driver still owes. Look the reference up in the provider's dashboard. What really arrived is recorded as a transfer, with a second person (console, Payments), or paid back from the dashboard. Such money is not in the console's list of refunds, which holds only what the server itself owes back.
3. `UNKNOWN_REFERENCE`: the provider signed a message about a payment that is not ours. Usually another system uses the same merchant account, or staging and production share one.
4. When it is done: `UPDATE payment.reconciliation_exceptions SET status = 'RESOLVED', resolution_note = '<what was done, without names>', resolved_at = now() WHERE id = '<id>';`
5. **`WebhooksRefused`:** compare the webhook secret in the provider's dashboard with ours. Meanwhile payments are still found, because the server also asks by itself; they only take longer.
6. **"I paid and nothing happened":** `SELECT status, next_check_at FROM payment.payment_intents WHERE reference = '…'`. The server asks for 72 hours. Later, or if the provider says it was paid and we do not, record the transfer as in 2.
