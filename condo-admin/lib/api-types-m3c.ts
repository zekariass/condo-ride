/**
 * M3c rides contract (API §2.9.6): friendly names over the generated types in lib/api-schema.d.ts
 * (`npm run api:types`). Rides carry nothing about passengers but how many seats they take.
 *
 * Generated nullable members (`?: T | null`) arrive absent rather than null, as everywhere in the API.
 */

import type { components, operations } from "./api-schema";

type S = components["schemas"];

export type AdminRide = S["AdminRide"];
export type RideStatus = AdminRide["status"];
export type RideQuery = NonNullable<operations["adminListRides"]["parameters"]["query"]>;
export type RidePage = S["CursorPageAdminRide"];

export type LiveRide = S["AdminLiveRide"];
export type LiveRides = S["AdminLiveRides"];
export type RideAttention = NonNullable<LiveRide["attention"]>;

/** In the order a ride goes through them. */
export const RIDE_STATUSES = ["DRAFT", "PUBLISHED", "READY_TO_DEPART", "IN_PROGRESS", "COMPLETED", "CANCELLED", "NOT_OPERATED"] as const satisfies readonly RideStatus[];
