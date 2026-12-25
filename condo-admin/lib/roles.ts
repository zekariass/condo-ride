/**
 * Who may do what in the console, from the M2 and M3a contracts. Only for hiding or disabling controls and saying which
 * role is needed: the API checks every call and stays the authority (a 403 still shows its message).
 *
 * PLATFORM_ADMIN alone does not pass the driver and vehicle checks (W-18): it manages staff and settings.
 */
import type { StaffRole } from "./api-types";
import type { StaffRoleName } from "./api-types-m2";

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
  /** Fare tables, distance rules, commission rules and previews. */
  | "pricing.read"
  /** Create, change and submit pricing drafts. */
  | "pricing.edit"
  /** Approve or return a submitted change made by somebody else. */
  | "pricing.approve";

const NEEDS: Record<Ability, StaffRoleName[]> = {
  "verification.read": ["VERIFICATION_OFFICER", "OPERATIONS_MANAGER"],
  "verification.decide": ["VERIFICATION_OFFICER"],
  "verification.suspend": ["VERIFICATION_OFFICER", "OPERATIONS_MANAGER"],
  "staff.manage": ["PLATFORM_ADMIN"],
  "routes.manage": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "rides.read": ["PLATFORM_ADMIN", "OPERATIONS_MANAGER"],
  "pricing.read": ["FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER"],
  "pricing.edit": ["FINANCE_OFFICER"],
  "pricing.approve": ["FINANCE_APPROVER"],
};

export function can(roles: readonly StaffRole[] | undefined, ability: Ability): boolean {
  return !!roles?.some((r) => NEEDS[ability].includes(r.role));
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
  PLATFORM_ADMIN: "Staff accounts, roles and console settings",
  OPERATIONS_MANAGER: "Routes, places and schedules; reads prices, drivers and vehicles; suspends and reinstates drivers and vehicles",
  VERIFICATION_OFFICER: "Reviews documents; approves, rejects or asks drivers and vehicles for changes",
  FINANCE_OFFICER: "Payments, refunds and payouts; drafts and submits fares and commission",
  FINANCE_APPROVER: "Approves payouts, large refunds, fares and commission made by others",
  SUPPORT_AGENT: "Rider and driver help requests",
  SAFETY_OFFICER: "Incidents and SOS alerts",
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
