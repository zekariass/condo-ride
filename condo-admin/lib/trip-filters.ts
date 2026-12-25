import { RIDE_STATUSES, type RideQuery, type RideStatus } from "./api-types-m3c";
import { addisLocalToIso } from "./format";

/** The trips table's filters as they stand in the URL. Days are Addis Ababa calendar days, both included. */
export type TripFilters = { status?: RideStatus; routeId?: string; from?: string; to?: string };

type Raw = Partial<Record<keyof TripFilters, string | string[]>>;

const UUIDISH = /^[A-Za-z0-9-]{1,64}$/;
const DAY_MS = 86_400_000;
const PAGE_SIZE = 25;

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** Midnight in Addis Ababa at the start of the day, or null for something that is not a calendar day. */
const startOf = (day: string | undefined) => (day ? addisLocalToIso(`${day}T00:00`) : null);

/** Drops what the API would refuse, so an old or edited link still opens. Also runs on what a client sends back. */
export function readTripFilters(raw: Raw): TripFilters {
  const status = one(raw.status);
  const routeId = one(raw.routeId);
  const day = (v: string | string[] | undefined) => (startOf(one(v)) ? one(v) : undefined);
  return {
    status: RIDE_STATUSES.find((s) => s === status),
    routeId: routeId && UUIDISH.test(routeId) ? routeId : undefined,
    from: day(raw.from),
    to: day(raw.to),
  };
}

/** The API takes departure instants, `to` excluded: the last day ends where the next one starts. */
export function rideQuery(filters: TripFilters): RideQuery {
  const f = readTripFilters(filters);
  const last = startOf(f.to);
  return {
    status: f.status,
    routeId: f.routeId,
    from: startOf(f.from) ?? undefined,
    to: last ? new Date(Date.parse(last) + DAY_MS).toISOString() : undefined,
    limit: PAGE_SIZE,
  };
}
