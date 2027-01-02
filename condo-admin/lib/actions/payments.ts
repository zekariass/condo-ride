"use server";

import { refresh } from "next/cache";

import {
  createEvidence,
  approveApproval,
  getApproval,
  getPosition,
  getRefundContact,
  listApprovals,
  listLiabilities,
  listPositions,
  listRefunds,
  listTransactions,
  recordSentRefund,
  requestCorrection,
  rejectApproval,
  requestDriverLimits,
  requestGeneralLimits,
  requestOverride,
  requestSettlement,
  runChecks,
  viewEvidence,
  viewRefundEvidence,
  withdrawApproval,
} from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import {
  EVIDENCE_TYPES,
  POSITION_FILTERS,
  REFUND_FILTERS,
  type Approval,
  type CashPosition,
  type EvidenceLink,
  type EvidenceTicket,
  type EvidenceType,
  type Liability,
  type LiabilityFilter,
  type Page,
  type PaymentMethod,
  type PositionFilter,
  type Refund,
  type RefundContact,
  type RefundFilter,
  type Transaction,
} from "@/lib/api-types-m4";
import { birr, formatBirr } from "@/lib/money";
import {
  addisDay,
  endOfAddisDay,
  EVIDENCE_MAX,
  isDay,
  isReference,
  lastOverrideDay,
  LIMIT_MAX,
  LIMIT_MIN,
  LIMIT_RIDES_MAX,
  normaliseReference,
  PAID_DAYS_BACK,
  PAYMENT_MAX,
  PAYMENT_MIN,
  REASON_MAX,
  REASON_MIN,
  statusNow,
} from "@/lib/payments";
import { t } from "@/lib/strings";

/**
 * Server Actions for A08 payments. The API checks the roles, refuses decisions on one's own request and writes the audit
 * log; these actions shape the input. Amounts arrive as integer santim and are checked again here.
 *
 * `key` is the idempotency key of one attempt (components/payments/use-submission.ts).
 */

type Data<T> = { ok: true; data: T } | ActionError;
type Done = { ok: true } | ActionError;

const PAGE_SIZE = 25;
const f = t.payments.form;

const bad = (field: string, message: string): ActionError => ({ ok: false, code: "VALIDATION_FAILED", message, fieldErrors: { [field]: message } });

async function read<T>(call: () => Promise<T>): Promise<Data<T>> {
  try {
    return { ok: true, data: await call() };
  } catch (err) {
    return toActionError(err);
  }
}

async function write(call: () => Promise<unknown>): Promise<Done> {
  try {
    await call();
  } catch (err) {
    const e = toActionError(err);
    // Somebody else was faster: show what is true now behind the dialog.
    if (e.code === "INVALID_STATE" || e.code === "PRECONDITION_FAILED" || e.code === "NOT_FOUND") refresh();
    return e;
  }
  refresh();
  return { ok: true };
}

/** Server Action arguments come from the browser: only a safe integer in the range is an amount. */
const amountError = (minor: unknown, min: number, max: number): string | null =>
  typeof minor !== "number" || !Number.isSafeInteger(minor) ? f.pay.amountInvalid : minor < min || minor > max ? f.pay.amountRange(formatBirr(min), formatBirr(max)) : null;

const reasonOf = (text: unknown): string | null => {
  const value = String(text ?? "").trim();
  return value.length >= REASON_MIN && value.length <= REASON_MAX ? value : null;
};

// ---------- lists ----------

export async function listPositionsAction(status: PositionFilter, query: string, cursor: string): Promise<Data<Page<CashPosition>>> {
  const filter = POSITION_FILTERS.find((x) => x === status) ?? "OWING";
  return read(() => listPositions({ status: filter, query: query.trim().slice(0, 100) || undefined, cursor, limit: PAGE_SIZE }));
}

export async function listLiabilitiesAction(driverId: string, status: LiabilityFilter, cursor: string): Promise<Data<Page<Liability>>> {
  return read(() => listLiabilities(driverId, status === "CLOSED" ? "CLOSED" : "OPEN", cursor, PAGE_SIZE));
}

export async function listTransactionsAction(driverId: string, cursor: string): Promise<Data<Page<Transaction>>> {
  return read(() => listTransactions(driverId, cursor, PAGE_SIZE));
}

export async function listApprovalsAction(status: "PENDING" | "DECIDED", cursor: string): Promise<Data<Page<Approval>>> {
  return read(() => listApprovals({ status: status === "DECIDED" ? "DECIDED" : "PENDING", cursor, limit: PAGE_SIZE }));
}

export async function listRefundsAction(status: RefundFilter, query: string, cursor: string): Promise<Data<Page<Refund>>> {
  const filter = REFUND_FILTERS.find((x) => x === status) ?? "TO_SEND";
  return read(() => listRefunds({ status: filter, query: query.trim().slice(0, 100) || undefined, cursor, limit: PAGE_SIZE }));
}

/** What the driver owes now, for whoever reviews a payment. At most the 100 oldest trips. */
export async function standingAction(driverId: string): Promise<Data<{ position: CashPosition; open: number[] }>> {
  return read(async () => {
    const [position, open] = await Promise.all([getPosition(driverId), listLiabilities(driverId, "OPEN", undefined, 100)]);
    return { position, open: open.items.map((l) => l.outstanding.amountMinor) };
  });
}

// ---------- decisions ----------

/** {@link write} for one approval, with the refusals that mean something else here than elsewhere in the console. */
async function decide(call: () => Promise<Approval>): Promise<Done> {
  const res = await write(call);
  if (res.ok) return res;
  if (res.code === "PRECONDITION_FAILED") return { ...res, detail: `${t.payments.review.changed} ${t.payments.review.reload}` };
  if (res.code === "NOT_OWNER") return { ...res, detail: t.payments.review.notOwner };
  return res;
}

/**
 * `version` is the one on screen: a request that changed since is refused. INVALID_STATE has two meanings: somebody else
 * decided, or the change itself is no longer possible. In the second case the request still waits, and the answer has the
 * code CHANGE_IMPOSSIBLE, which is this console's own.
 */
export async function approveAction(id: string, version: number, key: string): Promise<Done> {
  const res = await decide(() => approveApproval(id, { version }, key));
  if (res.ok || !["INVALID_STATE", "NOT_FOUND", "VALIDATION_FAILED"].includes(res.code)) return res;
  const current = await read(() => getApproval(id));
  return current.ok && current.data.version === version && statusNow(current.data, Date.now()) === "PENDING" ? { ...res, code: "CHANGE_IMPOSSIBLE" } : res;
}

export async function rejectAction(id: string, version: number, reason: string, key: string): Promise<Done> {
  const value = reasonOf(reason);
  if (!value) return bad("reason", f.reasonLength);
  return decide(() => rejectApproval(id, { version, reason: value }, key));
}

export async function withdrawAction(id: string, version: number, key: string): Promise<Done> {
  return decide(() => withdrawApproval(id, { version }, key));
}

/** Returned to the browser only: nothing stores the link. Every call is audited, so the viewer asks once per opening. */
export async function viewReceiptAction(approvalId: string): Promise<Data<EvidenceLink>> {
  return read(() => viewEvidence(approvalId));
}

/** The same for the receipt of a refund that was sent. */
export async function viewRefundReceiptAction(refundId: string): Promise<Data<EvidenceLink>> {
  return read(() => viewRefundEvidence(refundId));
}

/** The full phone number; the API records who looked. */
export async function refundContactAction(refundId: string): Promise<Data<RefundContact>> {
  return read(() => getRefundContact(refundId));
}

// ---------- requests: 202, and nothing changes until somebody else approves ----------

export async function createReceiptAction(contentType: EvidenceType, sizeBytes: number, key: string): Promise<Data<EvidenceTicket>> {
  if (!EVIDENCE_TYPES.includes(contentType)) return bad("evidenceId", f.pay.receiptType);
  if (!Number.isSafeInteger(sizeBytes) || sizeBytes < 1 || sizeBytes > EVIDENCE_MAX) return bad("evidenceId", f.pay.receiptSize);
  return read(() => createEvidence({ contentType, sizeBytes }, key));
}

export type PaymentInput = { amountMinor: number; method: PaymentMethod; reference: string; paidOn: string; evidenceId: string; note: string };

export async function requestPaymentAction(driverId: string, input: PaymentInput, key: string): Promise<Done> {
  const amountBad = amountError(input.amountMinor, PAYMENT_MIN, PAYMENT_MAX);
  if (amountBad) return bad("amount", amountBad);
  if (input.method !== "BANK_TRANSFER" && input.method !== "TELEBIRR") return bad("method", f.pay.method);
  const reference = normaliseReference(String(input.reference));
  if (!reference) return bad("reference", f.pay.referenceMissing);
  if (!isReference(reference)) return bad("reference", f.pay.referenceInvalid);
  const now = Date.now();
  if (!isDay(input.paidOn) || input.paidOn > addisDay(now) || input.paidOn < addisDay(now, -PAID_DAYS_BACK)) return bad("paidOn", f.pay.paidOnInvalid);
  if (!input.evidenceId) return bad("evidenceId", f.pay.receiptMissing);
  const note = String(input.note ?? "").trim();
  if (note && !reasonOf(note)) return bad("reason", f.reasonLength);
  const res = await write(() =>
    requestSettlement(driverId, { amount: birr(input.amountMinor), method: input.method, reference, paidOn: input.paidOn, evidenceId: String(input.evidenceId), reason: note || undefined }, key),
  );
  return !res.ok && res.code === "REFERENCE_ALREADY_USED" ? { ...res, fieldErrors: { reference: res.message } } : res;
}

export type SentRefundInput = { method: PaymentMethod; reference: string; sentOn: string; evidenceId: string };

/** The money was sent. Done at once, or a request when the amount is above the limit for one person. */
export async function recordRefundAction(refundId: string, input: SentRefundInput, key: string): Promise<Done> {
  if (input.method !== "BANK_TRANSFER" && input.method !== "TELEBIRR") return bad("method", f.refund.method);
  const reference = normaliseReference(String(input.reference));
  if (!reference) return bad("reference", f.pay.referenceMissing);
  if (!isReference(reference)) return bad("reference", f.pay.referenceInvalid);
  if (!isDay(input.sentOn) || input.sentOn > addisDay(Date.now())) return bad("sentOn", f.refund.sentOnInvalid);
  if (!input.evidenceId) return bad("evidenceId", f.pay.receiptMissing);
  const res = await write(() => recordSentRefund(refundId, { method: input.method, reference, sentOn: input.sentOn, evidenceId: String(input.evidenceId) }, key));
  return !res.ok && res.code === "REFERENCE_ALREADY_USED" ? { ...res, fieldErrors: { reference: res.message } } : res;
}

/** `day` null: end the override that is active now. */
export async function requestOverrideAction(driverId: string, day: string | null, reason: string, key: string): Promise<Done> {
  const now = Date.now();
  if (day !== null && (!isDay(day) || day < addisDay(now) || day > lastOverrideDay(now))) return bad("until", f.allow.invalid);
  const value = reasonOf(reason);
  if (!value) return bad("reason", f.reasonLength);
  return write(() => requestOverride(driverId, day === null ? { end: true, reason: value } : { until: endOfAddisDay(day), reason: value }, key));
}

/** `driverId` null: the general limits. `limits` null: this driver goes back to the general ones. */
export async function requestLimitsAction(driverId: string | null, limits: { maxRides: number; maxAmountMinor: number } | null, reason: string, key: string): Promise<Done> {
  const value = reasonOf(reason);
  if (!limits) {
    if (!driverId) return bad("maxRides", f.limits.ridesInvalid);
    if (!value) return bad("reason", f.reasonLength);
    return write(() => requestDriverLimits(driverId, { useGeneral: true, reason: value }, key));
  }
  const { maxRides, maxAmountMinor } = limits;
  if (!Number.isInteger(maxRides) || maxRides < 1 || maxRides > LIMIT_RIDES_MAX) return bad("maxRides", f.limits.ridesInvalid);
  const amountBad = amountError(maxAmountMinor, LIMIT_MIN, LIMIT_MAX);
  if (amountBad) return bad("maxAmount", amountBad);
  if (!value) return bad("reason", f.reasonLength);
  const body = { maxRides, maxAmount: birr(maxAmountMinor), reason: value };
  return write(() => (driverId ? requestDriverLimits(driverId, body, key) : requestGeneralLimits(body, key)));
}

export async function requestCorrectionAction(liabilityId: string, kind: "reversal" | "write-off", reason: string, key: string): Promise<Done> {
  if (kind !== "reversal" && kind !== "write-off") return bad("kind", f.correct.what);
  const value = reasonOf(reason);
  if (!value) return bad("reason", f.reasonLength);
  return write(() => requestCorrection(liabilityId, kind, value, key));
}

// ---------- checks ----------

export async function runChecksAction(): Promise<Done> {
  return write(runChecks);
}
