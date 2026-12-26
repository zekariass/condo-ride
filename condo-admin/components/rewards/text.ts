import type { GivenReward, RewardPeriod, RewardProgramme } from "@/lib/api-types-m7c";
import { formatDay } from "@/lib/format";
import { formatBirr } from "@/lib/money";
import type { ProgrammeState } from "@/lib/rewards";
import { t } from "@/lib/strings";

/** Wording shared by server and client components, so it stays out of the "use client" modules. */

const r = t.rewards;

export const STATE_TONE: Record<ProgrammeState, "success" | "warning" | "danger" | "info" | "muted"> = {
  DRAFT: "muted",
  WAITING: "info",
  NOT_YET: "info",
  RUNNING: "success",
  PAUSED: "warning",
  NO_BUDGET: "warning",
  ENDED: "muted",
};

const birr = (m: { amountMinor: number } | null | undefined) => formatBirr(m?.amountMinor ?? 0);

/** "20 completed trips in a week", "Every paid trip". */
export function goalText(p: RewardProgramme): string {
  if (p.kind === "CASHBACK") return r.everyTrip;
  if (p.kind === "REFERRAL") return r.friendTrips(p.threshold ?? 1);
  return `${r.metric[p.metric ?? "COMPLETED_RIDES"](p.threshold ?? 0)} ${r.period[p.period ?? "WHOLE"]}`;
}

/** "300 ETB", "5 free journeys, up to 60 ETB each". */
export function rewardText(p: RewardProgramme): string {
  switch (p.kind) {
    case "CASH_REWARD":
      return birr(p.amount);
    case "COMMISSION_FREE_JOURNEY":
      return r.journeys(p.freeJourneys ?? 0, birr(p.maxAmount));
    case "CASHBACK":
      return p.percent ? r.partOfFare(p.percent, birr(p.maxAmount)) : birr(p.amount);
    case "REFERRAL":
      return p.amount?.amountMinor === p.friendAmount?.amountMinor ? r.both(birr(p.amount)) : r.each(birr(p.amount), birr(p.friendAmount));
  }
}

/** "1 Dec 2026 – 31 Jan 2027", "from 10 Jan 2027". */
export const runsText = (p: RewardProgramme): string => (p.endsOn ? `${formatDay(p.startsOn)} – ${formatDay(p.endsOn)}` : r.from(formatDay(p.startsOn)));

const MONTH = new Intl.DateTimeFormat("en-GB", { month: "long", year: "numeric", timeZone: "UTC" });

/** For which time, or why. */
export function givenFor(x: GivenReward, period: RewardPeriod | null | undefined): string | null {
  if (x.source) return r.detail.source[x.source];
  if (!x.periodStart || period === "WHOLE") return null;
  return period === "MONTHLY" ? MONTH.format(new Date(`${x.periodStart}T00:00:00Z`)) : r.detail.week(formatDay(x.periodStart));
}

export const givenText = (x: GivenReward): string => (x.freeJourneys ? r.detail.left(x.journeysLeft ?? 0, x.freeJourneys) : birr(x.amount));
