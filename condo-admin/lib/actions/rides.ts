"use server";

import { listLiveRides, listRides } from "@/lib/admin-api";
import { toActionError, type ActionError } from "@/lib/api";
import type { LiveRides, RidePage } from "@/lib/api-types-m3c";
import { rideQuery, type TripFilters } from "@/lib/trip-filters";

/** Reads for the live map and the trips table after the first page. The API checks the role on every call. */

type Result<T> = { ok: true; data: T } | ActionError;

export async function listRidesAction(filters: TripFilters, cursor: string): Promise<Result<RidePage>> {
  try {
    return { ok: true, data: await listRides({ ...rideQuery(filters), cursor }) };
  } catch (err) {
    return toActionError(err);
  }
}

export async function liveRidesAction(): Promise<Result<LiveRides>> {
  try {
    return { ok: true, data: await listLiveRides() };
  } catch (err) {
    return toActionError(err);
  }
}
