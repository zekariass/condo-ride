/** M7c rewards (API §2.9.12): friendly names over the generated types in lib/api-schema.d.ts (`npm run api:types`). */

import type { components } from "./api-schema";

type S = components["schemas"];

/** What rewards cost in a month of Addis Ababa. `commission` includes what drivers were spared; `left` may be negative. */
export type RewardSummary = S["RewardSummary"];
/** `budgetUsed` includes what is set aside for free journeys that were given and not used yet. */
export type RewardProgramme = S["RewardProgramme"];
export type RewardAudience = RewardProgramme["audience"];
export type RewardKind = RewardProgramme["kind"];
export type RewardMetric = NonNullable<RewardProgramme["metric"]>;
export type RewardPeriod = NonNullable<RewardProgramme["period"]>;
/** `waitingForBudget`: people who reached the goal when there was no money left. */
export type RewardProgrammeDetail = S["RewardProgrammeDetail"];
export type RewardProgrammeInput = S["RewardProgrammeInput"];
/** Money or free journeys for a driver, credit for a passenger. */
export type GivenReward = S["GivenReward"];
export type GivenPage = { items: GivenReward[]; nextCursor?: string };

export const AUDIENCES: RewardAudience[] = ["DRIVERS", "PASSENGERS"];
export const KINDS: Record<RewardAudience, RewardKind[]> = {
  DRIVERS: ["CASH_REWARD", "COMMISSION_FREE_JOURNEY"],
  PASSENGERS: ["CASHBACK", "REFERRAL"],
};
export const METRICS: RewardMetric[] = ["COMPLETED_RIDES", "OCCUPIED_SEATS", "ON_TIME_RIDES"];
export const PERIODS: RewardPeriod[] = ["WEEKLY", "MONTHLY", "WHOLE"];
