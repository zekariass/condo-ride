# Condo Ride — Hand-off

**Date:** 2027-01-01 · For the next developer, or the next agent session, who takes over this repository. It says where things stand and what comes next. How things work is in the documents it links to.

## 1. Where it stands

The cash pilot is built and runs on a developer's machine: passenger and driver app, staff console, public website, server and its deployment. **No real person has used it yet, and it does not run on any server.** What holds up a pilot is mostly not code (§3).

| Part | State |
|---|---|
| Server (`condo-backend-api`) | Milestones M0–M5 and MU are done, M7 except for the final terms; M8 is open where it needs a server or a phone; M6 (online payments) has begun |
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
| Test keys of Chapa, then ArifPay | The rest of M6 | D-08 |
| Counsel's view on prepaid deposits | They are built and switched off | D-06 |
| A native reader for the Amharic | All Amharic texts are drafts | — |
| Penetration test | Likely a condition of the permit | D-27 |

The pilot can start with cash only; online payments are not needed for it. Drivers then pay commission by bank transfer, which finance records in the console.

## 4. The last piece of work: online payments, the part without a provider

Drivers can pay commission or add to a prepaid balance online, in the API only. A test provider plays Chapa.

- **Built:** starting a payment, webhooks, asking the provider again for up to 72 hours, money that arrives late, wrong amounts, and the bookings in the ledger. Contract: [payments §5](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md), [API §3.9a](CONDO_RIDE_API_SPECIFICATION.md). Code: module `payment`, and `OnlinePayments` and `OnlineReceipts` in `settlement`.
- **The rule that carries it:** only the provider's own answer to our question makes a payment succeed. Never a webhook, never the page that the person comes back from.
- **Try it:** with the `local` profile, `POST /v1/driver/deposits` as a driver, open `checkoutUrl`, choose "Pay".
- **In production** every method answers `METHOD_UNAVAILABLE`, because there is no adapter yet.

## 5. What to do next

**Without waiting for anybody**

1. **The app's screens for paying online:** choose the method, wait for the result, and every other end of a payment. The states are in API §3.9a. Draw them in Figma first (plan §8). The wallet should then also say which methods and whether deposits are possible; the API does not tell yet.
2. **A message when a payment arrives** while the app is closed.
3. **The console's list of payments that need a look** (`payment.reconciliation_exceptions`). Until then there is a query in [runbook §14](CONDO_RIDE_RUNBOOKS.md).
4. **Route alerts when a driver comes back online during a trip:** they are not looked at again for that trip.

**With Chapa's test keys**

5. The adapter: a class that implements `PaymentProvider`, with its settings and secrets (also in `infra/deploy`). Payments §3 marks with U what the documentation leaves open: above all which secret signs the webhooks, and over which bytes. Find out in the sandbox before writing the rest.
6. Then in the order of the plan (M6): passengers paying for a booking, refunds, payouts, reconciliation with the provider's reports, ride credit on paid rides.

Until passengers can pay online, completing a ride with a digitally paid booking fails on purpose, so that no driver's money is dropped.

**With a phone or a server:** the open boxes of M8 in the plan.

## 6. Good to know

- **The GitHub repository is public.** It holds no secrets (a check looks for them), but it does hold the whole design and the security notes. The founder knows; private is recommended.
- **Every change goes through a pull request.** GitHub runs tests, types, lint, security scans and, for the app, the release bundle of both systems. That last one is there because no release build could be made until 2027-01-01, and no development build had shown it.
- **The access list** `endpoint-access.txt` says who may call each endpoint. A test compares it with the code: read its changes as carefully as code.
- **Small traps:** Metro and the console's development server sometimes miss file changes; the machine is short of memory, so build first and start an emulator afterwards (CLAUDE.md).
- **The local database** holds leftovers of tests: an open call for help, a ride that was started and not ended, a few bookings and test payments. They do no harm.
- **Not part of this work:** [INTERCITY_PRODUCT_PLAN.md](INTERCITY_PRODUCT_PLAN.md) is a draft for another app. On 2027-01-01 it lies uncommitted on the founder's machine, with a line in this folder's README.
- **The logo** is drawn by `condo-mobile/scripts/logo-pictures.py`; change it there and run it, never the pictures themselves.
