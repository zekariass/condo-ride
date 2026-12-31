/** M7a safety desk (API §2.9.10) and M7b support desk (§2.9.11): friendly names over the generated types in lib/api-schema.d.ts (`npm run api:types`). */

import type { components } from "./api-schema";

type S = components["schemas"];

export type IncidentSummary = S["IncidentSummary"];
/** `ride`: also when it is long over. `handledBy`: the staff member who took it last. */
export type IncidentItem = S["IncidentItem"];
export type IncidentPage = { items: IncidentItem[]; nextCursor?: string };
/** `trip` is absent when the driver called. */
export type Incident = S["Incident"];
export type IncidentEntry = S["IncidentEntry"];
export type IncidentText = S["IncidentText"];
/** Full phone numbers. Every reading is audited. */
export type IncidentContacts = S["IncidentContacts"];
export type IncidentClosing = S["IncidentClosing"];
export type IncidentOutcome = IncidentClosing["outcome"];

export const OUTCOMES: IncidentOutcome[] = ["HELPED", "AUTHORITIES", "FALSE_ALARM", "OTHER"];

/** What passenger and driver wrote to each other. Every reading is audited. */
export type ReportedChat = S["ReportedChat"];

// ---------- support ----------

/** How many wait at the desks I work at. */
export type SupportSummary = S["SupportSummary"];
/** `waitingSince`: they wait for an answer. */
export type SupportItem = S["AdminSupportCase"];
export type SupportPage = { items: SupportItem[]; nextCursor?: string };
/** `trip` is absent when a driver asks, `ride` when it is about no trip. */
export type SupportCase = S["AdminSupportCaseDetail"];
export type SupportEntry = S["AdminSupportEntry"];
/** Full phone numbers. Every reading is audited. */
export type SupportContacts = S["SupportCaseContacts"];
export type SupportClosing = S["SupportClosing"];
export type SupportOutcome = SupportClosing["outcome"];
export type SupportTopic = SupportItem["topic"];
export type SupportDesk = SupportItem["desk"];
export type SupportStatus = SupportItem["status"];
export type SupportQuery = { status: SupportStatus; desk?: SupportDesk; mine?: boolean; query?: string };

export const SUPPORT_OUTCOMES: SupportOutcome[] = ["SOLVED", "NOT_SOLVED", "DUPLICATE"];
export const DESK_TOPICS: Record<SupportDesk, SupportTopic[]> = {
  SUPPORT: ["LOST_ITEM", "PAYMENT", "TRIP", "ACCOUNT", "OTHER"],
  SAFETY: ["ACCIDENT", "HARASSMENT", "UNSAFE_DRIVING"],
};
