/**
 * M4 cash commission control (API §2.9.7 Approvals, §2.9.8 Finance): friendly names over the generated types in
 * lib/api-schema.d.ts (`npm run api:types`). Money is integer santim in ETB.
 *
 * Generated nullable members (`?: T | null`) arrive absent rather than null, as everywhere in the API.
 */

import type { components, operations } from "./api-schema";

type S = components["schemas"];
type Query<T extends keyof operations> = NonNullable<operations[T]["parameters"]["query"]>;

/** Every list of the API has this shape. `nextCursor` is absent on the last page, although the generator requires it. */
export type Page<T> = Omit<S["CursorPageApproval"], "items" | "nextCursor"> & { items: T[]; nextCursor?: S["CursorPageApproval"]["nextCursor"] };

// ---------- approvals ----------

export type Approval = S["Approval"];
export type ApprovalType = Approval["type"];
export type ApprovalStatus = Approval["status"];
/**
 * What the approver is shown, as things were when somebody asked. Which members are there depends on the type:
 * CASH_OVERRIDE without `until` ends the override, CASH_LIMITS without limits goes back to the general ones.
 */
export type ApprovalDetails = S["ApprovalDetails"];
export type PaymentMethod = S["SettlementRequest"]["method"];
export type ApprovalQuery = Query<"adminListApprovals">;
export type ApprovalVersion = S["ApprovalVersion"];
export type ApprovalRejection = S["ApprovalRejection"];

/** Signed, short-lived and audited. Never store it. */
export type EvidenceLink = S["EvidenceLink"];
export type EvidenceRequest = S["EvidenceRequest"];
export type EvidenceType = EvidenceRequest["contentType"];
export const EVIDENCE_TYPES = ["image/jpeg", "image/png", "application/pdf"] as const satisfies readonly EvidenceType[];
export type EvidenceTicket = S["EvidenceUpload"];

// ---------- positions ----------

export type FinanceSummary = S["FinanceSummary"];

export type PositionQuery = Query<"adminListCashPositions">;
export type PositionFilter = NonNullable<PositionQuery["status"]>;
export const POSITION_FILTERS = ["OWING", "NEAR_LIMIT", "RESTRICTED", "OWN_LIMITS", "ALL"] as const satisfies readonly PositionFilter[];

export type CashPosition = S["CashPosition"];
export type CashState = CashPosition["state"];
export type EligibilityChange = S["CashEligibilityChange"];
/** `pending` is absent for Operations managers, who do not see approvals. */
export type DriverPosition = S["CashPositionDetail"];

export type LiabilityFilter = NonNullable<Query<"adminListLiabilities">["status"]>;
export type Liability = S["AdminLiability"];
export type LiabilityStatus = Liability["status"];

/** Amounts are always positive: the type says which way they go. */
export type Transaction = S["AdminWalletTransaction"];
export type TransactionType = Transaction["type"];

// ---------- refunds ----------

/** Money that goes back to a passenger who paid online. */
export type Refund = S["AdminRefund"];
export type RefundState = Refund["state"];
export type RefundReason = Refund["reason"];
export type RefundSummary = S["RefundSummary"];
export type RefundContact = S["RefundContact"];
export type SentRefundRequest = S["SentRefundRequest"];
export type RefundQuery = Query<"adminListRefunds">;
export type RefundFilter = NonNullable<RefundQuery["status"]>;
export const REFUND_FILTERS = ["TO_SEND", "SENT"] as const satisfies readonly RefundFilter[];

// ---------- limits and requests ----------

export type CashLimits = S["CashLimits"];

export type SettlementRequest = S["SettlementRequest"];
/** Exactly one of `until` and `end: true`. */
export type OverrideRequest = S["CashOverrideRequest"];
/** Both limits, or `useGeneral: true`. */
export type DriverLimitsRequest = S["DriverCashLimitsRequest"];
export type GeneralLimitsRequest = S["GeneralCashLimitsRequest"];

// ---------- checks ----------

/** `repaired`: how many of `count` were put right. Only a wrong position is ever repaired, the ledger never. */
export type CheckFinding = S["FinanceCheckFinding"];
export type FinanceChecks = S["FinanceChecks"];
