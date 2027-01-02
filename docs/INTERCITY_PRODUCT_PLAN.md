# Intercity — Product Plan

**Working name:** Intercity (the real name is open, `IC-01`)
**Version:** 0.1, draft for the founder's review
**Date:** 2026-12-30
**Status:** Not approved for design or build. Nothing described here exists yet unless section 10 says so.

A second mobile app for long journeys such as Addis Ababa → Hawassa. Licensed carriers sell numbered seats, passengers book them, and a seat that becomes free on the way can be sold again. It shares the Condo Ride backend and admin console.

**Labels:** **[FOUNDER]** = the founder asked for it or agreed to it. **[PROPOSED]** = a recommendation used until it is changed. **[TO CONFIRM]** = depends on an answer from outside. `IC-xx` = an open decision in section 13.

---

## 1. Summary

- **Who sells:** licensed carriers only: bus companies, and licensed owners of buses, minibuses and commercial cars. Private cars are not part of this plan. **[FOUNDER]**
- **Who books:** passengers in the app, and carriers' own staff for walk-in passengers. **[FOUNDER]**
- **How passengers pay:** cash or online. **[FOUNDER]** Cash comes first, because online payment is not built in Condo Ride yet.
- **What sets it apart:** one seat can be sold several times on one trip, for different parts of the road.
- **What decides success:** carriers must record *every* sale in the app. If some tickets are still sold on paper, the seat map is wrong and two people get the same seat.
- **Before building:** the answers in section 12, above all whether a bus may pick up passengers on the way.

## 2. The main idea: one seat, sold by section

A trip is divided into sections between its stops. Each seat is free or sold on each section.

Example: Addis Ababa → Adama → Hawassa.

| Seat | Addis Ababa → Adama | Adama → Hawassa | What can be sold |
|---|---|---|---|
| 5 | Sold to Abebe | Free | Adama → Hawassa |
| 6 | Sold to Sara | Sold to Sara | Nothing |
| 9 | Free | Sold to Dawit | Addis Ababa → Adama |

- Seat 5 can be sold from Adama **as soon as Abebe books**, even days before departure. Nobody has to wait for the bus to reach Adama.
- Seats 5 and 9 each have a free section, but there is **no single seat for the whole way**. The app must not offer Addis Ababa → Hawassa on this trip.

Rules **[PROPOSED]**:

1. A passenger keeps the same seat for the whole ticket. Changing seats halfway is a later option.
2. A passenger who does not choose a seat gets the one that leaves the fewest gaps. A traveller to Adama gets a seat that is already sold from Adama, if there is one.
3. The same seat can never be sold twice for the same section. The database enforces this, not only the app.
4. If a passenger with a ticket to Hawassa leaves at Adama for good, the conductor marks "left early" after the passenger confirms it, and the seat can be sold from there. A person who only steps out for a break keeps the seat.

> The example uses Adama because it is easy to follow. Many Hawassa buses may turn south at Mojo without entering Adama. Use each carrier's real stops.

## 3. Users and what they may do

| Role | Who |
|---|---|
| Passenger | Anyone who books in the app |
| Walk-in passenger | Buys from the carrier's staff; needs a phone number but not the app |
| Owner | Holds the carrier account; may be one person with one minibus |
| Manager | Runs trips and staff for the owner |
| Ticket seller | Sells at a counter or terminal |
| Conductor | Checks tickets and sells on the road |
| Driver | Drives; sells only when the vehicle is stopped |
| Our staff | Approve carriers and routes, support, finance |

| May do | Owner | Manager | Seller | Conductor | Driver |
|---|---|---|---|---|---|
| Vehicles, drivers and staff | ✓ | ✓ | | | |
| Create and cancel trips | ✓ | ✓ | | | |
| Propose fares | ✓ | | | | |
| Sell a ticket | ✓ | ✓ | ✓ | Own trip | Own trip, stopped |
| Cancel a cash ticket (reason required) | ✓ | ✓ | Own sales, before departure | | |
| Board passengers, accept join requests | ✓ | ✓ | | Own trip | Own trip, stopped |
| See everybody's sales and cash | ✓ | ✓ | | | |
| See own sales and cash | ✓ | ✓ | ✓ | ✓ | ✓ |

One person may hold several roles; an owner who drives has all of them. Every person has their own login. Shared logins are not allowed, because the cash report depends on knowing who sold what.

## 4. Carriers

### 4.1 Who can join

| Carrier | Rule |
|---|---|
| Intercity bus company | With a valid licence and operator permit |
| Private owner of a bus or minibus | The same; the law allows individuals as well as companies |
| Former transport association | If it became a company and holds a permit |
| Licensed commercial car (up to 12 passengers) | If permitted between regions **[TO CONFIRM]** |
| City taxi or city minibus | Not on a city permit alone |
| Tour, rental or staff transport | Only if the permit allows selling single seats **[TO CONFIRM]** |
| Private (Code-2) car | No |

### 4.2 Checks before approval

- **Carrier:** business registration, transport business licence, operator permit, tax number, the owner's ID, and where to pay the money out.
- **Vehicle:** registration, inspection, insurance, photos, and the seat map checked against the photos.
- **Driver:** ID and a licence of the right class for the vehicle.
- **Route:** proof that the carrier may operate it.

Each document has an expiry date. An expired carrier, vehicle or driver document stops new trips. Trips that already have passengers go to our staff, who arrange a replacement or a refund.

### 4.3 Seat maps

- Our staff make templates for the common vehicle types. The carrier picks one and corrects it.
- A map shows the rows, the aisle, the doors and the seat numbers **as painted in the vehicle**.
- The driver's and conductor's seats are never for sale.
- The carrier may close a seat, for example a broken one.
- **Changing the vehicle:** passengers keep their seat number if it exists. Otherwise the app proposes a new seat and tells them. If the new vehicle has too few seats, the manager must solve that before confirming the change.

## 5. Trips

1. The carrier chooses an approved route, date, time, vehicle, stops and fares, once or repeating. The driver and conductor can be added later, but before boarding starts.
2. Departure times are fixed. Vehicles that normally leave when full can use a **conditional departure**: "leaves if at least N seats are sold by this time". Passengers see the condition before they book, and hear at the deadline whether the trip goes.
3. Every stop has a name, an exact boarding place and a planned time. Only places where stopping is allowed can be used **[TO CONFIRM]**.
4. The carrier can cancel a trip or report a delay. Every passenger gets a message, and an SMS when it matters.

**Fares.** In Condo Ride the platform sets all fares. That does not fit here, because carriers have their own approved tariffs. **[PROPOSED, `IC-04`]**

- The carrier enters a fare for each pair of stops.
- Our staff set a maximum per route, following the Ministry's tariff. A higher fare is refused.
- The price is **the same in the app and at the counter**. Otherwise passengers find the trip in the app and buy outside it.

## 6. Booking and selling

### 6.1 The passenger books in the app

Search (from, to, date) → list of trips → choose seats → name and phone for each traveller → pay or reserve → ticket.

- The list shows the carrier, vehicle type, departure and arrival, free seats for that part of the road, and the full price.
- One booking can hold several seats, each with its own traveller. Default limit: 5 seats.
- Chosen seats are held while the passenger pays. Default: 10 minutes.
- **Pay cash later:** the passenger reserves, and pays at the carrier's counter before a deadline shown in the app (default: 3 hours before departure). Unpaid seats are released. This is how the app works before online payment exists.

### 6.2 The carrier sells to a walk-in passenger **[FOUNDER]**

Open the trip → choose where the passenger gets on and off → pick a free seat → name and phone → cash or online → ticket.

| Payment | What happens |
|---|---|
| Cash | The seller confirms the money was received. The ticket is valid at once. |
| Online | The passenger gets a payment request on their own phone. The seat is held, and the ticket becomes valid when the payment arrives. The seller cannot mark it as paid. |

- The ticket goes to the passenger by SMS: carrier, date, time, stop, seat, ticket code and a link. No app is needed.
- The SMS also makes cheating harder: a passenger who paid but got no message can ask why.
- The sale must be quick, or sellers return to paper. **Target: under 30 seconds for one cash ticket.**

### 6.3 Selling on the way

- **Known in advance:** free sections are sold like any other seat, before departure.
- **After departure, in the app:** a passenger further along the road asks to join. The conductor accepts or declines. This keeps the Condo Ride rule that joining a started ride always needs acceptance. Automatic acceptance can be tested later (`IC-05`).
- **After departure, on the road:** the conductor sells to a person at the stop, as in 6.2.
- App requests for a stop close a set time before the vehicle gets there. Default: 20 minutes.
- Condo Ride hides a ride when its position is more than 60 seconds old. That is too strict on a highway with weak coverage. Here the arrival time is estimated from the last known position, marked as an estimate.

### 6.4 Weak or no internet

- **First version:** the manager may set aside seats for the conductor. They are closed to everybody else, so the conductor can sell them and record the sale when there is coverage.
- **Later:** the conductor's phone issues tickets for those seats without a connection.
- Checking tickets works offline from the first version: the passenger list is on the conductor's phone.
- Selling any *other* seat without a connection is not possible, because somebody else may be buying it at that moment.

## 7. Tickets and boarding

- One ticket per traveller, with a QR code and a short code for passengers without a smartphone.
- The conductor scans or types the code. The app shows the name, seat and where the person gets off.
- A used ticket cannot be used again.
- The conductor sees, for each stop, who gets on, who gets off, and which seats become free.
- A passenger who does not appear: after the waiting time the conductor marks "did not come", and the seat can be sold for the rest of the trip.

## 8. Money

### 8.1 Commission

The commission depends on **who created the booking**, not on how it was paid.

| Sale | Paid | Commission |
|---|---|---|
| Passenger books in the app | Online | Normal |
| Passenger reserves in the app | Cash at the counter | Normal |
| Carrier sells to a walk-in | Cash | **None** (starting assumption, `IC-02`) |
| Carrier sells to a walk-in | Online | None, but the carrier bears the payment provider's fee **[PROPOSED]** |

Example with **invented numbers**: a fare of ETB 800 and a commission of 8%. Twenty app bookings give 20 × 800 × 8% = **ETB 1,280**. Twenty-five walk-in sales on the same bus give nothing.

Consequences to accept or change:

- **We pay for walk-in tickets:** each one costs us at least one SMS and earns nothing. If the volume is high, a small fixed fee per ticket would cover it.
- **Carriers could avoid the commission** by cancelling an app reservation and selling the same seat as a walk-in. A report lists trips where the same phone number was cancelled and then sold by staff.

### 8.2 Who holds the money

- **Cash:** the carrier keeps it and owes us the commission on app bookings. As in Condo Ride, a carrier that owes too much is limited until it pays: passengers can no longer reserve with "pay cash". Walk-in sales continue, so the seat map stays right.
- **Online:** we receive it through the payment provider, keep the commission, and pay the carrier **after the trip**.
- The daily cash report shows for each seller: tickets sold, cash received, cash returned, and the amount to hand over.

### 8.3 Cancelling and changing

Starting values, to be agreed with the first carriers and checked by the lawyer (`IC-03`):

| Case | Passenger gets back |
|---|---|
| The carrier cancels, or the conditional trip does not go | Everything |
| Passenger cancels 24 hours or more before departure | Everything |
| 24 to 3 hours before | 80% |
| Less than 3 hours before, or does not come | Nothing |
| Passenger moves to another trip of the same carrier, 3 hours or more before | One change free; a price difference is paid or returned |
| Vehicle breaks down on the way | A replacement vehicle, or the fare for the part not travelled |

- The rules are shown before payment.
- Online payments are returned the way they were paid. Cash is returned by the carrier at the counter and recorded.

## 9. Safety, trust and personal data

- Trip sharing and the emergency button work as in Condo Ride.
- Ratings are for the carrier and the trip.
- Phone numbers of travellers are visible to the carrier's staff only for trips they work on, and only until shortly after the trip.
- Walk-in passengers did not accept our terms in an app. The ticket SMS links to a short notice about their data. The lawyer must confirm that this is enough.
- We collect name and phone only. An ID number is added only if the Ministry requires it.

## 10. How it fits the existing system

**[FOUNDER]** One backend, two apps. A copy of the backend would mean fixing everything twice.

| Part | Plan |
|---|---|
| Mobile | New app with passenger and carrier modes. It reuses the design components, sign-in, languages, Ethiopian time, offline queue, map and messages from `condo-mobile`. |
| Backend | `condo-backend-api`, with a new `carrier` module and extended `fleet`, `ride`, `booking`, `pricing` and `settlement` modules. |
| Admin console | `condo-admin`, with a new Intercity section. |
| Website | Later: search and booking for people without the app. |

**Exists today and can be reused:** phone sign-in, document checks with expiry, versioned routes with ordered stops, repeating trips, conditional departures, seats counted by section, joining a started ride, offline boarding with PIN and QR, live position, SOS, ledger, cash commission and limits, approvals and audit log. The routing data covers all of Ethiopia.

**Must change.** These are places where the current system assumes one driver with one car:

| Today | Needed |
|---|---|
| A ride needs a driver when it is published (`ride.rides.driver_id`) | A trip belongs to a carrier; the driver is assigned later |
| Commission debts belong to a driver (`settlement.commission_liabilities`, `driver_cash_positions`) | They belong to a carrier |
| A section stores only *how many* seats are taken (`ride.ride_segments.seats_reserved`) | It also stores *which* seat. The count stays as a cross-check. |
| The booker has an account and one active booking per ride (`booking.bookings`) | Staff sell many tickets on one trip, to people without accounts |
| A booking has a number of seats | A booking has travellers, each with a name, a seat and a ticket |
| Commission by route, vehicle type or everywhere (`pricing.commission_rules`) | Also by sales channel: app or carrier |
| Fares set only by the platform | Fares proposed by the carrier, up to a maximum |
| Vehicle types: car, minivan, minibus | Buses, with seat maps |

**Seat rule in the database:** one row per trip, section and seat number, with a unique index over the active rows. Reserving locks in the order of the technical design §10 (passenger → ride → bookings → segments), so both apps and the counter compete safely for the same seat.

**Keep the two products apart:** every route, trip and booking belongs to one product. Condo Ride's search, rules, prices and reports must never show Intercity trips, or the reverse. This separation comes first and is tested first, because Condo Ride will be live by then.

## 11. Releases

### Release 0 — Answers (no code)

Section 12. **Go on only if:** pickup on the way is allowed or the plan is changed; we know which permit we need; at least one bus company and three minibus owners agree in writing to record every sale in the app during the pilot.

### Release 1 — Cash pilot on one route

- Carrier accounts, checks, staff logins, vehicles, seat maps
- Trips, fares with a maximum, conditional departures
- Walk-in sales for cash, SMS tickets, seats set aside for the conductor
- Passenger app: search, choose a seat, reserve, pay cash at the counter
- Selling by section, and joining after departure
- Boarding, passenger list, daily cash report, cancellations, support

**Go on only if:** no seat was sold twice; at least 95% of the passengers counted on board had a ticket from the system; sellers use it without our help; carriers want to continue.

### Release 2 — Online payment

- Online payment for app bookings and walk-ins, refunds, payouts to carriers
- Needs milestone M6 of the [implementation plan](../IMPLEMENTATION_PLAN.md), which waits for the Chapa and ArifPay accounts

### Release 3 — Growth

- More routes and carriers, tickets issued offline, booking on the website, reports for the Ministry, connection to the national ticketing system if possible

### Not planned

Private cars, trips without a fixed route, instant taxi rides, prices that rise with demand, parcels, passenger wallets.

### Order with Condo Ride

Pilot Condo Ride first. Release 0 can run now, because it needs meetings and not code. Screens are designed in Figma and approved before they are built.

## 12. Questions to ask now

### The Ministry of Transport and Logistics

1. May a bus or minibus with an assigned route sell seats to passengers who board at towns on the way? Only at official stations?
2. Which permit does a company need that sells tickets for licensed carriers but owns no vehicles?
3. Must carriers use the national cross-country ticketing system? Can a private app connect to it?
4. What are the current tariffs or maximum fares? Do they apply to each section?
5. Do trip schedules and changes need approval before they are published? How long does it take?
6. May licensed commercial cars and minibuses carry passengers between regions, seat by seat?
7. Which trip and passenger data must be reported, in what form, and is a passenger's ID number required?

### Carriers

1. How do you sell tickets today, and who sells them? Do you already use a system?
2. How many seats are empty on a normal day, and on which part of the road?
3. What do you do now with seats that become free on the way? Who gets that money?
4. Would you record **every** sale in the app, including cash and sales on the road?
5. Would you leave at a fixed time? What is the smallest number of passengers you would leave with?
6. What commission is fair for a passenger *we* bring? For your own walk-in?
7. How quickly do you need the money from online sales?
8. Do your sellers and conductors have smartphones and data?

Question 3 may touch money that a driver or conductor keeps today. Ask owners and conductors separately.

### The lawyer and the tax adviser

1. Are we an agent of the carrier or the seller of the transport? Who issues the receipt, and who owes VAT?
2. May we hold passengers' money until the trip has ended?
3. Are the refund rules in 8.3 acceptable?
4. Who is liable, and which insurance applies, when a passenger is hurt?
5. Is the notice by SMS enough for the data of walk-in passengers?

## 13. Open decisions

| ID | Decision | Recommendation | Needed before |
|---|---|---|---|
| IC-01 | Name and brand | Its own name, not "Condo Ride" | Design |
| IC-02 | Commission, and fee on walk-in sales | None on walk-ins in the pilot; then compare with the SMS cost | Release 1 |
| IC-03 | Refund rules | Table in 8.3 | Release 1 |
| IC-04 | Who sets fares | Carrier, up to a maximum per route | Design |
| IC-05 | Joining a started trip: conductor accepts, or automatic | Conductor accepts in the pilot | Release 1 |
| IC-06 | First route and carriers | One route, one bus company, three or more minibus owners | Release 0 ends |
| IC-07 | Children without their own seat, and luggage | Follow the carrier's rule and show it before booking | Design |
| IC-08 | Languages | Amharic and English; Afaan Oromo and Sidaamu Afoo depending on the route | Design |

## 14. Main risks

| Risk | What we do |
|---|---|
| Carriers keep selling on paper | No commission on walk-ins, a sale in under 30 seconds, the owner's cash report; count passengers on board during the pilot |
| Pickup on the way is not allowed | Ask first. Then sell sections only between official stations. |
| The national system becomes the only one allowed | Ask first; offer to connect instead of competing |
| Staff who gain from cash today resist | The owner decides; every sale has a name and an SMS |
| Passengers reserve and do not pay | Payment deadline, a limit on unpaid reservations, online payment in Release 2 |
| Two products slow each other down | Condo Ride's pilot first; Release 0 costs no development |

## 15. The first version is right when

1. Two people try to buy the same seat for the same section at the same moment: exactly one gets it, whether they use the app or the counter.
2. A seat sold to a stop on the way can be bought from that stop, before and after departure.
3. A trip with free sections on different seats is not offered as one seat for the whole way.
4. A walk-in passenger without the app pays cash, gets an SMS, and boards with the code.
5. A seller cannot mark an online payment as received.
6. An unpaid reservation is released at its deadline, and the seat can be bought again.
7. The owner's cash report equals the sum of the cash tickets of each seller, less recorded refunds.
8. A walk-in sale creates no commission; an app reservation paid at the counter creates the normal one.
9. The conductor can check tickets in airplane mode.
10. A conductor sees only their own trip, and one carrier never sees another carrier's data.
11. No Intercity trip appears in Condo Ride, or the reverse.

## 16. Sources

- Road Transport Proclamation 1274/2022, https://mesfinbelachew.net/proclamations/1274_2022.pdf: scope (Art. 3), individuals and companies as carriers (Art. 2(5)), assigned routes (Art. 2(12)), approval of trip schedules (Art. 5(8)), fare caps (Art. 5(11)), licence and permit (Art. 6), data (Art. 7), associations becoming companies (Art. 11). It does not say which permit a ticketing platform needs. Ministry directives made under it were not found.
- National cross-country ticketing system, May 2025, https://capitalethiopia.com/2025/05/19/ethio-telecom-launches-digital-revolution-in-transport-sector/. Whether it is mandatory was not found.
- Other ticketing apps: Liyu Bus, https://shega.co/news/engida-travel-unveils-superapp-for-bus-ticketing-and-trip-management-in-ethiopia; Mengedegna, https://apps.apple.com/app/id1620853454; Smart Guzo, https://shega.co/post/selamtech-business-launches-smart-guzo-a-bus-e-ticketing-system. Their apps were not tried.
- Condo Ride [regulatory review](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) and [technical design §10](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md).

All default times, percentages and limits in this plan are starting values, not research results.
