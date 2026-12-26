/**
 * Rules of the reward screens, checked by lib/rewards.test.mjs. They only help to fill in the form: the API checks
 * everything again. No imports at run time, so Node can load this file alone.
 */
import type { RewardAudience, RewardKind, RewardMetric, RewardPeriod, RewardProgramme, RewardProgrammeInput } from "./api-types-m7c";

/** In santim: ETB 1 to ETB 20,000 for one reward, and up to ETB 5,000,000 for a programme. */
export const REWARD_MIN = 100;
export const REWARD_MAX = 2_000_000;
export const BUDGET_MAX = 500_000_000;
export const NAME_MAX = 60;

/** The form as typed. Fields that do not belong to the kind keep what was typed, and are not sent. */
export type ProgrammeForm = {
  kind: RewardKind;
  nameEn: string;
  nameAm: string;
  startsOn: string;
  endsOn: string;
  budget: string;
  metric: RewardMetric;
  threshold: string;
  period: RewardPeriod;
  minRiders: string;
  peakOnly: boolean;
  stackable: boolean;
  routeIds: string[];
  vehicleCategories: string[];
  amount: string;
  friendAmount: string;
  /** Cashback: a part of the fare instead of a fixed amount. */
  ofFare: boolean;
  percent: string;
  maxAmount: string;
  freeJourneys: string;
  validDays: string;
  perPersonCap: string;
};

export type FormError = { code: "text" | "day" | "endsBefore" | "notEnough" } | { code: "count"; max: number } | { code: "amount"; max: number };
export type FormErrors = Partial<Record<keyof ProgrammeForm, FormError>>;

export const audienceOf = (kind: RewardKind): RewardAudience => (kind === "CASHBACK" || kind === "REFERRAL" ? "PASSENGERS" : "DRIVERS");

export function emptyForm(kind: RewardKind, today: string): ProgrammeForm {
  return {
    kind,
    nameEn: "",
    nameAm: "",
    startsOn: today,
    endsOn: "",
    budget: "",
    metric: "COMPLETED_RIDES",
    threshold: kind === "REFERRAL" ? "1" : "",
    period: "WEEKLY",
    minRiders: "1",
    peakOnly: false,
    stackable: true,
    routeIds: [],
    vehicleCategories: [],
    amount: "",
    friendAmount: "",
    ofFare: false,
    percent: "",
    maxAmount: "",
    freeJourneys: "",
    validDays: "",
    perPersonCap: "",
  };
}

/** @param write santim as they are typed */
export function formOf(p: RewardProgramme, write: (minor: number) => string): ProgrammeForm {
  const money = (m: { amountMinor: number } | null | undefined) => (m ? write(m.amountMinor) : "");
  const number = (n: number | null | undefined) => (n == null ? "" : String(n));
  const empty = emptyForm(p.kind, p.startsOn);
  return {
    ...empty,
    nameEn: p.nameEn,
    nameAm: p.nameAm,
    endsOn: p.endsOn ?? "",
    budget: money(p.budget),
    metric: p.metric ?? empty.metric,
    threshold: number(p.threshold),
    period: p.period ?? empty.period,
    minRiders: number(p.minRiders) || empty.minRiders,
    peakOnly: p.peakOnly,
    stackable: p.stackable,
    routeIds: p.routes.map((r) => r.id),
    vehicleCategories: [...p.vehicleCategories],
    amount: money(p.amount),
    friendAmount: money(p.friendAmount),
    ofFare: p.percent != null,
    percent: number(p.percent),
    maxAmount: money(p.maxAmount),
    freeJourneys: number(p.freeJourneys),
    validDays: number(p.validDays),
    perPersonCap: money(p.perPersonCap),
  };
}

const DAY = /^\d{4}-\d{2}-\d{2}$/;

/**
 * What to send, or what is wrong per field.
 *
 * @param read typed birr as santim, or null
 * @param today in Addis Ababa
 */
export function inputOf(form: ProgrammeForm, today: string, read: (text: string) => number | null): { input: RewardProgrammeInput; errors: null } | { input: null; errors: FormErrors } {
  const errors: FormErrors = {};
  const { kind } = form;
  const drivers = audienceOf(kind) === "DRIVERS";
  const journeys = kind === "COMMISSION_FREE_JOURNEY";
  const cashback = kind === "CASHBACK";
  const referral = kind === "REFERRAL";

  const text = (field: "nameEn" | "nameAm") => {
    const value = form[field].trim();
    if (!value || value.length > NAME_MAX) errors[field] = { code: "text" };
    return value;
  };
  /** Not wanted, or left out where that is allowed: undefined. */
  const count = (field: "threshold" | "minRiders" | "percent" | "freeJourneys" | "validDays", max: number, wanted: boolean, optional = false): number | undefined => {
    const typed = form[field].trim();
    if (!wanted || (optional && !typed)) return undefined;
    const n = /^\d{1,4}$/.test(typed) ? Number(typed) : 0;
    if (n < 1 || n > max) errors[field] = { code: "count", max };
    return n;
  };
  const money = (field: "amount" | "friendAmount" | "maxAmount" | "perPersonCap" | "budget", max: number, wanted: boolean, optional = false) => {
    if (!wanted || (optional && !form[field].trim())) return undefined;
    const minor = read(form[field]) ?? 0;
    if (minor < REWARD_MIN || minor > max) errors[field] = { code: "amount", max };
    return { amountMinor: minor, currency: "ETB" };
  };

  const nameEn = text("nameEn");
  const nameAm = text("nameAm");
  if (!DAY.test(form.startsOn)) errors.startsOn = { code: "day" };
  if (form.endsOn && (!DAY.test(form.endsOn) || form.endsOn < form.startsOn || form.endsOn < today)) errors.endsOn = { code: "endsBefore" };
  const threshold = count("threshold", referral ? 50 : 1000, drivers || referral);
  const minRiders = count("minRiders", 60, drivers);
  const amount = money("amount", REWARD_MAX, kind === "CASH_REWARD" || referral || (cashback && !form.ofFare));
  const friendAmount = money("friendAmount", REWARD_MAX, referral);
  const percent = count("percent", 100, cashback && form.ofFare);
  const maxAmount = money("maxAmount", REWARD_MAX, journeys || (cashback && form.ofFare));
  const freeJourneys = count("freeJourneys", 100, journeys);
  const validDays = count("validDays", 730, kind !== "CASH_REWARD", !journeys);
  const perPersonCap = money("perPersonCap", REWARD_MAX, !drivers, true);
  const budget = money("budget", BUDGET_MAX, true)!;
  // What one reward can cost at most.
  const dearest = journeys ? (maxAmount?.amountMinor ?? 0) * (freeJourneys ?? 0) : (amount ?? maxAmount)?.amountMinor ?? 0;
  if (!errors.budget && budget.amountMinor < dearest + (friendAmount?.amountMinor ?? 0)) errors.budget = { code: "notEnough" };
  if (Object.keys(errors).length) return { input: null, errors };
  return {
    input: {
      kind,
      nameEn,
      nameAm,
      startsOn: form.startsOn,
      endsOn: form.endsOn || undefined,
      budget,
      metric: drivers ? form.metric : undefined,
      threshold,
      period: drivers ? form.period : undefined,
      minRiders,
      peakOnly: !referral && form.peakOnly,
      stackable: drivers ? form.stackable : undefined,
      routeIds: referral ? [] : form.routeIds,
      vehicleCategories: drivers ? form.vehicleCategories : [],
      amount,
      friendAmount,
      percent,
      maxAmount,
      freeJourneys,
      validDays,
      perPersonCap,
    },
    errors: null,
  };
}

export type ProgrammeState = "DRAFT" | "WAITING" | "NOT_YET" | "RUNNING" | "PAUSED" | "NO_BUDGET" | "ENDED";

/** One word for where a programme stands. @param today in Addis Ababa */
export function stateOf(p: Pick<RewardProgramme, "status" | "outOfBudget" | "waitingForApproval" | "startsOn">, today: string): ProgrammeState {
  if (p.status === "DRAFT") return p.waitingForApproval ? "WAITING" : "DRAFT";
  if (p.status === "PAUSED") return p.outOfBudget ? "NO_BUDGET" : "PAUSED";
  if (p.status === "ENDED") return "ENDED";
  return p.startsOn > today ? "NOT_YET" : "RUNNING";
}

/** Whole percent of `all`; anything used shows as at least 1, and 100 only when nothing is left. */
export function share(part: number, all: number): number {
  if (all <= 0 || part <= 0) return part < 0 && all > 0 ? Math.round((part / all) * 100) : 0;
  return part >= all ? Math.round((part / all) * 100) : Math.min(99, Math.max(1, Math.round((part / all) * 100)));
}

/** Still running, but the next reward may cost more than is left: whoever reaches the goal now waits for a higher budget. */
export function runsDry(p: Pick<RewardProgramme, "kind" | "status" | "budget" | "budgetUsed" | "amount" | "friendAmount" | "maxAmount" | "freeJourneys">): boolean {
  const journeys = p.kind === "COMMISSION_FREE_JOURNEY" ? (p.freeJourneys ?? 1) : 1;
  const dearest = ((p.amount ?? p.maxAmount)?.amountMinor ?? 0) * journeys + (p.friendAmount?.amountMinor ?? 0);
  return p.status === "ACTIVE" && p.budget.amountMinor - p.budgetUsed.amountMinor < dearest;
}
