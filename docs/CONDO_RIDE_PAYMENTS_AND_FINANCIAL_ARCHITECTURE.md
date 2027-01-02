# Condo Ride — Payments and Financial Architecture

**Version:** 3.0 (supersedes v1.1 technical spec Sections 12–13 and product spec Section 15 for detail)
**Status:** Reviewed baseline. Provider facts were verified from official developer documentation on 2026-12-07 and must be re-confirmed during merchant onboarding (`D-08`).
**Related:** [Product requirements §16–19](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) · [Technical design](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) · [Database design §11–14](CONDO_RIDE_DATABASE_DESIGN.md) · [API specification](CONDO_RIDE_API_SPECIFICATION.md) · [Regulatory review](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md)

All amounts in examples are **illustrative**. A 12% commission and the 200 ETB fare are not policy. **[AGREED]**

---

## 1. Principles

1. **Backend verification only.** A booking is paid, a wallet is credited or a liability is settled only after the backend verifies the transaction with the provider (verify API) — never because the app returned or a redirect landed. **[AGREED]**
2. **Double-entry, append-only ledger.** Every money movement is a balanced journal. Mistakes are corrected with reversing journals; nothing is updated or deleted. **[AGREED]**
3. **No ambiguous balances.** Passenger deposited money, passenger promotional credit, driver prepaid deposits, driver earnings, driver commission debt, funds held for future rides, provider clearing and platform revenue are separate accounts. **[AGREED]**
4. **Integer money.** `bigint` santim (1 ETB = 100 santim) with a currency code on every amount; percentages in basis points.
5. **Idempotency everywhere.** Every journal has a unique idempotency key derived from its business event (for example `RIDE_COMPLETED:{rideId}:EARNINGS`). Replays are no-ops.
6. **Estimates are not accounting.** Expected earnings shown in a ride draft are pricing projections only. No ledger posting, liability, receivable, reward qualification or payable balance is created before the relevant booking/ride completion event.
6. **Operational status ≠ accounting status.** Payment-intent state and ledger postings are separate, linked by references.
7. **Provider independence.** The domain talks to a `PaymentProvider` port. Provider quirks live in adapters.

## 2. Legal model of money flows [RECOMMENDATION, OPEN D-04]

Condo Ride acts as **booking and collection agent for the driver**:

- The driver supplies the transport service to the passenger. The fare belongs to the driver, less the platform commission.
- For digital payments, Condo Ride collects the fare through a licensed payment gateway (Chapa or ArifPay), holds it until the ride is completed or refunded, then credits the driver's earnings and pays them out.
- For cash payments, the driver collects the fare. Condo Ride's commission becomes a receivable from the driver.
- Condo Ride does not issue a general-purpose stored-value instrument. Balances are restricted to the platform (closed loop) and their activation is gated (Section 9).

This model determines tax treatment (VAT on the commission versus on the whole fare) and payment-regulation exposure. It must be confirmed by Ethiopian counsel and a tax adviser before go-live (see the regulatory review).

## 3. Provider capability matrix

**Legend:** **V** = verified in official docs on 2026-12-07; **U** = not confirmed — must be confirmed at onboarding.

| Capability | Chapa | ArifPay |
|---|---|---|
| Auth | `Authorization: Bearer <secret key>`; test keys carry a `_TEST` prefix (V) | `x-arifpay-key` header; B2C also needs `x-arifpay-secret-key` (V) |
| Hosted checkout | `POST /v1/transaction/initialize` → `data.checkout_url`; fields `amount`, `currency`, `tx_ref`, `callback_url`, `return_url`, `phone_number` (`09…`/`07…`), `customization`, `meta`, `subaccounts` (V) | `POST /api/checkout/session` → `data.paymentUrl`, `sessionId`; fields `nonce`, `items[]`, `successUrl`, `errorUrl`, `cancelUrl`, `notifyUrl`, `phone` (`251…`), `expireDate`, `lang` (V) |
| Direct mobile-money push (no browser) | `POST /v1/charges?type=telebirr\|mpesa\|cbebirr\|ebirr…`; USSD push to the customer's phone (V) | `POST /api/checkout/telebirr-ussd/transfer/direct`, M-Pesa and CBE equivalents (V) |
| Verify | `GET /v1/transaction/verify/{tx_ref}`; status `success`/`failed`/`pending`; returns `charge` (fee) and `method` (V) | `GET /api/verify/transaction?uuid={sessionId}`, or by nonce; status `SUCCESS`/`PENDING`/`FAILED`/`CANCELED`/`EXPIRED` (V) |
| Webhook authenticity | HMAC-SHA256 hex in `x-chapa-signature` / `chapa-signature` (V). Which secret is the key (webhook secret hash vs secret key) and raw-body vs re-serialised payload: U | **No signature documented** (V). Must verify via the API before acting |
| Webhook retries | Every 10 min, up to 10 attempts over 72 h (V) | **None** (V). Must poll |
| Refund API | `POST /v1/refund/{tx_ref}`, full or partial (`amount`); `GET /v1/refund/{ref}/verify`; Chapa fees not refunded; debited from available balance (V). Refund window: U | **Not documented** (U). Assume manual refunds |
| Payouts | `POST /v1/transfers`, `POST /v1/bulk-transfers` (≤ 100 items, 1 batch per 5 s), `GET /v1/transfers/verify/{ref}`, `GET /v1/banks`, `GET /v1/balances` (V). **Transfers only Mon–Sat 08:30–16:30** (V). Wallet bank codes for telebirr/M-Pesa: U | B2C to telebirr, CBE and M-Pesa via session + transfer; IP-whitelisted production URL; result via `notifyUrl`; B2C not refundable (V) |
| Split payments | Subaccounts with `percentage`/`flat` split (V) | `splitToAccount` (V; semantics U) |
| Method limits (examples) | telebirr 1–75,000 ETB; **M-Pesa minimum 20 ETB**; CBE Birr 1–150,000; card 10–500,000 (V) | U |
| Sandbox | Yes; test phone numbers; webhooks fire in test mode (V) | Yes; `gateway.arifpay.org`, `x-arifpay-sim-mode` header (V) |
| Fees / settlement | Not authoritatively published for Ethiopia; secondary sources report about 1.5–3.5%; settlement "within hours" to T+2 (U) | Not published (U) |

**Consequences for the design**

- **Neither provider is assumed to support authorise-then-capture.** Gateway payments are captured at booking and held in the ledger until completion or refund (Section 6.1).
- **ArifPay requires polling** for every pending payment, because it has no signature and no retries. Chapa also gets polling as a safety net.
- **Refunds:** automated for Chapa; a manual finance workflow for ArifPay until an API is confirmed.
- **One active provider** for the whole platform, ArifPay unless the platform sets Chapa (`D-35`). A payment stays with the provider it was started with, also when the setting changes.
- **Driver payouts:** Chapa transfers (bulk) where Chapa is used, otherwise ArifPay B2C. Schedule payouts inside Chapa's transfer hours.
- **Per-ride splits (subaccounts) are not used in MVP.** Commission netting against cash liabilities needs the platform ledger, which per-transaction splits would bypass. This can be revisited for digital-only drivers.
- Fares below 20 ETB cannot use M-Pesa via Chapa. Hide M-Pesa when the amount is below the method minimum, using per-provider, per-method limits in configuration.

## 4. Provider-independent port

```java
public interface PaymentProvider {
    ProviderCode code();                                   // CHAPA, ARIFPAY
    Set<PaymentMethodCode> supportedMethods();             // TELEBIRR, MPESA, CBE_BIRR, CARD, ...
    CheckoutSession createCheckout(CheckoutRequest r);     // hosted page -> redirectUrl
    DirectChargeResult startDirectCharge(DirectChargeRequest r); // USSD push -> PENDING
    VerificationResult verify(ProviderReference ref);      // normalised: PENDING|SUCCEEDED|FAILED|CANCELLED|EXPIRED + amount, fee, method
    WebhookEnvelope parseWebhook(HttpHeaders h, byte[] rawBody); // authenticates if supported; never trusted without verify()
    RefundResult refund(RefundRequest r);                  // may return UNSUPPORTED -> manual workflow
    RefundResult verifyRefund(ProviderReference ref);
    PayoutResult submitPayout(PayoutRequest r);            // may return UNSUPPORTED
    PayoutResult verifyPayout(ProviderReference ref);
    List<SettlementLine> fetchSettlementReport(LocalDate day); // or file import
}
```

Built so far (`payment.application.PaymentProvider`): `code`, `startCheckout`, `verify` and `read` for webhooks. Direct charges, refunds, payouts and reports are added with the first adapter that can do them. There is no adapter for Chapa or ArifPay yet; `TestPaymentProvider` plays both without money, under the `local` and `test` profiles only.

- **Configuration:** `condoride.payments.provider` (`CONDO_PAYMENT_PROVIDER`) names the one provider of the platform: `ARIFPAY` by default, or `CHAPA` (`D-35`). The app offers "Pay online" as one choice, because the person picks telebirr, CBE Birr and so on at the provider's page. ArifPay's production collection (read 2027-01-02) says to leave `paymentMethods` out: the gateway fills in those of the merchant account.
- **Switch:** the feature flag `digital_payments`, off by default, and only with a provider that has an adapter (`OnlinePayment.on()`). Payments that have started are finished whatever it says.
- **Every provider call** has a timeout, a retry with backoff (for idempotent operations only) and a circuit breaker. If the provider is down, the app says so; cash is offered only where the platform and the driver allow it.

## 5. Payment intents

Built for drivers' deposits and commission (V39) and for bookings (V40). Refunds are sent by finance staff (V41, §6.9). Payouts are not built.

One `payment.payment_intents` row per attempt to collect money, keyed by our own reference (`tx_ref` for Chapa, `nonce` for ArifPay), which is unique.

| Field | Notes |
|---|---|
| `purpose` | `BOOKING`, `WALLET_TOPUP` (gated), `DRIVER_DEPOSIT`, `DRIVER_SETTLEMENT`, `RECURRING_BUNDLE` (P2) |
| `status` | `CREATED` → `PENDING` → `SUCCEEDED` / `FAILED` / `EXPIRED` / `CANCELLED` |
| `expires_at` | Booking: equal to the seat hold (10 min; 2 min to join a ride on its way). Deposits and settlements: 30 min |
| `verification_source` | `WEBHOOK`, `POLL`, `RECONCILIATION`, `MANUAL` |

**Rules**

- **One active intent per purpose target.** A booking can have only one `PENDING` intent; a retry reuses it until it is terminal. This prevents ArifPay double sessions (each new nonce is chargeable). A driver has one live intent for each purpose (unique index); asking for another amount or choice of rides gives up the one before (`CANCELLED`).
- **Amount check.** The verified amount and currency must equal the intent. A mismatch goes to `UNDER_REVIEW` with a reconciliation exception, and no value is given.
- **Webhook handling:**
  1. Store the raw event in `payment.provider_events` with dedupe key (provider, provider event or reference, status).
  2. Authenticate (Chapa HMAC).
  3. Call `verify()`.
  4. Transition the intent and post journals in one transaction.
  5. Respond 200 quickly; process asynchronously if needed.
  The raw body is not kept, because it can hold names and phone numbers: only the event type, reference, status and a hash of the body, which is the dedupe key. The webhook makes the intent due at once; the same check that polls does the rest. A signed event about an unknown reference becomes a reconciliation exception; an unsigned one is dropped.
- **Polling:** every intent is checked 30 s after creation, then with pauses of half its age, at most an hour, up to 72 h. After that it is left to reconciliation. This goes on after `FAILED`, `EXPIRED` and `CANCELLED`, because people can pay late; only `SUCCEEDED` and `UNDER_REVIEW` end it. An app that waits for the result makes the next check come sooner (at most every 5 s).
- **Late success of deposits and settlements** always counts: what is not owed any more becomes prepaid balance.
- **Locks:** for a booking the passenger and the ride, for a driver the cash position, each before the intent, both when a payment starts and when its money is booked. No provider is called inside a transaction.
- **Late success of bookings:** money after the seat was given up books it all the same when the ride has not started and a new booking would be possible; the price stays. Otherwise it is owed back (`PAID_TOO_LATE`). That goes for every booking on a ride on its way. A second payment for the same booking is owed back as `PAID_TWICE`.
- **The end of a hold:** the provider is asked exactly when it ends, and the seat is given up 1 minute later.

## 6. Flows

### 6.1 Digitally paid booking

```text
Passenger app            Backend                         Provider
   | book, online       ->| reserve seats: HELD, 10 min (en route: 2 min, once the driver has accepted)
   | start the payment  ->| payment_intent CREATED
   |                      |-- create checkout ------------------------------>|
   |<- checkoutUrl -------| PENDING                                          |
   | the person picks telebirr, CBE Birr, ... and pays on the provider's page |
   |                      |<---------------- webhook: "look" (unsigned) -----|
   | asks every 3-4 s   ->|-- verify(reference) ---------------------------->|
   |                      |<- SUCCEEDED amount=200 fee=f --------------------|
   |                      | TX: intent SUCCEEDED; booking CONFIRMED; journal J1
   |<- "Seat booked", and push/SMS (after commit via outbox)
```

Journal **J1 — payment captured** (fee known from Chapa `charge`; otherwise posted at settlement import):

| Account | Dr | Cr |
|---|---|---|
| Gateway clearing — Chapa | 200.00 − f | |
| Gateway fee expense | f | |
| Booking funds held (booking B) | | 200.00 |

The platform bears gateway fees by default (`D-09`).

### 6.2 Ride completion — digital bookings

Per completed ride, the settlement service computes, from booking snapshots:

- `D` = digital fares retained (completed bookings, digital no-shows in full, and late cancellation fees), with the pickup surcharges; the fees and the surcharges carry no commission
- `Cd` = commission on those bookings
- `Cc` = commission on collected cash bookings

It then applies any waiver (Section 8.3) and posts. With the illustrative 12% rate, a 200 ETB digital booking gives `Cd` = 24.

**J2 — earnings and commission on digital fares**

| Account | Dr | Cr |
|---|---|---|
| Booking funds held | 200.00 | |
| Driver earnings payable (driver X) | | 176.00 |
| Commission revenue | | 24.00 |

**J3 — automatic deduction of prior cash liabilities from proceeds** (prior outstanding liability 120 ETB, FIFO) **[AGREED example]**

| Account | Dr | Cr |
|---|---|---|
| Driver earnings payable (X) | 120.00 | |
| Driver commission receivable (X) | | 120.00 |

The result is 56.00 ETB left in the driver's earnings payable for payout. Deduction is capped at the driver's earnings payable balance. It never creates a negative payable. **[AGREED]** The maximum share of proceeds deducted is configurable (`settlement.digital_deduction_max_bps`, default 10000 = 100%).

### 6.3 Ride completion — cash bookings

**J4 — cash commission liability** (cash fare 200 ETB collected by the driver; no money passes through Condo Ride)

| Account | Dr | Cr |
|---|---|---|
| Driver commission receivable (X) | 24.00 | |
| Commission revenue | | 24.00 |

In the same transaction:

- Insert `settlement.commission_liabilities` (one per ride; `UNIQUE(ride_id)`) with amount 24.00, outstanding 24.00, status `OPEN`.
- Update `settlement.driver_cash_positions`: increment the unsettled count, add to the outstanding amount, recompute eligibility.
- If eligibility changed, write history and an outbox event (`DriverCashEligibilityChanged`).

If the driver has a prepaid balance and auto-apply is on (default), allocation J6 follows immediately.

A liability is created only at ride completion, and only for bookings marked `COLLECTED`. Bookings that are cancelled, no-show or `NOT_COLLECTED` create none. **[AGREED]**

**Conditional departures.** Mobile-money and wallet bookings are normally captured at booking rather than held until departure. Therefore, if a disclosed conditional departure is not operated because its minimum passenger or revenue condition is not met, every affected digital or wallet booking must be fully refunded by the configured decision deadline process (or the passenger must explicitly accept an offered alternative). The ride is not completed, no ride-earnings row is created and no J4 commission liability is created. Cash bookings create no financial posting or commission liability because no cash was collected; they are simply cancelled without passenger fault. Any promotional redemption or reward qualification dependent on completion is not granted.

**Mixed rides.** For a ride with both cash and digital bookings, J2 and J4 are posted together. J3 then runs FIFO, so this ride's own new cash liability is settled from its own digital proceeds once older liabilities are cleared.

### 6.4 Driver prepaid deposit (settlement method A) [AGREED]

Built, and off in production until counsel has cleared deposits (`D-06`, `CONDO_DRIVER_DEPOSITS`).

**J5 — deposit verified** (500 ETB via telebirr through Chapa)

| Account | Dr | Cr |
|---|---|---|
| Gateway clearing — Chapa | 500.00 − f | |
| Gateway fee expense | f | |
| Driver prepaid balance (X) | | 500.00 |

**J6 — apply prepaid to liabilities** (FIFO, automatic by default, `settlement.auto_apply_prepaid = true`)

| Account | Dr | Cr |
|---|---|---|
| Driver prepaid balance (X) | 144.00 | |
| Driver commission receivable (X) | | 144.00 |

Each liability touched gets a `settlement_allocations` row (`source_type = PREPAID_BALANCE`, `source_ref = journal`).

### 6.5 Direct online settlement (settlement method B) [AGREED]

The driver chooses "Pay commission now" for all outstanding liabilities or selected ones. The intent purpose is `DRIVER_SETTLEMENT`, with the target liabilities listed in `payment_intent_targets`.

**J7 — settlement verified**

| Account | Dr | Cr |
|---|---|---|
| Gateway clearing | 120.00 − f | |
| Gateway fee expense | f | |
| Driver commission receivable (X) | | 120.00 |

If the liabilities were meanwhile settled by another source, so the payment exceeds the outstanding amount, the excess is credited to the driver prepaid balance. A liability is never settled twice. **[AGREED]**

### 6.5a Manual settlement (operational fallback, not a fourth product method)

If online settlement is unavailable (provider outage, or before gateway go-live), a finance officer may record a driver's verified bank or telebirr transfer to Condo Ride's account:

- Evidence and the bank reference are mandatory. A reference is recorded once per method (bank transfer, telebirr) unless its request was rejected, withdrawn or expired.
- A finance approver must approve (dual control).
- Journal: Dr bank, Cr driver commission receivable (oldest first) and, for what is left, Cr driver prepaid balance. The allocation `source_type` is `ADJUSTMENT`, its `source_ref` the approval.

This is an exception path with its own reconciliation report. It does not replace the three agreed methods.

### 6.5b Bank transfer checked with Veritas [AGREED, founder 2027-01-02; not built]

The driver transfers to Condo Ride's account and enters the transaction number. The server asks Veritas (`veritas.et`) about it and books the transfer without staff when **all** of this is true:

- the transfer succeeded and went to one of Condo Ride's own accounts (`pay-to`);
- its number was never booked before, by anybody: unique in the database, in one table with the manual ones of §6.5a;
- it is not older than a configured limit;
- the amount is read from the answer, never from the driver. More than is owed goes the way of §6.5a.

Everything else goes to finance as a manual settlement with dual control (§6.5a): not found after some tries, no answer from Veritas, another account, an old transfer, an amount above a configured limit. The journal is that of §6.5a with its own `source_type`. The transfer is booked for the driver who enters the number first; a complaint of another one is a support case.

**What is known about Veritas** (its documentation, read 2027-01-02):

| Topic | Found |
|---|---|
| Request | `POST /verify` with `reference`, for some banks also `suffix` or `phoneNumber`; header `x-api-key` |
| Covers | CBE, telebirr, CBE Birr, Dashen, Abyssinia; M-Pesa only by its own endpoint |
| Answers | Differ from bank to bank, and the fields are **not documented**. HTTP 200 does not always mean verified |
| Repeated numbers | Nothing says that Veritas notices them, so we must |
| Price | 100 checks a month free; 2,000 for ETB 199; 50,000 for ETB 499. A failed check counts too |
| Standing | Not affiliated with the banks or telebirr, and in beta. Who runs it, its terms and what it keeps are not stated |

Before building: a key, one real transfer from each bank, and the legal name and terms of the operator. Only the number and, where the bank needs it, the suffix or phone number are sent, so this transfer of data belongs in the privacy policy. It sits behind a port like `PaymentProvider`, so that another service can take its place.

### 6.6 Deduction from the next digital-ride proceeds (settlement method C) [AGREED]

This is J3 above. It runs automatically after every J2.

### 6.7 Driver payout

- **Schedule:** a weekly batch (default Monday 09:00, inside Chapa transfer hours), plus on-request payouts when earnings payable ≥ the minimum (default 200 ETB).
- **Destination:** a verified bank account or mobile wallet registered by the driver. Verification uses account-name inquiry where the provider supports it, otherwise a small manual check. Changing the destination triggers a 48-hour cooling-off period and an SMS alert.
- **Approval:** batches above a total threshold, and any single payout above a per-driver threshold, require finance-approver approval.

**J8 — payout submitted**

| Account | Dr | Cr |
|---|---|---|
| Driver earnings payable (X) | 56.00 | |
| Payouts in transit | | 56.00 |

**J9 — payout confirmed** (`payout.success` webhook plus verify)

| Account | Dr | Cr |
|---|---|---|
| Payouts in transit | 56.00 | |
| Gateway clearing — Chapa | | 56.00 |

Any transfer fee is posted as Dr gateway fee expense, Cr gateway clearing (who bears it: `D-13`). A failed payout reverses J8.

**The prepaid balance is not part of routine payouts, but it is refundable on request.** The NBE limited-use issuer conditions require balances to be refundable on request (regulatory review REG-10).

- A driver may request a refund of the unused prepaid balance after outstanding liabilities are settled from it. The request is processed by finance with approval (`D-06`).
- Journal: Dr driver prepaid balance, Cr refunds payable, then paid by transfer (Dr refunds payable, Cr gateway clearing or bank).
- Deposits are capped so that the balance never exceeds `driver_prepaid.max_balance_minor` (default ETB 5,000). The aggregate of all prepaid and passenger deposited balances is monitored against `wallet.total_liability_limit_minor` (default ETB 5,000,000), with alerts at 80%.

### 6.8 Rewards and promotions

**J10 — `CASH_REWARD` issued** (300 ETB)

| Account | Dr | Cr |
|---|---|---|
| Driver incentive expense | 300.00 | |
| Driver earnings payable (X) | | 300.00 |

The driver can pay commission with it at any time ("Pay from earnings"): Dr 2310, Cr 1310, the oldest liability first (`EARNINGS_APPLIED`). Nothing is applied by itself; J3 handles liabilities only when the earnings come from rides. Taking a reward back reverses J10, and only while the balance covers it.

**Journal types (M7c):** `CASH_REWARD`, `CASH_REWARD_REVERSAL` (5210 / 2310); `CREDIT_GRANTED`, `CREDIT_EXPIRED`, `CREDIT_TAKEN_BACK` (5220 / 2220); `EARNINGS_APPLIED`.

**`COMMISSION_FREE_JOURNEY` waiver.** No revenue is posted for the waived commission. The waiver is recorded in `reward.commission_waivers` (one per ride) and reported as incentive cost. Booking fictitious revenue and then expensing it is not used.

**Directional campaigns.** Campaigns may target a route, direction and time period, but they use only the two approved driver reward types (`CASH_REWARD` and `COMMISSION_FREE_JOURNEY`) and the approved passenger promotion mechanisms. Eligibility scope is stored in the campaign/programme rules and copied into award/redemption records so expenditure can be attributed by route, direction and period.

**Contribution-margin monitoring.** Finance reporting must compare, by route, direction and period: commission revenue, gateway fees, driver incentive expense, passenger promotion expense, refunds/goodwill, bad-debt write-offs and contribution margin. Programme budgets are necessary but not sufficient; operations must see when directional promotions or rewards consume the commission they are intended to generate. Built in M7c: the month's commission, driver rewards, passenger credit and what is left, for the whole service (API §2.9.12); by route and direction with the reports (M7d).

**J11 — passenger promotional credit granted** (cashback 20 ETB)

| Account | Dr | Cr |
|---|---|---|
| Passenger promotion expense | 20.00 | |
| Passenger promotional balance (P) | | 20.00 |

Expiry reverses the unused part.

**J12 — promotion redeemed on a digital booking** (fare 200: 180 by gateway, 20 promo)

| Account | Dr | Cr |
|---|---|---|
| Gateway clearing (net of fee) + fee expense | 180.00 | |
| Passenger promotional balance (P) | 20.00 | |
| Booking funds held (B) | | 200.00 |

The driver's fare and the commission base stay at 200 because the promotion is platform-funded **[RECOMMENDATION D-09]**. A driver-funded discount reduces the fare itself in the quote and posts nothing extra.

The amount for a pickup from the block (technical design §8.7) is paid on top of the fare and belongs to the driver in full. It is no part of the commission base. Paid in cash it posts nothing, like the cash fare itself: only the commission becomes a liability. `settlement.ride_earnings` keeps it apart (`pickup_surcharges_minor`). For digital payments (M6) it goes to the driver's earnings with the fare, without commission.

**Promotion on cash rides (feature flag, off in MVP).** If enabled, the passenger pays 180 cash and Condo Ride owes the driver 20. Post Dr passenger promotional balance 20, Cr driver commission receivable 20 (up to the commission), with any excess credited to driver earnings payable.

### 6.9 Passenger cancellations, no-shows and refunds

| Situation | Financial treatment |
|---|---|
| Free cancellation (digital), or money that came too late or twice | Full refund: Dr booking funds held, Cr refunds payable; on provider success Dr refunds payable, Cr gateway clearing |
| Late cancellation with fee | 50 % by default (`D-10`). The fee stays in booking funds held until the ride ends and then goes to the driver, **all of it and without commission** (an assumption to confirm with `D-10`); the remainder is refunded at once. If the ride is cancelled, the fee goes back too (`LATE_FEE_RETURNED`) |
| Digital no-show | The whole fare is kept and goes to the driver when the ride ends; the commission applies |
| Driver cancellation or no-show | Full refund, including any promotion (Cr passenger promotional balance) |
| Refund after completion (dispute upheld) | Reverse J2 proportionally (Dr driver earnings payable, Dr commission revenue, Cr refunds payable). If earnings were already paid out, the driver's payable may go negative only through a "driver receivable — adjustments" account, recovered from future proceeds |
| Cash ride invalidated or dispute upheld | Reverse J4: Dr commission revenue, Cr driver commission receivable for what is outstanding. What had already been paid, from whatever source, is credited to the driver prepaid balance, which then pays the driver's other open liabilities (J6) |

**Refunds are sent by hand for now:** each is a row of `payment.refunds` (`MANUAL_PENDING`), owed once per payment and reason and never more than was paid. The console lists them (Payments, Refunds [A08e]), who waits longest first.

- **Who:** a finance officer sends the money outside Condo Ride and records how, the transaction number, the day and the receipt. **Above ETB 1,000** (an assumption, `condoride.finance.refund-alone-up-to-minor`) a finance approver checks it before it counts.
- **Where to:** the account that paid, which the provider shows under our payment number. If that is not possible, the officer may look up the passenger's phone number and ask; each look is audited.
- **Journal `REFUND_SENT`:** Dr refunds payable, Cr bank, once per refund. The passenger gets a message. An account cannot be deleted while money is owed to it.

**Refund destinations**

- **Chapa:** the refund API to the original method (Chapa fees not refunded; the platform absorbs them by default).
- **ArifPay:** a manual refund queue. A finance officer pays by bank or telebirr transfer and records evidence. Journal: Dr refunds payable, Cr bank.
- **Wallet credit:** only with the passenger's choice and only when the passenger deposited wallet is enabled (`D-05`).

### 6.10 Provider settlement and reconciliation

**J13 — provider settles to the bank**

| Account | Dr | Cr |
|---|---|---|
| Bank — operating | 10,000.00 | |
| Gateway clearing — Chapa | | 10,000.00 |

**J14 — unidentified provider receipt** (in the report, no matching intent)

| Account | Dr | Cr |
|---|---|---|
| Gateway clearing | x | |
| Unidentified receipts | | x |

It is then resolved manually: matched to an intent, or refunded.

**J15 — liability write-off** (dual approval)

| Account | Dr | Cr |
|---|---|---|
| Bad debt expense | x | |
| Driver commission receivable (X) | | x |

## 7. Chart of accounts

Accounts are rows in `ledger.ledger_accounts`. Per-owner accounts are created lazily on first use (one per owner and currency).

| Code | Name | Type | Owner | Normal balance |
|---|---|---|---|---|
| 1010 | Bank — operating | Asset | Platform | Dr |
| 1110 | Gateway clearing — Chapa | Asset | Platform | Dr |
| 1120 | Gateway clearing — ArifPay | Asset | Platform | Dr |
| 1310 | Driver commission receivable | Asset | Driver | Dr |
| 1320 | Driver receivable — adjustments | Asset | Driver | Dr |
| 2110 | Booking funds held | Liability | Platform (sub-ledger by booking) | Cr |
| 2210 | Passenger deposited balance | Liability | Passenger | Cr |
| 2220 | Passenger promotional balance | Liability | Passenger | Cr |
| 2310 | Driver earnings payable | Liability | Driver | Cr |
| 2320 | Driver prepaid balance | Liability | Driver | Cr |
| 2410 | Refunds payable | Liability | Platform | Cr |
| 2420 | Payouts in transit | Liability | Platform | Cr |
| 2430 | Unidentified receipts | Liability | Platform | Cr |
| 2510 | VAT payable | Liability | Platform | Cr |
| 2520 | Withholding tax payable | Liability | Platform | Cr |
| 4110 | Commission revenue | Revenue | Platform | Cr |
| 4120 | Platform fee revenue (cancellation share) | Revenue | Platform | Cr |
| 5110 | Gateway fee expense | Expense | Platform | Dr |
| 5210 | Driver incentive expense | Expense | Platform | Dr |
| 5220 | Passenger promotion expense | Expense | Platform | Dr |
| 5310 | Bad debt expense | Expense | Platform | Dr |
| 5320 | Goodwill and refund expense | Expense | Platform | Dr |
| 2910 | Passenger credit principal (disabled) | — | Passenger | — |

**Tax lines (`D-14`).** The VAT rate is 15% (regulatory review REG-13). Two regimes are supported by configuration (`tax.vat.regime = NONE | COMMISSION | FULL_FARE`).

- **`COMMISSION`** (earlier market treatment): J2 and J4 split the commission into commission revenue (net) and VAT payable. The commission rule records whether VAT is added to or included in the commission.
- **`FULL_FARE`** (reported under VAT Regulation 570/2025 and a 2026 Ministry of Revenues position; unconfirmed): the passenger fare includes VAT, which Condo Ride collects and remits as the platform.
  - **Digital ride**, VAT-inclusive fare of 230 ETB (200 + 30 VAT): Dr booking funds held 230 → Cr driver earnings payable 176, Cr commission revenue 24, Cr VAT payable 30.
  - **Cash ride:** the driver collects 230 in cash. The cash liability is commission 24 **plus VAT 30** = 54, posted as Dr driver commission receivable 54 → Cr commission revenue 24, Cr VAT payable 30. Cash thresholds apply to the total liability.

  This changes cash-limit sizing, so thresholds must be reviewed if the regime changes.

Withholding on driver payouts (if required; Proclamation 1395/2025, 3% above ETB 10,000 per contract) posts at payout: Dr driver earnings payable, Cr withholding tax payable. All tax settings are disabled until confirmed. Receipts must show taxes in the format the Ministry of Revenues requires, including e-invoicing (Directive 1142/2026) when it applies.

## 8. Cash commission controls

### 8.1 Cash position (authoritative row)

`settlement.driver_cash_positions` holds, per driver: `unsettled_rides_count`, `outstanding_minor`, `max_rides_threshold`, `max_amount_threshold`, `cash_eligible`, `restriction_reason`, `override_until`, `version`.

```text
eligible = override_active
           OR (unsettled_rides_count < max_rides_threshold
               AND outstanding_minor < max_amount_threshold)
```

"Reaching" a threshold means `count ≥ max` or `amount ≥ max`, either of which disables cash. **[AGREED]** Thresholds are the driver's own (`settlement.cash_limits`), else the general ones there, else `condoride.settlement.default-limits` (10 rides, ETB 1,000; `D-28`), and are copied into the row on each recomputation, for an audit trail. Finance changes them with approval. A warning starts at 80% of either threshold.

The row is created when it is first needed, and eligibility is always judged with the current time, so an override ends on its own.

### 8.2 Enforcement points (all inside a transaction that locks the position row `FOR UPDATE`)

1. Confirming a cash booking (Browse, Smart search, en-route booking, recurring instance generation).
2. Accepting a request to join a ride on its way.

A driver may publish rides while ineligible. Such a ride takes no cash until the driver is eligible again; while it can be paid in no other way, search and timeline leave it out and its details say `CASH_NOT_AVAILABLE`. Quotes, search, details and timeline read eligibility without the lock.

### 8.3 Ride completion order (one transaction per ride)

1. Lock the ride; verify all bookings are resolved.
2. Compute the per-booking commission from snapshots.
3. Try a waiver: lock the oldest-expiring available `COMMISSION_FREE_JOURNEY` award for this driver and programme scope.
   - If one is found, the waiver = min(total ride commission, programme cap).
   - Apply it to the cash commission first (avoiding a liability), then to the digital commission.
   - Insert the `commission_waivers` row and decrement `journeys_remaining`.
4. Post J2 (digital) and J4 (cash remainder, if > 0), and create the liability.
5. Lock the cash position and update the counts.
6. Run FIFO allocation from this ride's digital proceeds (J3), then from the prepaid balance if auto-apply is on (J6).
7. Recompute eligibility. If it changed, write history and an outbox event (`DriverCashEligibilityChanged`).
8. Write reward-progress and cashback events to the outbox (processed asynchronously, idempotently).

Built in M4: steps 1, 2, J4 of step 4, 5, J6 of step 6, and 7. Step 3 and step 8 since M7c (the reward module gives rewards after the ride, in its own transaction). J2 and J3 since V40: a waiver takes off the cash commission first, then that of the online fares; what the driver earned then pays owed commission, the oldest first, before the prepaid balance does. `settlement.digital_deduction_max_bps` is not built: all of it can be used.

### 8.4 FIFO allocation algorithm

```text
allocate(driverId, sourceType, sourceRef, available):
  for L in liabilities(driverId, status IN (OPEN, PARTIALLY_SETTLED)) ORDER BY created_at, id FOR UPDATE:
      if available == 0: break
      a = min(available, L.outstanding)
      insert settlement_allocation(L.id, sourceType, sourceRef, a)
      L.outstanding -= a; L.status = (L.outstanding == 0 ? SETTLED : PARTIALLY_SETTLED)
      available -= a
      if L.status == SETTLED: position.unsettled_rides_count -= 1
      position.outstanding_minor -= a
  post one journal for the total allocated (idempotency key derived from the event, e.g. RIDE_COMPLETED:{rideId}:PREPAID)
```

Invariant (checked nightly): `L.outstanding = L.amount − Σ allocations − L.reduced`, where `reduced` is what a reversal or write-off took off, and the position equals the recomputation over open liabilities.

### 8.5 Honouring existing cash bookings [RECOMMENDATION]

When a driver becomes ineligible, cash bookings already confirmed on future rides remain valid (`cash.honour_existing_on_restriction = true`). The driver sees a warning, and operations can contact drivers with large exposure. This protects passengers from last-minute cancellations.

### 8.6 Overrides

A finance officer asks for an override of at most 30 days, or to end one, with a reason; a finance approver decides (§11). It is recorded in the audit log and eligibility history. Overrides expire automatically. The same goes for the general limits and for a driver's own.

## 9. Wallets

### 9.1 Passenger wallet [AGREED optional; activation gated D-05]

- **Promotional balance (MVP):** funded only by Condo Ride campaigns, not purchasable and not withdrawable. Redeemable on digital bookings in MVP (`D-11`).
- **Deposited balance (built, flag off):**
  - Top-ups go through Chapa or ArifPay (J: Dr gateway clearing, Cr passenger deposited balance).
  - A booking creates a `wallet_hold` (no journal), and completion captures it (Dr passenger deposited balance, Cr booking funds held, then J2).
  - Cancellation releases the hold.
  - Available balance = ledger balance − active holds, enforced with a conditional update on the materialised balance, and never negative.
  - No passenger-to-passenger transfers. No cash-out except a refund-on-closure process approved by counsel.
- **Why gated:** NBE Directive ONPS/09/2023 (amended by ONPS/10/2025) forbids issuing a payment instrument without NBE licence or authorisation (regulatory review REG-10). Activation options for counsel:
  - **limited-use issuer registration**, with these conditions enforced: per-account balance ≤ ETB 5,000 (`passenger_wallet.max_balance_minor`), aggregate liabilities ≤ ETB 5M monitored, no interest, cash refund on request, and quarterly NBE reporting from the ledger;
  - a partner-held wallet, where a licensed issuer holds the funds;
  - a prepaid commuter pass for identified rides (P2/P3), which is not general stored value.

### 9.2 Driver wallet [AGREED first-class]

| Part | Account | Funded by | Used for | Withdrawable |
|---|---|---|---|---|
| Earnings balance | 2310 Driver earnings payable | Digital fares net of commission, cash rewards, cancellation and no-show shares | Payouts; auto-deduction of liabilities from ride proceeds | Yes, via payouts |
| Prepaid balance | 2320 Driver prepaid balance | Driver deposits via gateway (capped, default ETB 5,000) | Settling commission and fees only | Not via payouts; refundable on request through finance (§6.7) |
| Commission owed | 1310 Driver commission receivable | Cash ride completions | — | — |

The app shows each part separately, with transaction history drill-down to rides. **[AGREED]**

## 10. Reconciliation

| Check | Frequency | Exception handling |
|---|---|---|
| Provider transactions (settlement report or API) vs payment intents (amount, status, reference) | Daily | Missing internal intent → J14 plus investigation; internal `SUCCEEDED` but missing at the provider → alert, freeze any payout depending on it |
| `PENDING` intents older than 72 h | Daily | Final verify; mark `EXPIRED`/`FAILED` |
| Duplicate or late webhooks | Continuous | Logged; no double posting (idempotency) |
| Refunds still to be sent vs account 2410 (`REFUNDS_MATCH_LEDGER`) | Nightly | Alert |
| Refunds initiated vs provider refund status (once a provider can refund) | Daily | Retry or manual queue |
| Payouts submitted vs provider transfer status | Daily | Reverse failed payouts (J8 reversal) |
| Gateway clearing balance vs provider-reported balance (`GET /v1/balances` for Chapa) | Daily | Variance report |
| Bank statement vs J13 settlements | Daily/weekly | Manual match |
| Journals balance; materialised balances vs ledger sums | Nightly | Alert; must be zero |
| Liabilities vs allocations; account 1310 of each driver vs open liabilities; cash positions vs recomputation | Nightly | Alert; auto-repair the position row, never the ledger |
| Completed rides with collected cash vs ride earnings and liabilities | Nightly | Alert |
| Booking funds held for rides completed more than 24 h ago | Daily | Stuck completion → operations |

The nightly checks run at 02:30 in Addis Ababa from one snapshot of the database, and whenever finance asks; results are kept in `settlement.check_runs`.

Reconciliation runs and exceptions with providers are stored (`payment.reconciliation_runs`, `payment.reconciliation_exceptions`). Exceptions have owners, states (`OPEN`, `INVESTIGATING`, `RESOLVED`, `WRITTEN_OFF`) and require a resolution note. Nothing is silently discarded. **[AGREED]**

## 11. Controls

- **Dual approval** (requester ≠ approver): manual journals, write-offs, refunds above the threshold, payout batches above the threshold, cash-limit overrides, changes to commission rules or cash thresholds, and changes to a driver's payout destination initiated by staff.
- Cash commission (M4) uses this for manual settlements, reversals, write-offs, overrides and limits: API specification §2.9.7 and §2.9.8. So do refunds above ETB 1,000. Rewards (M7c) use it to start a programme, to raise its budget and to take a reward back (§2.9.12).
- **No balance edits.** Admins create adjustment journals with a reason code; they cannot edit balances.
- **Daily close:** a report of journals by type, revenue, expenses and clearing balances, exportable for accounting.
- **Commercial spend control:** promotion and reward expenditure is reported daily against commission revenue and contribution margin by route, direction and campaign; configurable alerts require finance review when spend exceeds approved ratios.
- **Segregation:** support agents can view but not move money. Finance officers prepare; finance approvers approve.

## 12. Passenger credit [AGREED disabled]

Separate accounts (2910 principal and receivable) and tables exist only behind a kill switch. Credit is never mixed with deposited or promotional balances. Activation requires `D-07`.

## 13. Open items (see the decision register)

`D-04` legal money-flow model · `D-05` passenger deposited wallet structure · `D-06` prepaid deposit refunds on exit · `D-08` provider capabilities (webhook key, refund windows, wallet payout codes, ArifPay refunds) · `D-09` commission rate, base and who bears gateway fees · `D-11` promotion redemption on cash rides · `D-13` payout schedule, minimum and fee bearer · `D-14` VAT and withholding.

---

**End of Payments and Financial Architecture**
