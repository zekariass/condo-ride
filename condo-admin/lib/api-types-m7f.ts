/** M7f settings (API §2.9.14–2.9.16): friendly names over the generated types in lib/api-schema.d.ts (`npm run api:types`). */

import type { components } from "./api-schema";

type S = components["schemas"];

/** One thing the app works with, such as how a booking is cancelled. `usual` is what counts until somebody changes it. */
export type Rule = S["Rule"];
export type RuleValue = S["RuleValue"];
export type RuleChange = S["RuleChange"];
export type RuleVersion = S["RuleVersion"];

export type AuditEntry = S["AuditEntry"];
export type AuditPage = { items: AuditEntry[]; nextCursor?: string };

export type DataRequest = S["DataRequest"];
export type DataRequestKind = DataRequest["kind"];
export type NewDataRequest = S["NewDataRequest"];
export type DataRequestAnswer = S["DataRequestAnswer"];
export type DataRequestPage = { items: DataRequest[]; nextCursor?: string };

export type DataBreach = S["DataBreach"];
export type DataBreachEntry = S["DataBreachEntry"];
export type DataBreachChange = S["DataBreachChange"];
export type DataBreachPage = { items: DataBreach[]; nextCursor?: string };

export const DATA_REQUEST_KINDS: DataRequestKind[] = ["COPY", "CORRECTION", "DELETION", "OBJECTION", "OTHER"];
