/**
 * M3 pricing contract (API §2.9.5): friendly names over the generated types in lib/api-schema.d.ts
 * (`npm run api:types`). Money is integer santim in ETB.
 *
 * Generated nullable members (`?: T | null`) arrive absent rather than null, as everywhere in the API.
 */

import type { components, operations } from "./api-schema";

type S = components["schemas"];

export type Money = S["Money"];

/** Seeded vehicle categories (migration V7). `categoryCode` stays a plain string, so unknown codes still show. */
export const CATEGORY_CODES = ["CAR", "MINIVAN", "MINIBUS"] as const;

export type FareEntry = S["FareTableEntry"];
export type FareTable = S["FareTable"];
export type FareTableRequest = S["FareTableInput"];
export type FareTableQuery = NonNullable<operations["adminListFareTables"]["parameters"]["query"]>;

export type DistanceRule = S["DistanceRule"];
export type DistanceRuleRequest = S["DistanceRuleInput"];

export type CommissionRule = S["CommissionRule"];
export type CommissionScope = CommissionRule["scopeType"];
export type CommissionRuleRequest = S["CommissionRuleInput"];

/**
 * What the three share. DRAFT → PENDING_APPROVAL → ACTIVE → RETIRED; a returned change goes back to DRAFT with
 * `returnReason`. ACTIVE may start in the future, and a replaced version stays ACTIVE until `effectiveTo`: use
 * `phaseOf` in lib/pricing.ts, not the status, to know what is charged.
 */
export type RuleBase = Pick<
  FareTable & DistanceRule & CommissionRule,
  | "id"
  | "version"
  | "status"
  | "effectiveFrom"
  | "effectiveTo"
  | "changeNote"
  | "returnReason"
  | "createdById"
  | "createdByName"
  | "submittedById"
  | "submittedByName"
  | "approvedByName"
  | "createdAt"
>;

export type FarePreviewRequest = S["FarePreviewRequest"];
export type FarePreview = S["FarePreview"];
export type FarePreviewSection = S["FarePreviewSection"];
export type FareSource = FarePreviewSection["source"];
export type FarePrice = S["FarePreviewPrice"];
