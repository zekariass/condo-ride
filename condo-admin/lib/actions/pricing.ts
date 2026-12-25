"use server";

import { refresh } from "next/cache";

import {
  getFareTable,
  listCommissionRules,
  listDistanceRules,
  listFareTables,
  pricingAction,
  saveCommissionRule,
  saveDistanceRule,
  saveFareTable,
  type PricingKind,
} from "@/lib/admin-api";
import { amountError, stepError } from "@/components/pricing/text";
import { toActionError, type ActionError } from "@/lib/api";
import type { CommissionRuleRequest, DistanceRuleRequest, FareTableRequest, RuleBase } from "@/lib/api-types-m3a";
import { birr } from "@/lib/money";
import { commissionRuleStamp, distanceRuleStamp, fareTableStamp, sameCommissionScope } from "@/lib/pricing";
import { t } from "@/lib/strings";

/**
 * Server Actions for A03b/A03c route pricing and A07 pricing. The API checks the roles, refuses self-approval and
 * writes the audit log; these actions shape the input. Amounts arrive as integer santim and are checked again here.
 */

/** `submitError`: the draft was saved, but submitting it failed. */
export type SaveResult = { ok: true; id: string; submitError?: ActionError } | ActionError;
export type DecisionResult = { ok: true } | ActionError;

const NOTE_MAX = 500;
const p = t.pricing;

const bad = (message: string, field: string): ActionError => ({ ok: false, code: "VALIDATION_FAILED", message, fieldErrors: { [field]: message } });

/** Server Action arguments come from the browser: only a safe, non-negative integer is an amount. */
const whole = (n: number | null | undefined): number | null => (typeof n === "number" && Number.isSafeInteger(n) && n >= 0 ? n : null);

function common(body: { effectiveFrom?: string | null; changeNote?: string | null }) {
  const from = body.effectiveFrom ? new Date(body.effectiveFrom) : null;
  return {
    effectiveFrom: from && !Number.isNaN(from.getTime()) ? from.toISOString() : undefined,
    changeNote: String(body.changeNote ?? "").trim().slice(0, NOTE_MAX) || undefined,
  };
}

async function save(kind: PricingKind, call: () => Promise<RuleBase>, submit: boolean): Promise<SaveResult> {
  let id: string;
  try {
    id = (await call()).id;
  } catch (err) {
    const e = toActionError(err);
    if (e.code === "INVALID_STATE" || e.code === "NOT_FOUND") refresh();
    return e;
  }
  let submitError: ActionError | undefined;
  if (submit) {
    try {
      await pricingAction(kind, id, "submit");
    } catch (err) {
      submitError = toActionError(err);
    }
  }
  refresh();
  return { ok: true, id, submitError };
}

export async function saveFareTableAction(id: string | null, body: FareTableRequest, submit: boolean): Promise<SaveResult> {
  const step = whole(body.roundingStepMinor);
  const stepBad = stepError(step);
  if (stepBad) return bad(stepBad, "roundingStepMinor");
  const entries: FareTableRequest["entries"] = [];
  for (const [i, e] of body.entries.entries()) {
    const fare = whole(e.farePerSeat?.amountMinor);
    const error = amountError(fare, { fare: true, step });
    if (error) return bad(error, `entries[${i}].farePerSeat`);
    entries.push({ fromPlaceId: String(e.fromPlaceId), toPlaceId: String(e.toPlaceId), farePerSeat: birr(fare!) });
  }
  const request: FareTableRequest = { routeId: String(body.routeId), categoryCode: String(body.categoryCode), roundingStepMinor: step, entries, ...common(body) };
  return save("fare-tables", () => saveFareTable(id, request), submit);
}

export async function saveDistanceRuleAction(id: string | null, body: DistanceRuleRequest, submit: boolean): Promise<SaveResult> {
  const step = whole(body.roundingStepMinor);
  const stepBad = stepError(step);
  if (stepBad) return bad(stepBad, "roundingStepMinor");
  const amounts = {} as Pick<DistanceRuleRequest, "base" | "perKm" | "perMinute" | "minFare" | "maxFare">;
  for (const key of ["base", "perKm", "perMinute", "minFare", "maxFare"] as const) {
    const minor = whole(body[key]?.amountMinor);
    const error = amountError(minor, key === "minFare" || key === "maxFare" ? { fare: true, step } : {});
    if (error) return bad(error, key);
    amounts[key] = birr(minor!);
  }
  if (amounts.minFare.amountMinor > amounts.maxFare.amountMinor) return bad(p.errors.minOverMax, "maxFare");
  const request: DistanceRuleRequest = { categoryCode: String(body.categoryCode), ...amounts, roundingStepMinor: step, ...common(body) };
  return save("distance-rules", () => saveDistanceRule(id, request), submit);
}

export async function saveCommissionRuleAction(id: string | null, body: CommissionRuleRequest, submit: boolean): Promise<SaveResult> {
  if (!["GLOBAL", "CATEGORY", "ROUTE"].includes(body.scopeType)) return bad(p.errors.scope, "scopeType");
  if (body.scopeType !== "GLOBAL" && !body.scopeRef) return bad(p.errors.scope, "scopeRef");
  if (!Number.isSafeInteger(body.rateBps) || body.rateBps < 0 || body.rateBps > 10_000) return bad(p.errors.percent, "rateBps");
  const fixed = body.fixed ? whole(body.fixed.amountMinor) : 0;
  const fixedBad = amountError(fixed);
  if (fixedBad) return bad(fixedBad, "fixed");
  const request: CommissionRuleRequest = {
    scopeType: body.scopeType,
    scopeRef: body.scopeType === "GLOBAL" ? undefined : String(body.scopeRef),
    rateBps: body.rateBps,
    fixed: fixed ? birr(fixed) : undefined,
    ...common(body),
  };
  return save("commission-rules", () => saveCommissionRule(id, request), submit);
}

/** The stamp of the change as it is now, or null when it no longer exists. */
async function currentStamp(kind: PricingKind, id: string): Promise<string | null> {
  const now = Date.now();
  if (kind === "fare-tables") {
    const table = await getFareTable(id);
    const scope = await listFareTables({ routeId: table.routeId, categoryCode: table.categoryCode });
    return fareTableStamp(table, scope, now);
  }
  if (kind === "distance-rules") {
    const rules = await listDistanceRules();
    const rule = rules.find((r) => r.id === id);
    return rule ? distanceRuleStamp(rule, rules.filter((r) => r.categoryCode === rule.categoryCode), now) : null;
  }
  const rules = await listCommissionRules();
  const rule = rules.find((r) => r.id === id);
  return rule ? commissionRuleStamp(rule, rules.filter((r) => sameCommissionScope(r, rule)), now) : null;
}

/**
 * Approves exactly what was on screen: `seen` is the stamp of the reviewed change, the version it was compared
 * with and the one that follows it. When either has changed since, nothing is approved and the page shows the current state.
 */
export async function approvePricingAction(kind: PricingKind, id: string, seen: string): Promise<DecisionResult> {
  try {
    if ((await currentStamp(kind, id)) !== seen) {
      refresh();
      return { ok: false, code: "CHANGED", message: p.review.changedSince };
    }
    await pricingAction(kind, id, "approve");
  } catch (err) {
    const e = toActionError(err);
    if (e.code === "INVALID_STATE" || e.code === "NOT_FOUND") refresh();
    return e;
  }
  refresh();
  return { ok: true };
}

export async function returnPricingAction(kind: PricingKind, id: string, reason: string): Promise<DecisionResult> {
  const value = reason.trim().slice(0, NOTE_MAX);
  if (!value) return bad(p.review.reasonRequired, "reason");
  try {
    await pricingAction(kind, id, "return", value);
  } catch (err) {
    const e = toActionError(err);
    if (e.code === "INVALID_STATE" || e.code === "NOT_FOUND") refresh();
    return e;
  }
  refresh();
  return { ok: true };
}
