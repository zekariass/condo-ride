# Condo Ride — Ethiopia Regulatory and Market Review

**Version:** 2.1 (updated for the two-mode operating model)
**Research date:** 2026-12-07
**Status:** Desk research to brief Ethiopian legal counsel and tax advisers. **This is not legal advice.** Every item marked *Unverified* or *Counsel* must be confirmed before Condo Ride relies on it (decision `D-01`).
**Related:** [Product requirements](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) · [Payments and financial architecture](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) · [Decision register](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md)

**Confidence levels**

- **Primary** — read in the primary legal text (Negarit Gazeta or the NBE directive text).
- **Secondary** — reported by a reputable law firm, official secondary publication or credible press; the primary text was not read.
- **Unverified** — not found or not confirmable; treat it as an open question.

---

## 1. Summary for decision makers

| # | Topic | Finding | Confidence | Product/design consequence |
|---|---|---|---|---|
| REG-01 | Platform licensing (Addis Ababa) | Ride-hailing platforms are registered and permitted by the **Addis Ababa Transport Bureau**. A 2024 report lists the permit conditions: trade licence, working trip-supervision software, **ECA approval**, and a dispatch phone number registered with a telecom operator. The Bureau has been revising its directive; about 44 companies are registered. | Secondary | A Bureau operator permit is a **pre-pilot gate**. Build the regulator data access/reporting capability. Obtain ECA approval. |
| REG-02 | Federal transport law | Road Transport Proclamation **1274/2022**: commercial passenger transport "with remuneration" requires a **transport business licence**. The Ministry monitors technology-platform transport, and operators must **share data with the Ministry's data centre**. Intra-city transport is under the city. | Primary | Paid carriage needs licensed operators. Data-sharing export (REG-01) is required. |
| REG-03 | Private cars | Paid carriage in privately registered (Code-2) cars was reported as not permitted for ride-hailing in 2022. In January 2026 the city classified ride-hailing cars as private vehicles, which is not an authorisation of carpooling. **Cost-sharing carpooling legality is unresolved.** | Secondary / Unverified | **Private-car carpooling stays disabled** until counsel clears it (`D-03`). Launch with licensed vehicles. |
| REG-04 | Stopping restrictions | January 2026: ride-hailing cars are **barred from bus terminals and stopping on main roads**, with fines up to ETB 4,000. A draft regulation on terminal use, mandatory GPS and vehicle identification was pending. | Secondary | **Pickup hubs must be lawful stopping places away from terminals and main-road stops.** Hub approval includes a compliance check. Keep GPS trails (already designed). |
| REG-05 | Minibuses | Minibus routes are **assigned** and fares are **city tariffs** (ETB 4.5–65, frozen in April 2026). The city is phasing out Code-1 minibus taxis in favour of buses. No rule was found allowing app booking of a route-assigned minibus off its route. | Primary (assigned routes) / Secondary (tariffs) / Unverified (app booking) | The `MINIBUS` category is enabled only for **contract/charter-permitted** operators (for example staff-service minibuses) after counsel confirms (`D-03`). |
| REG-06 | Driver licensing | Proclamation 1074/2018 and Regulation 494/2022. Proclamation 1274/2022 moved licence categories to Ministry directives. | Secondary | Licence grade per vehicle category and passenger use is configurable. Counsel confirms the required grade. |
| REG-07 | Motor insurance | Compulsory third-party insurance under Proclamation **799/2013**. Limits and passenger coverage were not verified. | Secondary / Unverified | Insurance certificate with expiry is required. Evaluate passenger accident cover (`D-26`). |
| REG-08 | Data protection | Personal Data Protection Proclamation **1321/2024** is in force with no grace period. ECA is the regulator. It requires **registration before processing**, a DPO for large-scale systematic monitoring, DPIAs for high-risk processing, **72-hour breach notification**, data subject rights, and cross-border transfer limits. **Art. 22: locally collected data must be stored on a server or data centre in Ethiopia.** Implementing directives and the registration portal were not yet issued as of July 2026. | Secondary (law-firm summaries with article numbers) | **Host personal data in Ethiopia** (`D-25`). ECA registration, a DPO, a location-tracking DPIA and a breach runbook are pre-pilot gates. Minimise personal data sent to foreign SaaS (push, error tracking, maps). |
| REG-09 | Digital ID | Fayda (Proclamation **1284/2023**) supports private **relying parties** (authentication/eKYC) under an agreement, with per-verification fees (since about August 2026). NBE mandated Fayda linkage for financial institutions (December 2025). There is no mandate for transport platforms. | Secondary | Use Fayda eKYC for driver onboarding if a relying-party agreement can be signed (`D-16`). Biometric data is sensitive data; prefer yes/no authentication plus demographics. |
| REG-10 | Payment instruments (wallets) | NBE Directive **ONPS/09/2023** (amended by **ONPS/10/2025**): no one may issue a payment instrument without an NBE licence or written authorisation. A **Limited Use Payment Instrument Issuer** *registration* exists for closed-loop instruments with these conditions: **ETB 5,000 maximum balance per account**, **ETB 5,000,000 total liabilities**, at par, no agents, no interest, **refundable in cash or transferable on request**, annual renewal and quarterly reporting. A full issuer licence needs **ETB 100M** capital, a trust account and **six-monthly security audits**. | Primary | The passenger deposited wallet stays **disabled** until counsel confirms a route (`D-05`). If registered as limited-use: enforce the per-account cap, total-liability monitoring and cash refund on request. Driver prepaid deposits must be **refundable on request** (`D-06`). |
| REG-11 | Platform holding driver fares | Not addressed directly. Collecting fares through licensed gateways and paying drivers is common practice among Addis ride-hailing companies, but its legal characterisation (agent collection versus a payment service) was not verified. | Unverified | Confirm the agent/collection model with counsel (`D-04`). Fallback: Chapa subaccount splits that pay the driver share directly (payments doc §3). |
| REG-12 | Credit | No standalone digital-lending or BNPL directive exists; the NBE plans one under its 2026–2030 digital payments strategy (draft). Lending is done by licensed banks, MFIs or issuers with NBE approval. Interest-free deferred payment for one's own service is probably not lending business, but this is unverified. | Primary (draft strategy) / Secondary / Unverified | Passenger credit stays disabled (`D-07`). The likely route is a licensed lender partner. |
| REG-13 | VAT | VAT Proclamation **1341/2024**: **15% standard rate**, **ETB 2,000,000 registration threshold**. Transport exemption scope (Schedule 2) is unverified. VAT Regulation **570/2025** reportedly requires **digital transport platforms to collect VAT on the total passenger fare and issue daily invoices** (single source). A 2026 Ministry of Revenues position on full-fare VAT was reported as under discussion. The earlier (2023) position: drivers exempt from TOT/VAT, with platforms charging VAT on commission. | Primary (rate, threshold) / Secondary (Reg. 570/2025, 2026 position) | The tax engine supports both **VAT on commission** and **VAT on the full fare**. Fares are displayed **including taxes**. Under the full-fare regime, VAT on cash fares becomes part of the driver's cash liability (payments doc §7). Decision `D-14` is a **pre-pilot gate**. |
| REG-14 | Withholding tax | Income Tax (Amendment) Proclamation **1395/2025**: 3% withholding on services above ETB 10,000 per contract (from August 2025). Application to per-ride driver payouts is unclear. | Secondary / Unverified | Withholding is configurable at payout and disabled until confirmed. |
| REG-15 | E-invoicing / receipts | Electronic Invoicing System Administration Directive **1142/2026** is in force, with a phased rollout (large taxpayers first). Regulation 570/2025 requires EFD/sales-register (QR) invoices for VAT-registered persons. | Secondary | Design receipts as tax documents. Integrate with the Ministry of Revenues e-invoicing system when Condo Ride falls in scope (`D-14`). |
| REG-16 | Consumer protection | Trade Competition and Consumers Protection Proclamation **813/2013**: display prices **including taxes**, issue a receipt for every sale, no misleading advertising or unfair practices. The Electronic Transaction Proclamation (likely **1205/2020**) requires pre-contract disclosure of identity, address, total price including taxes and fees, and a privacy policy; consumer rights cannot be waived. | Secondary | All-inclusive fare display, an immediate e-receipt, clear cancellation fees, and company identity and address in the app and terms. |
| REG-17 | Language | No general rule requiring Amharic app terms was found. Amharic is the federal working language. | Unverified | Publish terms and UI in **Amharic and English** anyway (market need). |
| REG-18 | App security | INSA publishes Mobile and Web Application Security Testing Requirements. Six-monthly audits are mandatory for payment instrument issuers. No general mandate for ride-hailing apps was found. ECA approval is reportedly a permit condition. | Primary (INSA document exists) / Secondary | Use the INSA requirements as the security test baseline. Commission an INSA (or INSA-recognised) audit before the pilot if required for the permit (`D-27`). |
| REG-19 | Payment providers | Chapa and ArifPay are payment gateways (payment system operators). Under the NBE licensing guide, payment system operators may not issue payment instruments. M-Pesa Ethiopia and Kacha hold issuer licences. | Secondary | The gateways process payments; they do not legalise a platform-held wallet. |

## 2. Transport regulation detail

### 2.1 Federal — Road Transport Proclamation No. 1274/2022 (Primary)

Source: scanned gazette copy, https://mesfinbelachew.net/proclamations/1274_2022.pdf

- **Art. 3 (scope).** Covers inter-regional roads. "Region" includes the Addis Ababa City Administration (Art. 2(37)), so intra-city services are governed by the city.
- **Art. 2(5).** Road transport service means carriage of passengers or goods "with remuneration". "Private commercial" transport is limited to an enterprise carrying its own employees or goods.
- **Art. 6(1).** Commercial road transport requires a transport business licence. Operator permits follow a Ministry directive (Art. 6(2)).
- **Art. 5(21).** The Ministry monitors commercial road transport services provided through technology-based platforms.
- **Art. 7(2).** Persons engaged in commercial road transport must provide data to the Ministry's data centre.
- **Art. 5(11).** The Ministry may set tariff caps for national commercial public transport.
- **Art. 10.** The Addis Ababa Transport Bureau is re-established as an independent city bureau.
- **Art. 11(4).** Transport associations had to re-form as business companies with operator permits.
- **Art. 9(4)–(5).** Repeal parts of the driver licensing proclamation (Arts. 7, 12 and the Annex), moving licence categories to Ministry directives.

### 2.2 Addis Ababa ride-hailing (Secondary; no current directive text found)

- **2019 — "Electronic Taxi Dispatch Service Control Directive".** Restricted ride-hailing to Code-01 taxi plates, banned Code-03 commercial plates, and required a Bureau licence and read-only database access for the Bureau. It was suspended about a month later. (Addis Fortune, 14 Sep 2019, https://addisfortune.news/city-bans-commercial-vehicles-from-taxi-hailing-services-ride-ethiopia)
- **2022 — City Council proclamation.** Gave the Transport Bureau the mandate over ride-hailing; 17 companies registered. (Addis Fortune, 2 Jul 2022, https://addisfortune.news/city-officials-renew-drive-to-breathe-down-on-ride-hailing-companies)
- **2022 — Industry lobbying** to recruit Code-2 private cars, implying these were not permitted. (Addis Fortune, 6 Aug 2022, https://addisfortune.news/ride-hailing-providers-plead-for-looser-oversight). An ITDP report (2022) records the Transport Authority stating that Code-2 and Code-3 cars would not be permitted. (https://africa.itdp.org/wp-content/uploads/2022/07/2.2-digital-van-service-for-addis-ababa.pdf)
- **June 2024 — permit conditions and re-registration.** Permit conditions: trade licence, trip-supervision software, ECA approval, registered dispatch number; directive under revision; re-registration of all companies; 42 registered. Taxi-hailing was reported exempt from TOT and VAT in the prior year. (Addis Fortune, 8 Jun 2024, https://addisfortune.news/riding-apps-high-on-demand-low-on-safety-affordability)
- **January 2026 — stopping restrictions.** Ride-hailing cars classified as private vehicles; barred from terminals and main roads, with stopping fines up to ETB 4,000. A draft regulation on terminal use, mandatory GPS and vehicle identification was with the City Justice Bureau; 44 companies registered, about 10–15 active. (Addis Fortune, 4 Jan 2026, https://addisfortune.news/ride-hailing-drivers-hit-roadblock-in-addis-abebas-urban-overhaul). Adoption of the draft is **unverified**.

**Not found:** fare caps or commission caps for ride-hailing; vehicle-age, office or driver-vetting rules; the number or text of the 2022 proclamation and any current directive.

### 2.3 Fit of Condo Ride's model to transport rules (analysis — Counsel)

- **Scheduled per-seat shared rides on registered routes** resemble both ride-hailing and scheduled public transport. Counsel must confirm which permit category applies. The Bureau may view directional, per-seat, scheduled service as public transport (a route service) rather than ride-hailing.
- **Instant Mode and route-undecided matching look more like conventional ride-hailing** because the driver may start without a fixed destination route and the first accepted passenger can establish the route. Counsel must confirm that the same permit covers both operating modes, including bounded pickup detours and passengers joining an existing journey.
- **Recurring commute services for residents** might fit a contract or staff-transport permit if organised with identifiable groups (for example corporate or community contracts). This could be the most defensible minibus model (`D-03`).
- Pickup hub and pickup-zone selection must respect the stopping restrictions (REG-04). Grouping nearby pickup points operationally does not remove the need for each actual boarding place to be lawful and identifiable.

## 3. Data protection detail — Proclamation No. 1321/2024 (Secondary)

Sources: Kiya Law, https://www.kiyalaw.com/insights/data-protection-proclamation-1321-2024-legal-update/ ; DLA Piper Data Protection, https://www.dlapiperdataprotection.com/?c=ET&t=law ; LawLab Africa on implementation status, https://www.lawlab.africa/analysis/ethiopia-enforcement-gap.html

| Obligation (article) | Condo Ride implementation |
|---|---|
| Lawful bases (Art. 7(2)); consent must be free, informed, specific, active and unbundled (Art. 8) | Use *contract* for core ride processing, including location during rides. Use separate, unbundled consents for marketing, trusted-contact sharing and analytics beyond operations. Keep versioned consent records. |
| Sensitive data (Art. 2(5), Art. 9) includes biometrics and criminal records | Avoid collecting biometrics. A police clearance (if required) is handled as sensitive: restricted access, written consent, short retention. |
| Children under 16 (Art. 11) | Minimum account age 18 (terms). Travelling minors only via a guardian booking (P2 booking for others), with no profiling. |
| Data subject rights (Arts. 24–32), including objection to solely automated decisions | Export/erase workflows. Matching is a recommendation and the passenger decides. Automated restrictions (cash restriction, no-show restriction) have human review on request. |
| Registration with ECA before processing (Arts. 33–38) | Pre-pilot gate. Track the portal's availability (`D-25`). |
| DPO for large-scale systematic monitoring (Art. 40) | Appoint a DPO (continuous GPS of drivers and riders). |
| DPIA for high-risk processing (Arts. 47–48) | DPIA for location tracking, trip sharing and driver vetting before the pilot. |
| Breach notification within 72 hours (Arts. 43–44) | Incident runbook with a 72-hour ECA and data-subject notification path. |
| Cross-border transfer limits (Arts. 18–21); **local storage (Art. 22)** | Host the primary database, object storage and backups in Ethiopia. Send foreign processors only the data they need (push tokens and minimal message text; no personal data in error reports; anonymised map requests). Document transfers and obtain ECA authorisation where needed. |
| Penalties: up to 4% of turnover; criminal liability | Compliance ownership at management level. |

## 4. Payments, wallets and credit detail (Primary for NBE directives)

Sources: ONPS/09/2023, https://nbe.gov.et/files/onps-09-2023-payment-instrument-issuer-amendment/ ; ONPS/10/2025, https://nbe.gov.et/wp-content/uploads/2025/05/ONPS102025-Oversight-of-the-Natioanl-Payment-System-Licensing-and-Authorization-of-Payment-Instrument-Issuer-Amendment-Directive.pdf ; NBE licensing guide, https://nbe.gov.et/wp-content/uploads/2023/04/A-complete-Guide-on-licensing-process.pdf

- **Framework.** National Payment System Proclamation 718/2011, as amended by 1282/2023 (which also opened payments to foreign investment). Directive ONPS/09/2023 (in force 6 Oct 2023) repealed ONPS/01/2020, 03/2021 and 06/2022. It was amended by ONPS/10/2025 (in force 12 May 2025).
- **Definitions.**
  - A *payment instrument* is issued against receipt of Birr and enables the holder to obtain money, goods or services (Art. 2(24)).
  - *Electronic money* is accepted by persons other than the issuer and redeemable in cash (Art. 2(11)).
- **Limited Use Payment Instrument Issuer** (Arts. 2(19), 14) — a registration, not an exemption. Conditions:
  - used entirely within the issuer's premises or online systems, for the issuer's main business;
  - ETB 5,000 maximum per account and ETB 5,000,000 total liabilities;
  - at par; no agents; no interest or return;
  - refundable in cash or transferable on request (Art. 14(12));
  - ETB 2,000 application fee; annual renewal; quarterly reporting including fraud and cyber incidents.
  - Art. 14(2)(g) also references acceptance "digitally or in not less than fifty branches".
- **Full issuer licence:** ETB 100M minimum capital (ONPS/10/2025); safeguarding in a trust account (Art. 15(2)); six-monthly security audits; interoperability via the national switch; shareholding limits (40% individual and 60% aggregate caps, with exceptions).
- **Regulatory sandbox:** Directive FS/01/2026 (16 Nov 2026) is listed on the NBE site. Eligibility of non-licensed fintechs is **unverified** (the 2025 draft was limited to licensed institutions).

**Analysis for counsel (not established law)**

1. A **passenger deposited balance** spent on rides delivered by independent drivers may be "accepted by persons other than the issuer", which points towards e-money and therefore a licensed issuer. Whether the agent model (Condo Ride as the seller of the booking service) keeps it within limited use is the key question.
2. **Driver prepaid deposits** used only to pay Condo Ride's own commission are the strongest limited-use candidate. They must still be refundable on request and capped at ETB 5,000 per account if they are a payment instrument.
3. **Driver earnings payable** is money collected on behalf of drivers. This is likely characterised as agent collection rather than issuing an instrument, but it is unverified.
4. **Promotional credits** granted free and with no cash value are probably not payment instruments, as they are not issued against receipt of Birr. This is untested.
5. **Credit:** lending requires a licensed entity. Limited-use issuers may not pay interest and full issuers may not run unrelated businesses. Banking Business Proclamation 1360/2024 and the microfinance framework (Proclamation 626/2009) apply.

## 5. Tax detail

- **VAT Proclamation 1341/2024** (August 2024; repealed 285/2002): 15% rate (Art. 8(2)); ETB 2M registration threshold (Art. 12(2)); deemed-supplier rule for non-resident platforms (Art. 25), not obviously relevant to ride-hailing. Schedule 2 exemption for local passenger transport: **unverified** (conflicting reports, Addis Insight, 29 Aug 2024).
- **VAT Regulation 570/2025:** reported to require digital transport platforms to collect VAT on total passenger fees and issue daily invoices (https://ethiodata.et/ethiopia-value-added-tax-regulation-no-570-2025/ — single source; its date is inconsistent across sources).
- **2026 position:** commentary on a Ministry of Revenues letter applying VAT to the full fare, described as under discussion (Capital, 11 Oct 2026, https://capitalethiopia.com/2026/10/11/taxing-ride-hailing-fairly-protecting-drivers-and-everyday-mobility-in-ethiopia/).
- **Withholding:** Proclamation 1395/2025, 3% on services above ETB 10,000 per contract (EY, https://taxnews.ey.com/news/2025-2542).
- **E-invoicing:** Directive 1142/2026 (https://www.vatcalc.com/ethiopia/ethiopia-adopts-e-invoicing-framework/).
- **Drivers' income tax:** the Addis revenue bureau collects income tax from ride-hailing drivers (Addis Fortune, 2024). Condo Ride may be asked to share driver earnings data; design an export.

**Design impact.** Full-fare VAT would add up to 15% to passenger prices, or cut driver income, and would make cash rides carry a VAT remittance obligation. The pricing engine and ledger support both regimes (payments doc §7). The business must model both before setting fares (`D-09`, `D-14`).

## 6. Market context

| Topic | Finding | Confidence |
|---|---|---|
| Time convention | The common clock counts hours from about 06:00 (07:00 international = "1 o'clock") in daytime and nighttime cycles; subtract 6 hours from EAT. The Ethiopian calendar (13 months) is in daily use. Sources: https://en.wikipedia.org/wiki/Time_in_Ethiopia ; https://www.africa.upenn.edu/eue_web/time.htm | Secondary |
| Timezone | EAT, UTC+3, `Africa/Addis_Ababa`, no daylight saving (IANA tz database) | Secondary |
| Emergency numbers | Police 991, ambulance (Red Cross) 907, Addis fire and emergency 939; 911/112 reliability unclear. Sources: UK FCDO https://www.gov.uk/foreign-travel-advice/ethiopia/getting-help ; Australian Smartraveller https://www.smartraveller.gov.au/destinations/africa/ethiopia | Secondary; confirm locally (`D-20`) |
| Competitors | Feres, Ride, ZayRide, Yango, Little, Seregela, Adika and others; about 44 registered and 10–15 active (Jan 2026). Reported commissions: Ride 12%, Feres 8% (2022). Base fares raised from ETB 100 to 130 (Mar 2025). Roughly 100,000–135,000 ride-hailing drivers; Addis carries about 99% of national ride-hailing. | Secondary |
| Minibus fares | City tariff of ETB 4.5–65 per ride, frozen in April 2026 despite fuel price rises (Addis Fortune, 10 Apr 2026, https://addisfortune.news/addis-abeba-taxi-fares-stay-frozen-while-fuel-costs-soar) | Secondary |
| Mobile money | telebirr about 58.6M users (H1 FY2025/26) to about 60.6M; M-Pesa Ethiopia about 29M registered (about 5.7M 90-day active). CBE Birr figures not verified. | Secondary |
| Fuel prices | Several increases in 2025–26, while minibus tariffs stayed frozen | Secondary |

**Pricing implication [ASSUMPTION].** Condo Ride's per-seat shared fare must sit between the minibus tariff (single digits to tens of birr) and a private ride-hailing trip (a base fare of about ETB 130 plus distance). Route and directional research in Phase 0 must establish willingness to pay, including weaker return-direction demand (`D-09`).

## 7. Pre-pilot regulatory gates

These must be closed, with evidence recorded in the decision register, before real passengers travel:

1. Transport Bureau operator permit (or written confirmation of the applicable category) for Condo Ride's model — REG-01, REG-02.
2. Eligible vehicle and operator types confirmed — REG-03, REG-05, REG-06.
3. Insurance requirements confirmed, with a passenger cover decision — REG-07.
4. ECA approval (permit condition) and data-protection registration (or documented status if the portal is still unavailable); DPO appointed; DPIA done; Ethiopian hosting in place — REG-08, REG-18.
5. Tax registration and VAT regime confirmed; receipt format approved — REG-13 to REG-16.
6. Legal opinion on the money-flow model (agent collection, driver prepaid deposits) — REG-10, REG-11.
7. Consumer terms, privacy policy and cancellation policy (Amharic and English) approved — REG-16, REG-17.
8. Merchant agreements with Chapa and ArifPay signed, covering payouts and refunds — REG-19 and the payments document.

## 8. Questions for counsel

1. The text and number of the 2022 Addis Ababa ride-hailing proclamation and the current Bureau directive: licence conditions, data sharing, fares and commission, and vehicle and driver rules.
2. Which permit category fits registered-route, per-seat, scheduled shared rides, and does the same category cover Instant Mode, first-accepted-request route establishment, bounded detours and passengers joining existing journeys?
3. Status of the January 2026 draft city regulation (terminals, GPS, vehicle ID).
4. Whether privately registered cars may carry paying or cost-sharing passengers.
5. Whether minibuses can be chartered or contracted through an app for off-route corridors, and under which permit.
6. Driver licence grades required for paid carriage under Regulation 494/2022 and Ministry directives.
7. Proclamation 799/2013 limits and passenger coverage; whether a passenger accident policy is required or advisable.
8. Wallets: limited-use eligibility for (a) passenger deposits, (b) driver prepaid deposits; status of (c) collected driver earnings and (d) promotional credits; and sandbox eligibility under FS/01/2026.
9. Whether interest-free "ride now, pay later" is regulated lending; lender-partner structures.
10. VAT: the Schedule 2 exemption, Regulation 570/2025 platform duties, and the status of the 2026 full-fare position; withholding on payouts; e-invoicing scope.
11. ECA data-protection registration timing, DPO and DPIA triggers, localisation, and permitted foreign processors (push, error tracking, maps).
12. Whether ECA or INSA approval or audit is a formal permit condition.
13. The Electronic Transaction Proclamation number and its platform obligations; any Amharic-language or ETB-pricing requirements.

---

**End of Regulatory and Market Review**
