/** M7a safety desk (API §2.9.10): friendly names over the generated types in lib/api-schema.d.ts (`npm run api:types`). */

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
