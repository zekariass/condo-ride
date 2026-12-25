import type { CommissionRule, DistanceRule, FareTable, RuleBase } from "./api-types-m3a";

/** Pure pricing rules shared by the screens, the Server Actions and the dev mock. Integer arithmetic only. */

// ---------- Which version applies when ----------

/** LIVE is charged now; SCHEDULED is approved and starts later; ENDED was replaced. */
export type Phase = "DRAFT" | "PENDING" | "SCHEDULED" | "LIVE" | "ENDED";

type Timed = Pick<RuleBase, "status" | "effectiveFrom" | "effectiveTo">;

const ms = (iso: string | null | undefined): number | null => (iso ? Date.parse(iso) : null);

/** Approved and in effect at `at`. A replaced version stays in effect until its `effectiveTo`, whatever its status. */
function appliesAt(r: Timed, at: number): boolean {
  if (r.status !== "ACTIVE" && r.status !== "RETIRED") return false;
  const from = ms(r.effectiveFrom);
  const to = ms(r.effectiveTo);
  if (from === null || from > at) return false;
  return to === null ? r.status === "ACTIVE" : at < to;
}

export function phaseOf(r: Timed, now: number): Phase {
  if (r.status === "DRAFT") return "DRAFT";
  if (r.status === "PENDING_APPROVAL") return "PENDING";
  if (appliesAt(r, now)) return "LIVE";
  const from = ms(r.effectiveFrom);
  const to = ms(r.effectiveTo);
  if (from !== null && from > now && (to === null ? r.status === "ACTIVE" : to > from)) return "SCHEDULED";
  return "ENDED";
}

export const isOpen = (r: Pick<RuleBase, "status">): boolean => r.status === "DRAFT" || r.status === "PENDING_APPROVAL";

export function inEffectAt<T extends Timed>(rules: readonly T[], at: number): T | undefined {
  return rules.find((r) => appliesAt(r, at));
}

/**
 * True when an unapproved change would start at the moment of approval. The API stores the time of saving for "when
 * approved", so a clock slightly ahead of this one must not look like a chosen date.
 */
export function startsOnApproval(r: Pick<RuleBase, "effectiveFrom">, now: number): boolean {
  return Date.parse(r.effectiveFrom) <= now + 60_000;
}

/** When the change would start if it were approved now. */
export const startOf = (r: Pick<RuleBase, "effectiveFrom">, now: number): number => Math.max(now, Date.parse(r.effectiveFrom));

/** The approved version a change replaces, and is compared with: the one in effect when the change starts. */
export function baselineOf<T extends RuleBase>(rule: T, sameScope: readonly T[], now: number): T | undefined {
  return inEffectAt(
    sameScope.filter((r) => r.id !== rule.id),
    startOf(rule, now),
  );
}

/** The version already approved for later, if any: a change approved now only runs until that one starts. */
export function nextAfter<T extends RuleBase>(rule: T, sameScope: readonly T[], now: number): T | undefined {
  const start = startOf(rule, now);
  return sameScope
    .filter((r) => r.id !== rule.id && r.status === "ACTIVE" && Date.parse(r.effectiveFrom) > start)
    .toSorted((a, b) => Date.parse(a.effectiveFrom) - Date.parse(b.effectiveFrom))[0];
}

export const newestFirst = <T extends RuleBase>(rules: readonly T[]): T[] => rules.toSorted((a, b) => b.version - a.version);

/**
 * Nobody approves a change they created or submitted. Whoever only edited it is barred as well, but the API does not
 * say who that is: it answers 403 with an explanation, which the dialog shows.
 */
export const isOwn = (r: Pick<RuleBase, "createdById" | "submittedById">, staffId: string): boolean =>
  r.createdById === staffId || r.submittedById === staffId;

// ---------- What the approver saw ----------

/**
 * Everything a decision rests on: the change, the version it is compared with and the one that follows it. The approve
 * action recomputes it from fresh data and refuses when it differs, because the API has no version check on approve.
 */
function stamp<T extends RuleBase>(rule: T, content: unknown, sameScope: readonly T[], now: number): string {
  const next = nextAfter(rule, sameScope, now);
  return JSON.stringify([rule.id, rule.status, rule.effectiveFrom, content, baselineOf(rule, sameScope, now)?.id ?? null, next?.id ?? null, next?.effectiveFrom ?? null]);
}

export function fareTableStamp(r: FareTable, sameScope: readonly FareTable[], now: number): string {
  const entries = r.entries.map((e) => `${pairKey(e.fromPlaceId, e.toPlaceId)}=${e.farePerSeat.amountMinor}`).sort();
  return stamp(r, [r.roundingStepMinor, entries], sameScope, now);
}

export function distanceRuleStamp(r: DistanceRule, sameScope: readonly DistanceRule[], now: number): string {
  return stamp(r, [r.base, r.perKm, r.perMinute, r.minFare, r.maxFare].map((m) => m.amountMinor).concat(r.roundingStepMinor), sameScope, now);
}

export function commissionRuleStamp(r: CommissionRule, sameScope: readonly CommissionRule[], now: number): string {
  return stamp(r, [r.scopeType, r.scopeRef ?? null, r.rateBps, r.fixed?.amountMinor ?? 0], sameScope, now);
}

export const sameCommissionScope = (a: Pick<CommissionRule, "scopeType" | "scopeRef">, b: Pick<CommissionRule, "scopeType" | "scopeRef">): boolean =>
  a.scopeType === b.scopeType && (a.scopeRef ?? "") === (b.scopeRef ?? "");

// ---------- Sections of a route ----------

export type RouteStop = { seq: number; placeId: string; nameEn: string; pickupAllowed: boolean; dropoffAllowed: boolean };

export const pairKey = (fromPlaceId: string, toPlaceId: string): string => `${fromPlaceId}>${toPlaceId}`;

/** Forward pairs where the first stop allows pickup and the second drop-off: the only ones a fare table may price. */
export function sectionsOf(stops: readonly RouteStop[]): { from: RouteStop; to: RouteStop; key: string }[] {
  const ordered = stops.toSorted((a, b) => a.seq - b.seq);
  return ordered.flatMap((from, i) =>
    from.pickupAllowed ? ordered.slice(i + 1).filter((to) => to.dropoffAllowed).map((to) => ({ from, to, key: pairKey(from.placeId, to.placeId) })) : [],
  );
}

// ---------- Amounts ----------

/** ETB 100,000, the API's limit for any amount: more is a typing mistake. */
export const MAX_AMOUNT = 10_000_000;
/** ETB 100, the API's limit for the rounding step. */
export const MAX_STEP = 10_000;

/** Later starts are refused by the API as typing mistakes. */
export const MAX_LEAD_MS = 366 * 86_400_000;

export type DistanceTerms = { base: number; perKm: number; perMinute: number; min: number; max: number; step: number };

export const distanceTerms = (r: DistanceRule): DistanceTerms => ({
  base: r.base.amountMinor,
  perKm: r.perKm.amountMinor,
  perMinute: r.perMinute.amountMinor,
  min: r.minFare.amountMinor,
  max: r.maxFare.amountMinor,
  step: r.roundingStepMinor,
});

/** min(max, max(min, base + perKm·km + perMinute·min)), rounded half-up to the step once, at the end. */
export function distanceFare(t: DistanceTerms, distanceM: number, durationS: number): number {
  // Everything over 60,000 (1,000 m × 60 s), so no division happens before the final rounding.
  const unit = BigInt(60_000);
  const raw = BigInt(t.base) * unit + BigInt(t.perKm) * BigInt(distanceM) * BigInt(60) + BigInt(t.perMinute) * BigInt(durationS) * BigInt(1000);
  const low = BigInt(t.min) * unit;
  const high = BigInt(t.max) * unit;
  const atLeast = raw < low ? low : raw;
  const capped = atLeast > high ? high : atLeast;
  const step = BigInt(t.step) * unit;
  const two = BigInt(2);
  return Number(((capped * two + step) / (step * two)) * BigInt(t.step));
}

/** Percentage of a booking's total, rounded half-up to a santim, plus the fixed amount once; never more than the total. */
export function commissionOn(totalMinor: number, rateBps: number, fixedMinor: number): number {
  return Math.min(totalMinor, Math.floor((totalMinor * rateBps + 5_000) / 10_000) + fixedMinor);
}

/** "+5 ETB (+11.1%)"-style percentage, one decimal, for display only. */
export function percentChange(from: number, to: number): string | null {
  if (from <= 0) return null;
  const p = Math.round(((to - from) * 1000) / from) / 10;
  return `${p > 0 ? "+" : ""}${p}%`;
}
