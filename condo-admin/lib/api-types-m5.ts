/**
 * M5c peak hours and demand (API §2.9.9): friendly names over the generated types in lib/api-schema.d.ts
 * (`npm run api:types`). Only numbers: nobody can be made out.
 */

import type { components } from "./api-schema";

type S = components["schemas"];

/** `own` false: the usual peak hours. `own` without windows: none at all. */
export type RoutePeakHours = S["RoutePeakHours"];
/** `windows` null goes back to the usual ones. */
export type PeakHoursInput = S["PeakHoursInput"];

/** `peopleWaiting` counts each person once; in `items` somebody who fits several routes or times is in each of them. */
export type PeakDemandReport = S["PeakDemandReport"];
export type PeakDemandRow = S["PeakDemandRow"];

/** `daysOfWeek`: bit 0 = Monday. `routes` is empty when no route goes this way. */
export type UnmetAlerts = S["UnmetAlerts"];
export type UnservedSearches = S["UnservedSearches"];
export type UnmetDemand = S["UnmetDemand"];
