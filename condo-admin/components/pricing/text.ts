import type { CommissionRule, RuleBase } from "@/lib/api-types-m3a";
import { formatAddisDateTime } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { MAX_AMOUNT, MAX_STEP, phaseOf, startsOnApproval } from "@/lib/pricing";
import { categoryLabel, t } from "@/lib/strings";

/** Wording shared by server and client components, so it stays out of the "use client" modules. */

const p = t.pricing;

export type RouteOption = { id: string; code: string; nameEn: string };

/** From when a version applies, in Addis Ababa time: "Since …", "From …", "When approved". */
export function whenText(rule: RuleBase, now: number): string {
  const phase = phaseOf(rule, now);
  const from = formatAddisDateTime(rule.effectiveFrom);
  if (phase === "DRAFT" || phase === "PENDING") return startsOnApproval(rule, now) ? p.when.onApproval : p.when.from(from);
  const to = rule.effectiveTo ? formatAddisDateTime(rule.effectiveTo) : null;
  if (phase === "ENDED") return to && from !== to ? p.when.between(from, to) : p.phase.ENDED;
  const start = phase === "LIVE" ? p.when.since(from) : p.when.from(from);
  return to ? `${start}, ${p.when.until(to)}` : start;
}

/**
 * What is wrong with a typed amount (`minor` is null when it could not be read), or undefined. The API's rules: at
 * most ETB 100,000; fares above zero and payable as they are, so whole multiples of the rounding step.
 */
export function amountError(minor: number | null, rule: { fare?: boolean; step?: number | null } = {}): string | undefined {
  if (minor === null) return p.errors.amount;
  if (rule.fare && minor === 0) return p.errors.positive;
  if (minor > MAX_AMOUNT) return p.errors.tooMuch(formatBirr(MAX_AMOUNT));
  if (rule.fare && rule.step && minor % rule.step !== 0) return p.errors.multiple(formatBirr(rule.step));
  return undefined;
}

export const stepError = (minor: number | null): string | undefined => (minor === null || minor === 0 || minor > MAX_STEP ? p.errors.step(formatBirr(MAX_STEP)) : undefined);

/** "All rides", "Minibus" or "Route R-12". */
export function scopeName(rule: Pick<CommissionRule, "scopeType" | "scopeRef">, routes: RouteOption[]): string {
  const c = p.commission;
  if (rule.scopeType === "GLOBAL") return c.scopes.GLOBAL;
  if (rule.scopeType === "CATEGORY") return categoryLabel(rule.scopeRef ?? "");
  return c.routeScope(routes.find((r) => r.id === rule.scopeRef)?.code ?? rule.scopeRef ?? "");
}
