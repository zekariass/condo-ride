import "server-only";

/**
 * M4 cash commission part of the dev mock (see server.ts), following API §2.9.7 and §2.9.8:
 *
 * - FINANCE_OFFICER asks, FINANCE_APPROVER decides, never on their own request (403 OWN_REQUEST); OPERATIONS_MANAGER reads
 *   positions without approvals; PLATFORM_ADMIN reads the checks.
 * - A request changes nothing (202). Approving carries it out; when that is not possible any more, the request stays
 *   PENDING and the approver gets the problem (409). A wrong version is 412, somebody else's withdrawal 403 NOT_OWNER. A second open request of a type for the same target is INVALID_STATE.
 * - Requests end after 14 days. One of the seeded ones has just run out and is still PENDING, as before the hourly job.
 * - A transaction number is used once per method, unless its request was rejected, withdrawn or expired.
 * - (I) endpoints need a key and answer a repeat with the stored answer.
 *
 * Accounts: finance@condoride.et asks, approver@condoride.et decides, pricing@condoride.et can do both but not on the same
 * request, ops@condoride.et reads balances (password dev-password, code 123456).
 */
import { randomBytes, randomUUID } from "node:crypto";

import type { RawResponse } from "../api";
import type { FieldError } from "../api-types";
import type { Money } from "../api-types-m3a";
import type {
  Approval,
  ApprovalDetails,
  ApprovalType,
  CashPosition,
  CashState,
  EligibilityChange,
  EvidenceType,
  FinanceChecks,
  Liability,
  PaymentMethod,
  Refund,
  RefundReason,
  Transaction,
} from "../api-types-m4";
import { EVIDENCE_TYPES } from "../api-types-m4";
import { birr } from "../money";
import { addisDay, EVIDENCE_MAX, isDay, isReference, LIMIT_MAX, LIMIT_MIN, normaliseReference, OVERRIDE_DAYS, PAID_DAYS_BACK, PAYMENT_MAX, PAYMENT_MIN, sniffType, statusNow } from "../payments";
import { accountById, pdfOf, type Account } from "./m2";
import { decideReward } from "./m7c";
import { invalid, ok, problem } from "./util";

type Limits = { maxRides: number; maxAmount: number };
type Driver = {
  id: string;
  name: string;
  phone: string;
  own: Limits | null;
  overrideUntil?: string;
  prepaid: number;
  liabilities: Liability[];
  transactions: Transaction[];
  history: EligibilityChange[];
  eligible: boolean;
};
type Stored = Omit<Approval, "mine" | "requestedBy" | "decidedBy"> & { requestedBy: string; decidedBy?: string; driverId?: string; liabilityId?: string; evidenceId?: string };
type Evidence = { id: string; by: string; contentType: EvidenceType; sizeBytes: number; body?: Uint8Array; approvalId?: string; refundId?: string };
/** `state` and `approvalId` follow from the requests. */
type StoredRefund = Omit<Refund, "state" | "approvalId" | "needsApproval"> & { phone: string; evidenceId?: string };
type State = {
  general: Limits;
  generalSince: string;
  drivers: Driver[];
  approvals: Stored[];
  evidence: Map<string, Evidence>;
  links: Map<string, { evidenceId: string; put: boolean; expiresAt: number }>;
  answers: Map<string, { body: string; response: RawResponse }>;
  checks: FinanceChecks;
  refunds: StoredRefund[];
};

const DAY = 86_400_000;
const WARNING_AT_PERCENT = 80;
/** Of a refund, in santim; a larger one needs a second person. */
const ALONE_UP_TO = 100_000;
const GENERAL: Approval["target"] = { type: "GENERAL", id: "GENERAL", label: "All drivers" };
const LINK_TTL = 5 * 60_000;
const iso = (ms: number) => new Date(ms).toISOString();
const uuid = (prefix: string, n: number) => `${prefix}00000-0000-4000-8000-${String(n).padStart(12, "0")}`;
const FINANCE = "5a000000-0000-4000-8000-000000000011";
const APPROVER = "5a000000-0000-4000-8000-000000000012";
const PRICING = "5a000000-0000-4000-8000-000000000013";

const ROUTES = [
  { code: "R-12", nameEn: "Ayat → Meskel Sq.", nameAm: "አያት → መስቀል አደባባይ" },
  { code: "R-12R", nameEn: "Meskel Sq. → Ayat", nameAm: "መስቀል አደባባይ → አያት" },
];
const PLATES = ["3-AA 45871", "3-B 20714"];
const FIRST = ["Bekele", "Hiwot", "Tariku", "Meseret", "Girma", "Selamawit", "Fikru", "Almaz", "Dereje", "Tigist"];

/** The API writes this when the officer adds no note. */
const TRANSFER_REASON: Record<PaymentMethod, string> = { BANK_TRANSFER: "Bank transfer received", TELEBIRR: "Telebirr transfer received" };

function seed(): State {
  const now = Date.now();
  const state: State = {
    general: { maxRides: 10, maxAmount: 100_000 },
    generalSince: "2026-12-01T06:00:00Z",
    drivers: [],
    approvals: [],
    evidence: new Map(),
    links: new Map(),
    answers: new Map(),
    checks: { lastRun: { at: iso(now - 9 * 3_600_000), ok: false, findings: [{ check: "POSITIONS_MATCH_LIABILITIES", count: 1, repaired: 1 }] } },
    refunds: [],
  };
  /** `trips`: commission in santim per trip, oldest first; [amount, still owed] when partly paid. */
  const add = (name: string, phone: string, trips: (number | [number, number])[], extra: Partial<Driver> = {}) => {
    const n = state.drivers.length + 1;
    const d: Driver = { id: uuid("8a0", n), name, phone, own: null, prepaid: 0, liabilities: [], transactions: [], history: [], eligible: true, ...extra };
    trips.forEach((trip, i) => {
      const [amount, owed] = Array.isArray(trip) ? trip : [trip, trip];
      const at = iso(now - (trips.length - i) * 0.6 * DAY - n * 60_000);
      const route = ROUTES[i % 2];
      const rideId = uuid("8b0", n * 1000 + i);
      d.liabilities.push({
        id: uuid("8c0", n * 1000 + i),
        rideId,
        route,
        plate: PLATES[n % 2],
        completedAt: at,
        cashFares: birr(Math.round(amount / 15) * 100),
        amount: birr(amount),
        outstanding: birr(owed),
        status: owed === 0 ? "SETTLED" : owed < amount ? "PARTIALLY_SETTLED" : "OPEN",
      });
      d.transactions.push({ id: randomUUID(), at, type: "COMMISSION", amount: birr(amount), rideId, routeCode: route.code });
      if (owed < amount) d.transactions.push({ id: randomUUID(), at: iso(Date.parse(at) + 3_600_000), type: "PAYMENT", amount: birr(amount - owed), reference: `FT${26000 + n * 10 + i}`, approvalId: randomUUID() });
    });
    state.drivers.push(d);
    d.eligible = stateOf(state, d) !== "RESTRICTED";
    if (!d.eligible || d.overrideUntil) d.history.push(change(d, false, "RIDE_COMPLETED", iso(now - 7 * 3_600_000)));
    if (d.overrideUntil) d.history.unshift(change(d, true, "OVERRIDE_SET", iso(now - 5 * 3_600_000), APPROVER));
    return d;
  };
  const abebe = add("Abebe K.", "+251911347214", [0, 0].map((x) => [10_800, x] as [number, number]).concat([[10_800, 3_600]] as [number, number][]).concat([11_200, 12_600, 13_400, 12_200, 13_800, 12_600, 12_400, 12_200].map((x) => [x, x] as [number, number])));
  const mulugeta = add("Mulugeta T.", "+251911220880", [10_250, 10_250, 10_250, 10_250, 10_250, 10_250, 10_250, 10_250]);
  const sara = add("Sara D.", "+251911504031", [17_000, 17_000, 17_500, 17_500, 17_500, 17_500, 17_000], { overrideUntil: iso(Date.parse(`${addisDay(now, 5)}T20:59:59Z`)) });
  const yonas = add("Yonas H.", "+251911918447", [10_800, 10_800], { own: { maxRides: 15, maxAmount: 150_000 }, prepaid: 0 });
  add("Hanna M.", "+251922700112", [], { prepaid: 8_500 });
  for (let i = 0; i < 31; i++) {
    const trips = i % 6 === 5 ? 0 : 1 + (i % 5);
    add(`${FIRST[i % 10]} ${"ABDEFGHKLMNST"[i % 13]}.`, `+2519${String(30_000_000 + i * 137_411)}`, Array.from({ length: trips }, (_, k) => 1_550 + ((i * 7 + k * 3) % 11) * 100));
  }

  const receipt = (reference: string, amount: string) => {
    const body = pdfOf(["Transfer receipt (sample)", `Transaction: ${reference}`, `Amount: ETB ${amount}`, "To: Condo Ride", "Dev mock document. Not a real receipt."]);
    const e: Evidence = { id: `evidence-${randomUUID()}`, by: FINANCE, contentType: "application/pdf", sizeBytes: body.length, body };
    state.evidence.set(e.id, e);
    return e.id;
  };
  const ask = (type: ApprovalType, by: string, daysAgo: number, target: Approval["target"], details: ApprovalDetails, reason: string, extra: Partial<Stored> = {}) => {
    const at = now - daysAgo * DAY;
    const a: Stored = { id: randomUUID(), type, status: "PENDING", target, details, reason, requestedBy: by, requestedAt: iso(at), expiresAt: iso(at + 14 * DAY), version: 0, ...extra };
    if (a.evidenceId) state.evidence.get(a.evidenceId)!.approvalId = a.id;
    state.approvals.push(a);
  };
  const of = (d: Driver): Approval["target"] => ({ type: "DRIVER", id: d.id, label: d.name });
  const paid = (d: Driver, amount: number, method: PaymentMethod, reference: string, extra: Partial<Stored> = {}): [Approval["target"], ApprovalDetails, string, Partial<Stored>] => [
    of(d),
    { amount: birr(amount), method, reference, paidOn: addisDay(now, -1), evidenceUrlAvailable: true, outstanding: birr(owedBy(d)) },
    TRANSFER_REASON[method],
    { driverId: d.id, evidenceId: receipt(reference, (amount / 100).toFixed(2)), ...extra },
  ];
  const back = (name: string, phone: string, amount: number, reason: RefundReason, code: string, daysAgo: number, sent?: { method: PaymentMethod; reference: string }) => {
    const n = state.refunds.length + 1;
    const at = now - daysAgo * DAY;
    state.refunds.push({
      id: uuid("9a0", n),
      passenger: { id: uuid("9b0", n), name, phoneMasked: `+2519******${phone.slice(-2)}` },
      phone,
      amount: birr(amount),
      reason,
      owedSince: iso(at),
      booking: { id: uuid("9c0", n), code, routeCode: ROUTES[n % 2].code, pickupAt: iso(at + 0.5 * DAY) },
      payment: { amount: birr(amount), at: iso(at - 0.2 * DAY), provider: "ARIFPAY", reference: `CR0K7Q2MX${n}`, providerReference: `AP-8821340${n}` },
      sent: sent && { ...sent, sentOn: addisDay(now), recordedBy: { id: FINANCE, name: accountById(FINANCE)?.fullName ?? "" }, recordedAt: iso(now - 3_600_000) },
      evidenceId: sent && receipt(sent.reference, (amount / 100).toFixed(2)),
    });
  };
  back("Hana Tesfaye", "+251911200271", 12_000, "PASSENGER_CANCELLED", "CR-7KQ2M", 3);
  back("Dawit Mekonnen", "+251911300604", 148_000, "RIDE_CANCELLED", "CR-P4X8D", 2);
  back("Meron Alemu", "+251922400118", 18_000, "PAID_TOO_LATE", "CR-2WN6T", 1);
  back("Yonas Haile", "+251933500447", 15_000, "PAID_TWICE", "CR-9HB3F", 0);
  back("Saba Girma", "+251911600935", 9_000, "PASSENGER_CANCELLED", "CR-4TR7C", 5, { method: "TELEBIRR", reference: "CLK5T2Q9AB" });

  ask("MANUAL_SETTLEMENT", FINANCE, 0.1, ...paid(abebe, 60_000, "BANK_TRANSFER", "FT26359ABC1"));
  ask("CASH_OVERRIDE", FINANCE, 1, of(mulugeta), { until: iso(Date.parse(`${addisDay(now, 6)}T20:59:59Z`)), currentMaxRides: 10, currentMaxAmount: birr(100_000), outstanding: birr(owedBy(mulugeta)) }, "Transfer sent, the bank is closed until Monday.", { driverId: mulugeta.id });
  ask("CASH_LIMITS", PRICING, 2, GENERAL, { maxRides: 12, maxAmount: birr(120_000), currentMaxRides: 10, currentMaxAmount: birr(100_000) }, "Most drivers pay weekly and reach 10 trips by Friday.");
  // Ran out half an hour ago; the hourly job has not closed it yet.
  ask("MANUAL_SETTLEMENT", FINANCE, 14 + 1 / 48, ...paid(sara, 50_000, "TELEBIRR", "9KD2L0QX"));
  const done = (daysAgo: number, status: Approval["status"], extra: Partial<Stored> = {}): Partial<Stored> => ({ status, version: 1, decidedBy: status === "EXPIRED" ? undefined : status === "WITHDRAWN" ? FINANCE : APPROVER, decidedAt: iso(now - daysAgo * DAY), ...extra });
  ask("MANUAL_SETTLEMENT", FINANCE, 6, ...paid(yonas, 40_000, "TELEBIRR", "8AB1C2DE", done(5.5, "EXECUTED")));
  const trip = mulugeta.liabilities[2];
  ask(
    "LIABILITY_REVERSAL",
    FINANCE,
    8,
    { type: "LIABILITY", id: trip.id, label: mulugeta.name },
    { amount: trip.amount, outstanding: trip.outstanding, rideId: trip.rideId, routeCode: trip.route.code },
    "The driver says the trip did not take place.",
    done(7, "REJECTED", { liabilityId: trip.id, driverId: mulugeta.id, decisionReason: "Two passengers rated this trip, so it did take place." }),
  );
  ask("MANUAL_SETTLEMENT", FINANCE, 20, ...paid(yonas, 10_000, "BANK_TRANSFER", "FT26100OLD1", done(6, "EXPIRED")));
  // Enough old decisions for a second page.
  for (let i = 0; i < 28; i++) {
    const d = state.drivers[5 + i];
    ask("CASH_OVERRIDE", FINANCE, 31 + i, of(d), { until: iso(now - (25 + i) * DAY), currentMaxRides: 10, currentMaxAmount: birr(100_000), outstanding: birr(90_000) }, "The bank was closed.", { driverId: d.id, ...done(30 + i, "EXECUTED") });
  }
  return state;
}

const g = globalThis as unknown as { __condoAdminMockM4?: State };
const db = () => (g.__condoAdminMockM4 ??= seed());

// ---------- accounts ----------

const open = (l: Liability) => l.status === "OPEN" || l.status === "PARTIALLY_SETTLED";
const owedBy = (d: Driver) => d.liabilities.filter(open).reduce((sum, l) => sum + l.outstanding.amountMinor, 0);
const limitsOf = (s: State, d: Driver) => d.own ?? s.general;

function stateOf(s: State, d: Driver): CashState {
  const { maxRides, maxAmount } = limitsOf(s, d);
  if (d.overrideUntil && Date.parse(d.overrideUntil) > Date.now()) return "OVERRIDE";
  const rides = d.liabilities.filter(open).length;
  const owed = owedBy(d);
  if (rides >= maxRides || owed >= maxAmount) return "RESTRICTED";
  return rides * 100 >= maxRides * WARNING_AT_PERCENT || owed * 100 >= maxAmount * WARNING_AT_PERCENT ? "NEAR_LIMIT" : "OK";
}

const change = (d: Driver, eligible: boolean, reason: string, at: string, by?: string): EligibilityChange => ({
  at,
  eligible,
  reason,
  unsettledRides: d.liabilities.filter(open).length,
  outstanding: birr(owedBy(d)),
  by: by ? accountById(by)?.fullName : undefined,
});

function recompute(s: State, d: Driver, reason: string, by?: string) {
  const eligible = stateOf(s, d) !== "RESTRICTED";
  if (eligible !== d.eligible) d.history.unshift(change(d, eligible, reason, iso(Date.now()), by));
  d.eligible = eligible;
}

const position = (s: State, d: Driver): CashPosition => {
  const { maxRides, maxAmount } = limitsOf(s, d);
  const unpaid = d.liabilities.filter(open);
  const state = stateOf(s, d);
  return {
    driver: { id: d.id, name: d.name, phoneMasked: `+251 9•• ••• ${d.phone.slice(-3)}` },
    unsettledRides: unpaid.length,
    maxRides,
    outstanding: birr(owedBy(d)),
    maxOutstanding: birr(maxAmount),
    prepaid: birr(d.prepaid),
    state,
    overrideUntil: state === "OVERRIDE" ? d.overrideUntil : undefined,
    oldestOwedSince: unpaid[0]?.completedAt,
    ownLimits: !!d.own,
  };
};

const log = (d: Driver, tx: Omit<Transaction, "id" | "at">) => d.transactions.push({ id: randomUUID(), at: iso(Date.now()), ...tx });

/** Oldest first. @return what is left */
function allocate(d: Driver, amount: number): number {
  let left = amount;
  for (const l of d.liabilities.filter(open)) {
    const part = Math.min(left, l.outstanding.amountMinor);
    if (!part) break;
    left -= part;
    l.outstanding = birr(l.outstanding.amountMinor - part);
    l.status = l.outstanding.amountMinor ? "PARTIALLY_SETTLED" : "SETTLED";
  }
  return left;
}

// ---------- approvals ----------

const view = (a: Stored, me: Account): Approval => {
  const { driverId, liabilityId, evidenceId, requestedBy, decidedBy, ...rest } = a;
  void driverId;
  void liabilityId;
  void evidenceId;
  const person = (id: string) => ({ id, name: accountById(id)?.fullName ?? "Former staff member" });
  return { ...rest, requestedBy: person(requestedBy), decidedBy: decidedBy ? person(decidedBy) : undefined, mine: requestedBy === me.id };
};

const CLOSED = "This commission is already closed.";
const conflict = (detail: string) => problem(409, "INVALID_STATE", { detail });
const has = (a: Account, ...roles: string[]) => a.roles.some((r) => roles.includes(r.role));

/** @return a problem when it can no longer be done; the request then stays open */
function execute(s: State, a: Stored): RawResponse | null {
  if (a.type === "REWARD_START" || a.type === "REWARD_BUDGET" || a.type === "REWARD_REVERSAL") return decideReward(a.type, a.target.id, a.details, accountById(a.decidedBy!)?.fullName);
  if (a.type === "REFUND_SENT") {
    const refund = s.refunds.find((x) => x.id === a.target.id)!;
    if (refund.sent) return conflict("This refund was already recorded as sent.");
    send(refund, a.requestedBy, a.details.method!, a.details.reference!, a.details.paidOn!, a.evidenceId!);
    return null;
  }
  const d = s.drivers.find((x) => x.id === a.driverId);
  const reason = {
    MANUAL_SETTLEMENT: "PAYMENT_RECEIVED",
    LIABILITY_REVERSAL: "COMMISSION_REVERSED",
    LIABILITY_WRITE_OFF: "COMMISSION_WRITTEN_OFF",
    CASH_OVERRIDE: a.details.until ? "OVERRIDE_SET" : "OVERRIDE_REMOVED",
    CASH_LIMITS: "LIMITS_CHANGED",
  }[a.type];
  switch (a.type) {
    case "MANUAL_SETTLEMENT": {
      const amount = a.details.amount!.amountMinor;
      const rest = allocate(d!, amount);
      log(d!, { type: "PAYMENT", amount: birr(amount), approvalId: a.id, reference: a.details.reference });
      d!.prepaid += rest;
      if (rest) log(d!, { type: "TO_PREPAID", amount: birr(rest), approvalId: a.id });
      break;
    }
    case "LIABILITY_REVERSAL":
    case "LIABILITY_WRITE_OFF": {
      const l = d!.liabilities.find((x) => x.id === a.liabilityId)!;
      const reversal = a.type === "LIABILITY_REVERSAL";
      if (l.status === "REVERSED" || l.status === "WRITTEN_OFF" || (!reversal && !open(l))) return conflict(CLOSED);
      const paid = l.amount.amountMinor - l.outstanding.amountMinor;
      const outstanding = l.outstanding.amountMinor;
      l.outstanding = birr(0);
      l.status = reversal ? "REVERSED" : "WRITTEN_OFF";
      log(d!, { type: reversal ? "CORRECTION" : "WRITE_OFF", amount: reversal ? l.amount : birr(outstanding), rideId: l.rideId, routeCode: l.route.code, approvalId: a.id });
      if (reversal && paid) {
        const rest = allocate(d!, paid);
        log(d!, { type: "TO_PREPAID", amount: birr(paid), approvalId: a.id });
        if (paid - rest) log(d!, { type: "FROM_PREPAID", amount: birr(paid - rest) });
        d!.prepaid += rest;
      }
      break;
    }
    case "CASH_OVERRIDE":
      if (a.details.until && Date.parse(a.details.until) <= Date.now()) return conflict("The end of the exception must be in the future, at most 30 days ahead. Ask for it again with a new date.");
      d!.overrideUntil = a.details.until ?? undefined;
      break;
    case "CASH_LIMITS": {
      const limits = a.details.maxRides ? { maxRides: a.details.maxRides, maxAmount: a.details.maxAmount!.amountMinor } : null;
      if (d) d.own = limits;
      else {
        s.general = limits!;
        s.generalSince = iso(Date.now());
        s.drivers.forEach((x) => recompute(s, x, reason, a.decidedBy));
      }
    }
  }
  if (d) recompute(s, d, reason, a.decidedBy);
  return null;
}

function ask(s: State, me: Account, type: ApprovalType, target: Approval["target"], details: ApprovalDetails, reason: string, extra: Partial<Stored>): RawResponse {
  const now = Date.now();
  if (s.approvals.some((a) => a.type === type && a.target.id === target.id && statusNow(a, now) === "PENDING")) return conflict("There is already an open request of this kind. Wait for its decision, or withdraw it first.");
  const a: Stored = { id: randomUUID(), type, status: "PENDING", target, details, reason, requestedBy: me.id, requestedAt: iso(now), expiresAt: iso(now + 14 * DAY), version: 0, ...extra };
  s.approvals.push(a);
  return ok(view(a, me), 202);
}

/** For the rewards (m7c.ts). */
export const askAboutReward = (me: Account, type: ApprovalType, target: Approval["target"], details: ApprovalDetails, reason: string): RawResponse => ask(db(), me, type, target, details, reason, {});

/** Types of the open requests about a programme or about something that was given. */
export const openAbout = (targetId: string): ApprovalType[] => db().approvals.filter((a) => a.target.id === targetId && statusNow(a, Date.now()) === "PENDING").map((a) => a.type);

// ---------- requests ----------

function text(errors: FieldError[], value: unknown, optional = false): string {
  const v = String(value ?? "").trim();
  if (!v && optional) return "";
  if (v.length < 5 || v.length > 500) errors.push({ field: "reason", message: "must be 5–500 characters" });
  return v;
}

function money(errors: FieldError[], field: string, value: unknown, min: number, max: number): Money {
  const m = value as Money | undefined;
  if (!m || !Number.isSafeInteger(m.amountMinor) || m.currency !== "ETB" || m.amountMinor < min || m.amountMinor > max)
    errors.push({ field, message: `must be between ${min} and ${max} santim` });
  return m ?? birr(0);
}

function settlement(s: State, me: Account, d: Driver, b: Record<string, unknown>): RawResponse {
  const errors: FieldError[] = [];
  const now = Date.now();
  const amount = money(errors, "amount", b.amount, PAYMENT_MIN, PAYMENT_MAX);
  const method = b.method as PaymentMethod;
  if (method !== "BANK_TRANSFER" && method !== "TELEBIRR") errors.push({ field: "method", message: "unknown method" });
  const reference = normaliseReference(String(b.reference ?? ""));
  if (!isReference(reference)) errors.push({ field: "reference", message: "must be 3 to 64 letters, digits or / . _ # -" });
  const paidOn = String(b.paidOn ?? "");
  if (!isDay(paidOn) || paidOn > addisDay(now) || paidOn < addisDay(now, -PAID_DAYS_BACK)) errors.push({ field: "paidOn", message: "must be today or up to 60 days back" });
  const reason = text(errors, b.reason, true);
  if (errors.length) return invalid(errors);
  const used = s.approvals.some((a) => a.type === "MANUAL_SETTLEMENT" && a.details.method === method && a.details.reference === reference && ["PENDING", "EXECUTED"].includes(statusNow(a, now)));
  if (used) return problem(409, "REFERENCE_ALREADY_USED");
  const evidence = s.evidence.get(String(b.evidenceId));
  if (!evidence || evidence.by !== me.id) return invalid([{ field: "evidenceId", message: "unknown evidence" }]);
  // Also when that request was turned down.
  if (evidence.approvalId) return conflict("This file already belongs to a request. Upload it again.");
  if (!evidence.body) return conflict("The file has not been uploaded yet.");
  if (sniffType(evidence.body) !== evidence.contentType) return invalid([{ field: "evidenceId", message: `the file is not a valid ${evidence.contentType}` }]);
  const res = ask(
    s,
    me,
    "MANUAL_SETTLEMENT",
    { type: "DRIVER", id: d.id, label: d.name },
    { amount, method, reference, paidOn, evidenceUrlAvailable: true, outstanding: birr(owedBy(d)) },
    reason || TRANSFER_REASON[method],
    { driverId: d.id, evidenceId: evidence.id },
  );
  if (res.status === 202) evidence.approvalId = (res.body as Approval).id;
  return res;
}

function limits(s: State, me: Account, d: Driver | null, b: Record<string, unknown>): RawResponse {
  const errors: FieldError[] = [];
  const reason = text(errors, b.reason);
  const current = d ? limitsOf(s, d) : s.general;
  const details: ApprovalDetails = { currentMaxRides: current.maxRides, currentMaxAmount: birr(current.maxAmount), outstanding: d ? birr(owedBy(d)) : undefined };
  if (d && b.useGeneral === true) {
    if (!d.own) return conflict("This driver already has the general limits.");
  } else {
    const rides = b.maxRides as number;
    if (!Number.isInteger(rides) || rides < 1 || rides > 100) errors.push({ field: "maxRides", message: "must be between 1 and 100" });
    details.maxRides = rides;
    details.maxAmount = money(errors, "maxAmount", b.maxAmount, LIMIT_MIN, LIMIT_MAX);
  }
  if (errors.length) return invalid(errors);
  return ask(s, me, "CASH_LIMITS", d ? { type: "DRIVER", id: d.id, label: d.name } : GENERAL, details, reason, { driverId: d?.id });
}

// ---------- refunds ----------

const send = (x: StoredRefund, by: string, method: PaymentMethod, reference: string, sentOn: string, evidenceId: string) =>
  Object.assign(x, { sent: { method, reference, sentOn, recordedBy: { id: by, name: accountById(by)?.fullName ?? "" }, recordedAt: iso(Date.now()) }, evidenceId });

function refundView(s: State, x: StoredRefund): Refund {
  const { phone, evidenceId, ...rest } = x;
  void phone;
  void evidenceId;
  const approvalId = s.approvals.find((a) => a.target.id === x.id && statusNow(a, Date.now()) === "PENDING")?.id;
  return { ...rest, approvalId, needsApproval: x.amount.amountMinor > ALONE_UP_TO, state: x.sent ? "SENT" : approvalId ? "WAITS_FOR_APPROVAL" : "TO_SEND" };
}

function recordSent(s: State, me: Account, x: StoredRefund, b: Record<string, unknown>): RawResponse {
  const errors: FieldError[] = [];
  const now = Date.now();
  if (x.sent) return conflict("This refund was already recorded as sent.");
  const method = b.method as PaymentMethod;
  if (method !== "BANK_TRANSFER" && method !== "TELEBIRR") errors.push({ field: "method", message: "unknown method" });
  const reference = normaliseReference(String(b.reference ?? ""));
  if (!isReference(reference)) errors.push({ field: "reference", message: "must be 3 to 64 letters, digits or / . _ # -" });
  const sentOn = String(b.sentOn ?? "");
  if (!isDay(sentOn) || sentOn > addisDay(now) || sentOn < addisDay(Date.parse(x.owedSince))) errors.push({ field: "sentOn", message: `must be from ${addisDay(Date.parse(x.owedSince))} to today` });
  if (errors.length) return invalid(errors);
  const asked = s.approvals.some((a) => a.type === "REFUND_SENT" && a.details.method === method && a.details.reference === reference && ["PENDING", "EXECUTED"].includes(statusNow(a, now)));
  if (asked || s.refunds.some((r) => r.sent?.method === method && r.sent.reference === reference)) return problem(409, "REFERENCE_ALREADY_USED");
  const evidence = s.evidence.get(String(b.evidenceId));
  if (!evidence || evidence.by !== me.id) return invalid([{ field: "evidenceId", message: "unknown evidence" }]);
  if (evidence.approvalId || evidence.refundId) return conflict("This file already belongs to a request. Upload it again.");
  if (!evidence.body) return conflict("The file has not been uploaded yet.");
  if (sniffType(evidence.body) !== evidence.contentType) return invalid([{ field: "evidenceId", message: `the file is not a valid ${evidence.contentType}` }]);
  if (x.amount.amountMinor <= ALONE_UP_TO) {
    send(x, me.id, method, reference, sentOn, evidence.id);
    evidence.refundId = x.id;
  } else {
    const details: ApprovalDetails = { amount: x.amount, method, reference, paidOn: sentOn, evidenceUrlAvailable: true, bookingCode: x.booking.code };
    const res = ask(s, me, "REFUND_SENT", { type: "REFUND", id: x.id, label: x.passenger.name }, details, `Sent back by ${method === "TELEBIRR" ? "telebirr" : "bank transfer"}`, { evidenceId: evidence.id });
    if (res.status !== 202) return res;
    evidence.approvalId = (res.body as Approval).id;
  }
  return ok(refundView(s, x));
}

// ---------- receipts ----------

const link = (s: State, evidenceId: string, put: boolean) => {
  const sig = randomBytes(18).toString("base64url");
  const expiresAt = Date.now() + LINK_TTL;
  s.links.set(sig, { evidenceId, put, expiresAt });
  return { url: `/dev-storage/${evidenceId}?X-Amz-Signature=${sig}`, expiresAt: iso(expiresAt) };
};

function linked(id: string, sig: string | null, put: boolean): Evidence | null {
  const s = db();
  const found = sig ? s.links.get(sig) : undefined;
  return found && found.evidenceId === id && found.put === put && found.expiresAt > Date.now() ? s.evidence.get(id)! : null;
}

/** For /dev-storage: the receipt behind a signed link, or null when the id is not one of a receipt. */
export function mockReceipt(id: string, sig: string | null): { status: number; contentType?: string; body?: Uint8Array } | null {
  if (!id.startsWith("evidence-")) return null;
  const e = linked(id, sig, false);
  return e?.body ? { status: 200, contentType: e.contentType, body: e.body } : { status: 403 };
}

/** The signature pins the type and the length, as in the real storage. @return the HTTP status */
export function mockUpload(id: string, sig: string | null, contentType: string | null, body: Uint8Array): number {
  const e = linked(id, sig, true);
  if (!e || contentType !== e.contentType || body.length !== e.sizeBytes) return 403;
  e.body = body;
  return 200;
}

// ---------- dispatcher ----------

const page = <T>(items: T[], q: URLSearchParams): RawResponse => {
  const limit = Math.min(Math.max(Number(q.get("limit") ?? 20) || 20, 1), 100);
  const start = Number(q.get("cursor") ?? 0);
  if (!Number.isInteger(start) || start < 0) return invalid([{ field: "cursor", message: "is not valid" }]);
  return ok({ items: items.slice(start, start + limit), nextCursor: start + limit < items.length ? String(start + limit) : undefined });
};

type Ctx = { method: string; p: string; q: URLSearchParams; b: Record<string, unknown>; me: Account; idempotencyKey?: string };

/** Finance endpoints, or null when the path is not one of them. */
export function handleM4(ctx: Ctx): RawResponse | null {
  if (!/^\/(finance|cash-positions|cash-limits|approvals|liabilities|refunds)(\/|$)/.test(ctx.p)) return null;
  const { method, p, b, me, idempotencyKey: key } = ctx;
  if (method !== "POST" || p === "/finance/checks/run") return handle(ctx);
  if (!key || !/^[A-Za-z0-9-]{16,64}$/.test(key)) return problem(400, "IDEMPOTENCY_KEY_REQUIRED");
  const { answers } = db();
  const scope = `${me.id} ${p} ${key}`;
  const body = JSON.stringify(b);
  const stored = answers.get(scope);
  if (stored) return stored.body === body ? stored.response : problem(409, "IDEMPOTENCY_KEY_REUSED");
  const response = handle(ctx);
  answers.set(scope, { body, response });
  return response;
}

function handle({ method, p, q, b, me }: Ctx): RawResponse {
  const s = db();
  const officer = has(me, "FINANCE_OFFICER");
  const finance = officer || has(me, "FINANCE_APPROVER");
  const forbidden = () => problem(403, "FORBIDDEN");
  const notFound = () => problem(404, "NOT_FOUND");
  const get = method === "GET";
  const now = Date.now();

  if (p === "/finance/checks" && get) return finance || has(me, "PLATFORM_ADMIN") ? ok(s.checks) : forbidden();
  if (p === "/finance/checks/run" && !get) {
    if (!finance) return forbidden();
    s.checks = { lastRun: { at: iso(now), ok: true, findings: [] } };
    return ok(s.checks);
  }
  if (!finance && !has(me, "OPERATIONS_MANAGER")) return forbidden();

  if (p === "/finance/summary" && get) {
    const views = s.drivers.map((d) => position(s, d));
    const month = addisDay(now).slice(0, 7);
    const sum = (types: Transaction["type"][]) =>
      birr(s.drivers.flatMap((d) => d.transactions).filter((x) => types.includes(x.type) && addisDay(Date.parse(x.at)).startsWith(month)).reduce((n, x) => n + x.amount.amountMinor, 0));
    return ok({
      outstanding: birr(views.reduce((n, v) => n + v.outstanding.amountMinor, 0)),
      driversOwing: views.filter((v) => v.outstanding.amountMinor > 0).length,
      driversRestricted: views.filter((v) => v.state === "RESTRICTED").length,
      driversNearLimit: views.filter((v) => v.state === "NEAR_LIMIT").length,
      pendingApprovals: s.approvals.filter((a) => a.status === "PENDING").length,
      commissionThisMonth: sum(["COMMISSION"]),
      settledThisMonth: sum(["PAYMENT", "FROM_PREPAID"]),
      refundsToSend: s.refunds.filter((x) => !x.sent).length,
    });
  }

  if (p === "/finance/evidence" && !get) {
    if (!officer) return forbidden();
    const errors: FieldError[] = [];
    if (!EVIDENCE_TYPES.includes(b.contentType as EvidenceType)) errors.push({ field: "contentType", message: "must be JPEG, PNG or PDF" });
    const size = b.sizeBytes as number;
    if (!Number.isInteger(size) || size < 1 || size > EVIDENCE_MAX) errors.push({ field: "sizeBytes", message: "must be at most 10 MB" });
    if (errors.length) return invalid(errors);
    const e: Evidence = { id: `evidence-${randomUUID()}`, by: me.id, contentType: b.contentType as EvidenceType, sizeBytes: size };
    s.evidence.set(e.id, e);
    const { url, expiresAt } = link(s, e.id, true);
    return ok({ evidenceId: e.id, upload: { url, headers: { "Content-Type": e.contentType }, expiresAt } }, 201);
  }

  if (p === "/cash-limits") {
    if (!finance) return forbidden();
    if (!get) return officer ? limits(s, me, null, b) : forbidden();
    const pending = s.approvals.find((a) => a.type === "CASH_LIMITS" && a.target.type === "GENERAL" && statusNow(a, now) === "PENDING");
    return ok({ maxRides: s.general.maxRides, maxAmount: birr(s.general.maxAmount), since: s.generalSince, pending: pending ? view(pending, me) : undefined, driversWithOwnLimits: s.drivers.filter((d) => d.own).length, warningAtPercent: WARNING_AT_PERCENT });
  }

  if (p === "/cash-positions" && get) {
    const status = q.get("status") ?? "OWING";
    const query = (q.get("query") ?? "").trim().toLowerCase();
    const digits = query.replace(/\D/g, "");
    const byPhone = digits.length >= 4 && /^[\d\s+]+$/.test(query);
    const items = s.drivers
      .filter((d) => !query || (byPhone ? d.phone.includes(digits.replace(/^0/, "")) : d.name.toLowerCase().includes(query)))
      .map((d) => position(s, d))
      .filter((v) => status === "ALL" || (status === "OWING" ? v.outstanding.amountMinor > 0 : status === "OWN_LIMITS" ? v.ownLimits : v.state === status))
      .sort((x, y) => y.outstanding.amountMinor - x.outstanding.amountMinor || x.driver.id.localeCompare(y.driver.id));
    return page(items, q);
  }

  const dm = p.match(/^\/cash-positions\/([^/]+)(?:\/(liabilities|transactions|settlements|override|limits))?$/);
  if (dm) {
    const d = s.drivers.find((x) => x.id === decodeURIComponent(dm[1]));
    if (!d) return notFound();
    const target: Approval["target"] = { type: "DRIVER", id: d.id, label: d.name };
    if (get && !dm[2]) {
      const pending = s.approvals.filter((a) => a.driverId === d.id && statusNow(a, now) === "PENDING").map((a) => view(a, me));
      return ok({ ...position(s, d), pending: finance ? pending : undefined, history: d.history.slice(0, 20) });
    }
    if (get && dm[2] === "liabilities") {
      const closed = q.get("status") === "CLOSED";
      const items = d.liabilities.filter((l) => open(l) !== closed);
      return page(closed ? items.toReversed() : items, q);
    }
    if (get && dm[2] === "transactions") {
      const items = d.transactions.toSorted((x, y) => y.at.localeCompare(x.at));
      return page(finance ? items : items.map((x) => ({ ...x, approvalId: undefined, reference: undefined })), q);
    }
    if (get) return notFound();
    if (!officer) return forbidden();
    if (dm[2] === "settlements") return settlement(s, me, d, b);
    if (dm[2] === "limits") return limits(s, me, d, b);
    if (dm[2] === "override") {
      const errors: FieldError[] = [];
      const end = b.end === true;
      const until = Date.parse(String(b.until));
      if ((b.until == null) !== end) errors.push({ field: "until", message: "send either until or end: true" });
      else if (!end && !(until > now && until <= now + OVERRIDE_DAYS * DAY)) errors.push({ field: "until", message: "must be in the next 30 days" });
      const reason = text(errors, b.reason);
      if (errors.length) return invalid(errors);
      if (end && stateOf(s, d) !== "OVERRIDE") return conflict("This driver has no active override.");
      const { maxRides, maxAmount } = limitsOf(s, d);
      return ask(s, me, "CASH_OVERRIDE", target, { until: end ? undefined : iso(until), currentMaxRides: maxRides, currentMaxAmount: birr(maxAmount), outstanding: birr(owedBy(d)) }, reason, { driverId: d.id });
    }
    return notFound();
  }

  const lm = p.match(/^\/liabilities\/([^/]+)\/(reversal|write-off)$/);
  if (lm && !get) {
    if (!officer) return forbidden();
    const d = s.drivers.find((x) => x.liabilities.some((l) => l.id === decodeURIComponent(lm[1])));
    const l = d?.liabilities.find((x) => x.id === decodeURIComponent(lm[1]));
    if (!d || !l) return notFound();
    const errors: FieldError[] = [];
    const reason = text(errors, b.reason);
    if (errors.length) return invalid(errors);
    if (l.status === "REVERSED" || l.status === "WRITTEN_OFF" || (lm[2] === "write-off" && !open(l))) return conflict(CLOSED);
    return ask(
      s,
      me,
      lm[2] === "reversal" ? "LIABILITY_REVERSAL" : "LIABILITY_WRITE_OFF",
      { type: "LIABILITY", id: l.id, label: d.name },
      { amount: l.amount, outstanding: l.outstanding, rideId: l.rideId, routeCode: l.route.code },
      reason,
      { driverId: d.id, liabilityId: l.id },
    );
  }

  // Operations managers read positions, not approvals.
  if (!finance) return forbidden();
  if (p === "/refunds" && get) {
    const sent = q.get("status") === "SENT";
    const query = (q.get("query") ?? "").toUpperCase().replace(/[\s-]/g, "");
    const items = s.refunds
      .filter((x) => !!x.sent === sent && (!query || x.booking.code.replace("-", "").endsWith(query.replace(/^CR/, "")) || (/^\+?\d{4,}$/.test(query) && x.phone.endsWith(query.replace(/^\+|^0/, "")))))
      .toSorted((x, y) => (sent ? y.sent!.recordedAt.localeCompare(x.sent!.recordedAt) : x.owedSince.localeCompare(y.owedSince)));
    return page(items.map((x) => refundView(s, x)), q);
  }
  if (p === "/refunds/summary" && get) {
    const total = (items: StoredRefund[]) => birr(items.reduce((n, x) => n + x.amount.amountMinor, 0));
    const waiting = s.refunds.filter((x) => !x.sent);
    const sent = s.refunds.filter((x) => x.sent);
    return ok({
      toSend: waiting.length,
      amountToSend: total(waiting),
      waitingSince: waiting.map((x) => x.owedSince).sort()[0],
      sentThisMonth: sent.length,
      amountSentThisMonth: total(sent),
      approvalAbove: birr(ALONE_UP_TO),
    });
  }
  const rm = p.match(/^\/refunds\/([^/]+)(?:\/(contact|evidence|sent))?$/);
  if (rm) {
    const x = s.refunds.find((y) => y.id === decodeURIComponent(rm[1]));
    if (!x) return notFound();
    if (rm[2] === "sent" && !get) return officer ? recordSent(s, me, x, b) : forbidden();
    if (!get) return notFound();
    if (!rm[2]) return ok(refundView(s, x));
    if (rm[2] === "contact") return officer ? ok({ phone: x.phone }) : forbidden();
    return x.evidenceId ? ok({ ...link(s, x.evidenceId, false), contentType: s.evidence.get(x.evidenceId)!.contentType }) : notFound();
  }
  if (p === "/approvals" && get) {
    const status = q.get("status");
    const decided = status === "DECIDED";
    const at = (a: Stored) => (decided ? a.decidedAt! : a.requestedAt);
    const items = s.approvals
      .filter((a) => (!status || (decided ? a.status !== "PENDING" : a.status === status)) && (!q.get("type") || a.type === q.get("type")) && (!q.get("targetId") || a.target.id === q.get("targetId")))
      .sort((x, y) => at(y).localeCompare(at(x)))
      .map((a) => view(a, me));
    return page(items, q);
  }
  const am = p.match(/^\/approvals\/([^/]+)(?:\/(approve|reject|withdraw|evidence))?$/);
  if (!am) return notFound();
  const a = s.approvals.find((x) => x.id === decodeURIComponent(am[1]));
  if (!a) return notFound();
  if (get) {
    if (!am[2]) return ok(view(a, me));
    if (am[2] !== "evidence" || !a.evidenceId) return notFound();
    return ok({ ...link(s, a.evidenceId, false), contentType: s.evidence.get(a.evidenceId)!.contentType });
  }
  const mine = a.requestedBy === me.id;
  if (am[2] === "withdraw") {
    if (!mine) return problem(403, "NOT_OWNER", { detail: "Only the person who asked can withdraw a request." });
  } else {
    if (!has(me, "FINANCE_APPROVER")) return forbidden();
    if (mine) return problem(403, "OWN_REQUEST");
  }
  const status = statusNow(a, now);
  if (status === "EXPIRED") return conflict("Nobody decided on this request in time. Ask again.");
  if (status !== "PENDING") return conflict("This request has already been decided or withdrawn.");
  if (b.version !== a.version) return problem(412, "PRECONDITION_FAILED");
  if (am[2] === "reject") {
    const errors: FieldError[] = [];
    const reason = text(errors, b.reason);
    if (errors.length) return invalid(errors);
    Object.assign(a, { status: "REJECTED", decisionReason: reason });
  } else if (am[2] === "withdraw") a.status = "WITHDRAWN";
  else {
    a.decidedBy = me.id;
    const failed = execute(s, a);
    if (failed) {
      a.decidedBy = undefined;
      return failed;
    }
    a.status = "EXECUTED";
  }
  a.decidedBy = me.id;
  a.decidedAt = iso(now);
  a.version += 1;
  return ok(view(a, me));
}
