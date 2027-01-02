import type { Approval, ApprovalStatus, CashState, RefundState } from "@/lib/api-types-m4";
import { formatAddisDate, formatAddisDayMonth } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import { PAYMENT_METHOD_LABEL, t } from "@/lib/strings";

/** Wording shared by server and client components, so it stays out of the "use client" modules. */

const r = t.payments.request;

type Tone = "success" | "warning" | "danger" | "info" | "muted";

export const CASH_TONE: Record<CashState, Tone> = { OK: "success", NEAR_LIMIT: "warning", RESTRICTED: "danger", OVERRIDE: "info" };
export const REFUND_TONE: Record<RefundState, Tone> = { TO_SEND: "warning", WAITS_FOR_APPROVAL: "info", SENT: "success" };
export const APPROVAL_TONE: Record<ApprovalStatus, Tone> = { PENDING: "warning", EXECUTED: "success", REJECTED: "danger", WITHDRAWN: "muted", EXPIRED: "muted" };

export const methodName = (a: Approval): string => (a.details.method ? (PAYMENT_METHOD_LABEL[a.details.method] ?? a.details.method) : "");

/** For everybody, not for one driver. */
export const isGeneral = (a: Approval): boolean => a.type === "CASH_LIMITS" && a.target.type === "GENERAL";

const limits = (rides: number | null | undefined, amount: { amountMinor: number } | null | undefined): string | null =>
  rides && amount ? t.payments.limitPair(rides, formatBirr(amount.amountMinor)) : null;

/** "Payment · Bank transfer" over "600 ETB · FT26359ABC1". */
export function describe(a: Approval): { title: string; sub: string } {
  const { amount, reference, routeCode, until, maxRides, maxAmount, programmeKind } = a.details;
  const kind = programmeKind ? t.rewards.kind[programmeKind] : "";
  const join = (...parts: (string | null | undefined)[]) => parts.filter(Boolean).join(" · ");
  const money = amount ? formatBirr(amount.amountMinor) : undefined;
  switch (a.type) {
    case "MANUAL_SETTLEMENT":
      return { title: r.payment(methodName(a)), sub: join(money, reference) };
    case "LIABILITY_REVERSAL":
      return { title: r.reversal, sub: join(money, routeCode) };
    case "LIABILITY_WRITE_OFF":
      return { title: r.writeOff, sub: join(money, routeCode) };
    case "CASH_OVERRIDE":
      return until ? { title: r.override(formatAddisDayMonth(until)), sub: r.overrideSub } : { title: r.endOverride, sub: r.endOverrideSub };
    case "CASH_LIMITS": {
      const next = limits(maxRides, maxAmount);
      return { title: isGeneral(a) ? r.generalLimits : r.ownLimits, sub: next ?? r.backToGeneral };
    }
    case "REFUND_SENT":
      return { title: r.refund(methodName(a)), sub: join(money, reference) };
    case "REWARD_START":
      return { title: r.rewardStart, sub: kind };
    case "REWARD_BUDGET":
      return { title: r.rewardBudget, sub: kind };
    case "REWARD_REVERSAL":
      return { title: r.rewardReversal, sub: kind };
  }
}

/** What approving would change, with the amounts from when it was asked. */
export function effect(a: Approval): string {
  const e = r.effect;
  const { amount, outstanding, currentMaxRides, currentMaxAmount, previousAmount } = a.details;
  switch (a.type) {
    case "MANUAL_SETTLEMENT": {
      if (!amount || !outstanding) return "—";
      const rest = amount.amountMinor - outstanding.amountMinor;
      const owed = e.owed(formatBirr(outstanding.amountMinor), formatBirr(Math.max(0, -rest)));
      return rest > 0 ? `${owed} · ${e.prepaid(formatBirr(rest))}` : owed;
    }
    case "LIABILITY_REVERSAL":
    case "LIABILITY_WRITE_OFF":
      return outstanding ? e.noLonger(formatBirr(outstanding.amountMinor)) : "—";
    case "CASH_OVERRIDE": {
      const next = limits(currentMaxRides, currentMaxAmount);
      return a.details.until ? e.cashOn : next ? e.limitsApply(next) : r.endOverrideSub;
    }
    case "CASH_LIMITS": {
      const was = limits(currentMaxRides, currentMaxAmount);
      return was ? e.was(was) : "—";
    }
    case "REFUND_SENT":
      return e.refund;
    case "REWARD_START":
      return amount ? e.budget(formatBirr(amount.amountMinor)) : "—";
    case "REWARD_BUDGET":
      return amount && previousAmount ? e.moreBudget(formatBirr(previousAmount.amountMinor), formatBirr(amount.amountMinor)) : "—";
    case "REWARD_REVERSAL":
      return e.takenBack(takenBack(a));
  }
}

/** "300 ETB" or "3 free journeys". */
export const takenBack = ({ details: { amount, journeys } }: Approval): string => (amount ? formatBirr(amount.amountMinor) : r.journeys(journeys ?? 0));

export const personName = (a: Approval): string => (a.mine ? t.payments.you : a.requestedBy.name);
export const expiresText = (a: Approval): string => formatAddisDate(a.expiresAt);
