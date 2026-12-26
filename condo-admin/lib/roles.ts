/**
 * Who may do what in the console, from the M2, M3a, M4, M5 and M7 contracts. Only for hiding or disabling controls and saying which
 * role is needed: the API checks every call and stays the authority (a 403 still shows its message).
 *
 * PLATFORM_ADMIN alone does not pass the driver and vehicle checks (W-18): it manages staff and settings.
 */
import type { StaffRole } from "./api-types";
import type { StaffRoleName } from "./api-types-m2";
import type { SupportDesk } from "./api-types-m7";

export type Ability =
  /** Driver and vehicle records, documents included. */
  | "verification.read"
  /** Approve, reject, request changes, start review; document and vehicle decisions. */
  | "verification.decide"
  /** Suspend and reinstate drivers and vehicles. */
  | "verification.suspend"
  | "staff.manage"
  /** Change routes, stops, service hours. Finance roles only read routes. */
  | "routes.manage"
  /** The live map and the trips table. */
  | "rides.read"
  /** Demand and seats in peak hours, unmet alerts, and when peak hours are (changing them is routes.manage). */
  | "demand.read"
  /** The dashboard and the report by route: numbers, and what the trips brought in. */
  | "reports.read"
  /** Files about trips, vehicles, drivers and positions, for the transport authorities. */
  | "exports.transport"
  /** The file of what drivers earned, for the revenue office. */
  | "exports.earnings"
  /** Calls for help: see them, take them, close them. */
  | "safety.handle"
  /** Answer users. Which requests one sees depends on the role: see supportDesks. */
  | "support.handle"
  /** Fare tables, distance rules, commission rules and previews. */
  | "pricing.read"
  /** Create, change and submit pricing drafts. */
  | "pricing.edit"
  /** Approve or return a submitted change made by somebody else. */
  | "pricing.approve"
  /** What drivers owe, and their limits. */
  | "payments.read"
  /** Approvals with their receipts, and the general limits. */
  | "payments.finance"
  /** Record a payment, ask for a correction, for cash until a day, or for other limits. */
  | "payments.request"
  /** Approve or reject what somebody else asked for. */
  | "payments.approve"
  | "payments.checks"
  | "payments.runChecks"
  /** Programmes for drivers and passengers, and what they cost. Starting one, more budget and taking back are payments.request. */
  | "rewards.read"
  /** Write, change and discard drafts; pause, resume and end programmes. */
  | "rewards.manage"
  /** What the app works with: cancellation, waiting, joining, booking times, order of results. */
  | "rules.read"
  | "rules.change"
  | "audit.read"
  /** Write down and answer what people ask about their data. */
  | "dataRequests.handle"
  /** The register of breaches of personal data. */
  | "breaches.manage";

const NEEDS: Record<Ability, StaffRoleName[]> = {
  "verification.read": ["VERIFICATION_OFFICER", "OPERATIONS_MANAGER"],
  "verification.decide": ["VERIFICATION_OFFICER"],
  "verification.suspend": ["VERIFICATION_OFFICER", "OPERATIONS_MANAGER"],
  "staff.manage": ["PLATFORM_ADMIN"],
  "routes.manage": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "rides.read": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "demand.read": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER", "ANALYST"],
  "reports.read": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER", "ANALYST"],
  "exports.transport": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "exports.earnings": ["FINANCE_OFFICER", "FINANCE_APPROVER"],
  "safety.handle": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER", "SAFETY_OFFICER"],
  "support.handle": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER", "SUPPORT_AGENT", "SAFETY_OFFICER"],
  "pricing.read": ["FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER"],
  "pricing.edit": ["FINANCE_OFFICER"],
  "pricing.approve": ["FINANCE_APPROVER"],
  "payments.read": ["FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER"],
  "payments.finance": ["FINANCE_OFFICER", "FINANCE_APPROVER"],
  "payments.request": ["FINANCE_OFFICER"],
  "payments.approve": ["FINANCE_APPROVER"],
  "payments.checks": ["FINANCE_OFFICER", "FINANCE_APPROVER", "PLATFORM_ADMIN"],
  "payments.runChecks": ["FINANCE_OFFICER", "FINANCE_APPROVER"],
  "rewards.read": ["FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER"],
  "rewards.manage": ["FINANCE_OFFICER", "OPERATIONS_MANAGER"],
  "rules.read": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "rules.change": ["PLATFORM_ADMIN"],
  "audit.read": ["PLATFORM_ADMIN"],
  "dataRequests.handle": ["PLATFORM_ADMIN", "SUPPORT_AGENT"],
  "breaches.manage": ["PLATFORM_ADMIN"],
};

export function can(roles: readonly StaffRole[] | undefined, ability: Ability): boolean {
  return !!roles?.some((r) => NEEDS[ability].includes(r.role));
}

/** Reports about people's safety are not for everybody who answers questions, and the other way round. */
export function supportDesks(roles: readonly StaffRole[] | undefined): SupportDesk[] {
  const has = (...names: StaffRoleName[]) => !!roles?.some((r) => names.includes(r.role));
  const all = has("PLATFORM_ADMIN", "OPERATIONS_MANAGER");
  return [...(all || has("SUPPORT_AGENT") ? (["SUPPORT"] as const) : []), ...(all || has("SAFETY_OFFICER") ? (["SAFETY"] as const) : [])];
}

export const ROLE_ORDER: StaffRoleName[] = [
  "PLATFORM_ADMIN",
  "OPERATIONS_MANAGER",
  "VERIFICATION_OFFICER",
  "FINANCE_OFFICER",
  "FINANCE_APPROVER",
  "SUPPORT_AGENT",
  "SAFETY_OFFICER",
  "ANALYST",
];

export const ROLE_LABEL: Record<StaffRoleName, string> = {
  PLATFORM_ADMIN: "Platform admin",
  OPERATIONS_MANAGER: "Operations manager",
  VERIFICATION_OFFICER: "Verification officer",
  FINANCE_OFFICER: "Finance officer",
  FINANCE_APPROVER: "Finance approver",
  SUPPORT_AGENT: "Support agent",
  SAFETY_OFFICER: "Safety officer",
  ANALYST: "Analyst",
};

export const ROLE_DESCRIPTION: Record<StaffRoleName, string> = {
  PLATFORM_ADMIN: "Staff accounts and roles; the app's rules, the audit log and data protection",
  OPERATIONS_MANAGER: "Routes, places and schedules; reads prices, drivers and vehicles; suspends and reinstates drivers and vehicles",
  VERIFICATION_OFFICER: "Reviews documents; approves, rejects or asks drivers and vehicles for changes",
  FINANCE_OFFICER: "Payments, refunds and payouts; drafts and submits fares, commission and rewards",
  FINANCE_APPROVER: "Approves payouts, large refunds, fares, commission and rewards made by others",
  SUPPORT_AGENT: "Rider and driver help requests, and what people ask about their data",
  SAFETY_OFFICER: "Calls for help, and reports of accidents, harassment and unsafe driving",
  ANALYST: "Read-only reports",
};

/** "Verification officer or Operations manager", for "needs the … role" messages. */
export function rolesNeeded(ability: Ability): string {
  return NEEDS[ability].map((r) => ROLE_LABEL[r]).join(" or ");
}

/** The signed-in person's roles in words, e.g. "Operations manager". */
export function describeRoles(roles: readonly StaffRole[] | undefined): string {
  const names = [...new Set((roles ?? []).map((r) => ROLE_LABEL[r.role]))];
  return names.length ? names.join(", ") : "no role";
}

/** Abilities for the driver and vehicle screens, with "needs the … role" text for disabled controls. */
export function verificationAbilities(roles: readonly StaffRole[] | undefined) {
  return {
    decide: can(roles, "verification.decide"),
    suspend: can(roles, "verification.suspend"),
    needsDecide: `Needs the ${rolesNeeded("verification.decide")} role`,
    needsSuspend: `Needs the ${rolesNeeded("verification.suspend")} role`,
    myRoles: describeRoles(roles),
  };
}

/** What the signed-in person may do on the pricing screens. `staffId` decides whether a change is their own. */
export type PricingAccess = { staffId: string; edit: boolean; approve: boolean; myRoles: string };

export function pricingAccess(staffId: string, roles: readonly StaffRole[] | undefined): PricingAccess {
  return { staffId, edit: can(roles, "pricing.edit"), approve: can(roles, "pricing.approve"), myRoles: describeRoles(roles) };
}

/** What the signed-in person may do on the payments screens. Whether a request is their own comes with it (`mine`). */
export type PaymentAccess = { read: boolean; finance: boolean; request: boolean; approve: boolean; checks: boolean; runChecks: boolean; needsRequest: string; needsRunChecks: string; myRoles: string };

export function paymentAccess(roles: readonly StaffRole[] | undefined): PaymentAccess {
  return {
    read: can(roles, "payments.read"),
    finance: can(roles, "payments.finance"),
    request: can(roles, "payments.request"),
    approve: can(roles, "payments.approve"),
    checks: can(roles, "payments.checks"),
    runChecks: can(roles, "payments.runChecks"),
    needsRequest: `Needs the ${rolesNeeded("payments.request")} role`,
    needsRunChecks: `Needs the ${rolesNeeded("payments.runChecks")} role`,
    myRoles: describeRoles(roles),
  };
}

/** What the signed-in person may do on the rewards screens. `finance`: may open the approvals. */
export type RewardAccess = { manage: boolean; request: boolean; finance: boolean; needsManage: string; needsRequest: string };

export function rewardAccess(roles: readonly StaffRole[] | undefined): RewardAccess {
  return {
    manage: can(roles, "rewards.manage"),
    request: can(roles, "payments.request"),
    finance: can(roles, "payments.finance"),
    needsManage: `Needs the ${rolesNeeded("rewards.manage")} role`,
    needsRequest: `Needs the ${rolesNeeded("payments.request")} role`,
  };
}
