# Condo Ride — Hand-off

**Date:** 2027-01-02 · For the next developer, or the next agent session, who takes over this repository. It says where things stand and what comes next. How things work is in the documents it links to.

## 1. Where it stands

The cash pilot is built and runs on a developer's machine: passenger and driver app, staff console, public website, server and its deployment. **No real person has used it yet, and it does not run on any server.** What holds up a pilot is mostly not code (§3).

| Part | State |
|---|---|
| Server (`condo-backend-api`) | Milestones M0–M5 and MU are done, M7 except for the final terms; M8 is open where it needs a server or a phone; M6 (online payments): passengers can pay and finance can send refunds, with a test provider only |
| App (`condo-mobile`) | All approved screens, English and Amharic. Tried on iPhone simulators and on an Android 16 emulator, never on a real phone |
| Console (`condo-admin`), website (`condo-website`) | Done for the cash pilot |
| Deployment (`infra/deploy`) | Rehearsed on a laptop, never run on a real server |

## 2. Start here

1. [CLAUDE.md](../CLAUDE.md): commands, ports, how to look at any screen with sample data, and the rules.
2. [IMPLEMENTATION_PLAN.md](../IMPLEMENTATION_PLAN.md): every task with its state, the decisions (§3) and a log of what was done and why.
3. The contracts in this folder ([README](README.md)). Code and contract change together.

To see it run: start the containers, the API with the `local` profile and the app, as in CLAUDE.md. The sign-in code for any number is in the development SMS inbox.

**Four rules that are easy to break:** joining a ride on its way always needs the driver's acceptance; the ledger only grows, mistakes are corrected with another entry; screens are built as drawn in Figma, and missing ones are drawn first; nothing is committed or pushed without the founder's word.

## 3. What only the founder can bring

In the order in which it holds things up. Details: plan §7, [decision register](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md).

| What | Why | Decision |
|---|---|---|
| Permit and legal category; a lawyer for the terms, the privacy policy and the model of the money flows | No real ride without them. The texts are drafts | D-01, D-04 |
| Contract with an SMS provider | Without it nobody can sign in | D-24 |
| Hosting in Ethiopia, a backup machine, a domain | Staging, then production | D-25 |
| A cheap Android phone with an older Android | Speed, camera, battery savers and push cannot be judged on an emulator | — |
| Apple, Google and Expo accounts with push keys | Store builds and push messages | — |
| Real places, routes and fares | What is in the database is sample data | D-02, D-09 |
| Safety desk: who, when, which phones | Calls for help need somebody who answers | D-20 |
| ArifPay merchant account and test key (Chapa's as the second choice) | **Passengers pay online first** (D-35): without it nobody can book, unless cash is switched on | D-08, D-35 |
| A Veritas key, and who runs the service under which terms | Checking drivers' bank transfers automatically (payments §6.5b) | D-35 |
| Counsel's view on prepaid deposits | They are built and switched off | D-06 |
| A native reader for the Amharic | All Amharic texts are drafts | — |
| Penetration test | Likely a condition of the permit | D-27 |

**Changed on 2027-01-02 (D-35):** online payment is the main method, through ArifPay by default or Chapa. Cash is offered only when the platform has switched it on and the driver accepts it for the trip. **Built for passengers:** they can pay online and get money back, behind the switch `digital_payments`, which is off until there is a real provider; and cash has its two switches.

**Cash as an option** [P07e, D03i–D03l, A14]. The platform's switch is on the console's page Rules ("Cash"), **off as delivered**; the driver's is on the form of each trip, also off. Under `local` and in the tests the platform's is on, because nobody can pay online there by default. Code: `CashPayment` in `payment`, `PublishRules` in `ride`; in the app `HowRidersPay` in `publish-form.tsx`. Try it: CLAUDE.md, `pay=`.

- **With cash off and `digital_payments` off, nobody can publish or book.** That is how production starts: it needs the provider, or the founder switches cash on for the pilot.
- Repeating bookings take cash only, so none can be started while cash is off; days already booked stay.

## 4. The last pieces of work: paying online, and refunds

**Passengers pay online.** A passenger books, the seat is held, the page of the provider opens, and the seat is booked when the provider confirms the money. A test provider plays ArifPay.

- **Built:** booking ahead and joining a ride on its way, paying again after a failure, money that comes too late, cancelling with the late fee, what the driver earns when the ride ends, and the app's screens [P07d, P07f–P07h, P12c]. Drivers' deposits and commission are there in the API only. Contract: [payments §5 and §6](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md), [API §3.6 and §3.9a](CONDO_RIDE_API_SPECIFICATION.md). Code: module `payment`; `SeatPayments` and `SeatReceipts` in `booking`; `HeldFares`, `RideSettlements` and `OnlineReceipts` in `settlement`; in the app `pay-booking.tsx` and `riding/paying.ts`.
- **The rule that carries it:** only the provider's own answer to our question makes a payment succeed. Never a webhook, never the page that the person comes back from.
- **Try it:** CLAUDE.md, "Paying online".

**Finance sends money back** [A08e and its dialogs]. The console lists what is owed to passengers (Payments, Refunds). Staff send it at the bank or with telebirr, because ArifPay documents no refund API, and record the transaction number, the day and the receipt; the passenger gets a message. Contract: [payments §6.9](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md), [API §2.9.8](CONDO_RIDE_API_SPECIFICATION.md). Code: `RefundDesk` in `settlement`, `Refunds` in `payment`, in the console `components/payments/refunds.tsx`. Try it: the console with `CONDO_API_MOCK=1` has sample refunds.

**Before `digital_payments` is switched on in production** (today nothing of this shows there):

1. An adapter for the provider (§5).
2. The terms of use have to say it: the draft still reads "You pay the driver in cash. Paying in the app comes later" (`condo-website/lib/legal`, both languages, with a new version, which everybody then accepts again).
3. Payouts, or another way in which drivers get what they earned online.

**Waiting for the founder's word.** Built with an assumption, easy to change:

| Question | Built as |
|---|---|
| Who gets the fee of a late cancellation (D-10) | 50 % of the fare, all of it to the driver, no commission |
| What a passenger pays who paid online and did not come | The whole fare; the driver gets it less the commission |
| Trips and repeating trips published before the driver was asked | They keep the cash they were published with, and take it while the platform has cash on |
| A driver who changes their mind about cash | The choice is made when the trip is published; it cannot be changed afterwards |
| Up to which amount one person may send a refund alone | ETB 1,000 (`condoride.finance.refund-alone-up-to-minor`) |

## 5. What to do next

The order follows D-35. Everything can be built with the test provider; real money needs the keys. The app's screens are drawn and approved; console screens are drawn first.

1. **Payouts** of what drivers earned online (payments §6.7): where the money goes [P15 wallet card], with a code to confirm a change; in the console batches with a second person, and the receipt as for refunds. Design the console screens first.
2. **Drivers pay commission** online [D07f, D07g, D18–D18g] or by bank transfer checked with Veritas [D20–D20d] (payments §6.5b). The wallet has to say which payment is not confirmed yet (D07g).
3. **Repeating bookings paid online**, day by day. They take cash only, so they stop when cash is off.
4. **The adapters:** ArifPay, then Chapa: classes that implement `PaymentProvider`, with settings and secrets (also in `infra/deploy`). Payments §3 marks with U what the documentation leaves open; find out in the sandbox first.
5. Messages when a driver's payment arrives; the console's list of payments that need a look (`payment.reconciliation_exceptions`; until then the query in [runbook §14](CONDO_RIDE_RUNBOOKS.md)); reconciliation with the provider's reports; a nightly check that the fares held in the ledger are those of open bookings.

Later, and only if prepaid balances are cleared (D-06): "Add money" [D07h, D19–D19b]. Apart from payments: route alerts are not looked at again when a driver comes back online during a trip.

**With a phone or a server:** the open boxes of M8 in the plan.

## 6. Good to know

- **The GitHub repository is public.** It holds no secrets (a check looks for them), but it does hold the whole design and the security notes. The founder knows; private is recommended.
- **Every change goes through a pull request.** GitHub runs tests, types, lint, security scans and, for the app, the release bundle of both systems. That last one is there because no release build could be made until 2027-01-01, and no development build had shown it.
- **The access list** `endpoint-access.txt` says who may call each endpoint. A test compares it with the code: read its changes as carefully as code.
- **Small traps:** Metro and the console's development server sometimes miss file changes; the machine is short of memory, so build first and start an emulator afterwards (CLAUDE.md).
- **The local database** holds leftovers of tests: an open call for help, a ride that was started and not ended, a few bookings and test payments. They do no harm.
- **Not part of this work:** [INTERCITY_PRODUCT_PLAN.md](INTERCITY_PRODUCT_PLAN.md) is a draft for another app, not approved for design or build.
- **The logo** is drawn by `condo-mobile/scripts/logo-pictures.py`; change it there and run it, never the pictures themselves.
