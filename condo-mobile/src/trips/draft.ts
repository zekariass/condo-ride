/**
 * The publish form (D03) without its screen: defaults, what the choices mean together, and the request they make.
 * Days and times are Addis Ababa wall-clock.
 */
import type { Vehicle } from '@/api/driver-types';
import type { DriverRide, NewRide, NewSchedule, PaymentWays, RideDraft, Route, RouteLocation, ServiceLocation } from '@/api/ride-types';
import { addDays, addisInstant, minutesOf, timeInAddis, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

export interface TripDraft {
  routeId: string | null;
  /** Null: the only (or first) approved vehicle. */
  vehicleId: string | null;
  /** `YYYY-MM-DD`; with `days`, the first day of the repetition. */
  date: string;
  /** `HH:mm`. */
  time: string;
  /** ISO weekdays; empty for one trip. */
  days: number[];
  /** Null: every approved seat. */
  seats: number | null;
  /** Places of the route the driver does not serve. */
  skipped: string[];
  joinOnTheWay: boolean;
  /** Riders near a stop may ask to be collected at their block. Absent in a draft of an older version. */
  fromBlock?: boolean;
  /** The driver also takes cash. Never chosen for them; counts while the platform allows cash. Absent in an older draft. */
  cash?: boolean;
  /** Departure of the way back, only with `days`. */
  returnTime: string | null;
}

/** What the driver chose last time. */
export interface LastTrip {
  routeId: string;
  time: string;
}

export const DEFAULT_TIME = '07:30';
export const DEFAULT_RETURN_TIME = '17:30';
/** The server's limit; the date picker offers no later day. */
export const MAX_DAYS_AHEAD = 30;
/** Between two trips of the same driver or vehicle. */
export const BUFFER_MINUTES = 15;
/** Riders need some time to book: a departure sooner than this is not suggested, but can be chosen. */
const LEAD_MINUTES = 30;

/** Today at that time, or tomorrow when it is over or almost there. */
export function nextDate(time: string, now: Date): string {
  const today = isoDateInAddis(now);
  return addisInstant(today, time).getTime() - now.getTime() >= LEAD_MINUTES * 60_000 ? today : addDays(today, 1);
}

export function usableRoutes(routes: Route[]): Route[] {
  return routes.filter((route) => route.status === 'ACTIVE' && route.currentVersion && route.locations.length >= 2);
}

export function approvedVehicles(vehicles: Vehicle[]): Vehicle[] {
  return vehicles.filter((vehicle) => vehicle.status === 'APPROVED' && (vehicle.approvedPassengerSeats ?? 0) > 0);
}

/** The most recently published of the driver's trips, for a phone that has no memory of its own. */
export function lastTripOf(rides: DriverRide[]): LastTrip | null {
  const latest = [...rides].sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt))[0];
  return latest ? { routeId: latest.route.id, time: timeInAddis(latest.departureAt) } : null;
}

export function newDraft(routes: Route[], last: LastTrip | null, now: Date): TripDraft {
  const known = usableRoutes(routes);
  const lastRoute = known.find((route) => route.id === last?.routeId);
  const time = last?.time ?? DEFAULT_TIME;
  return {
    routeId: lastRoute?.id ?? (known.length === 1 ? known[0].id : null),
    vehicleId: null,
    date: nextDate(time, now),
    time,
    days: [],
    seats: null,
    skipped: [],
    joinOnTheWay: true,
    returnTime: null,
  };
}

/** The trip that riders need (D02e), otherwise as the driver would start it. */
export function askedDraft(ask: { routeId: string; departureAt: string }, routes: Route[], now: Date): TripDraft | null {
  if (!usableRoutes(routes).some((route) => route.id === ask.routeId) || Number.isNaN(Date.parse(ask.departureAt))) return null;
  const draft = newDraft(routes, { routeId: ask.routeId, time: timeInAddis(ask.departureAt) }, now);
  return Date.parse(ask.departureAt) > now.getTime() ? { ...draft, date: isoDateInAddis(ask.departureAt) } : draft;
}

/** The way back of a trip just published: the reverse route on the same day, once the driver has arrived. */
export function wayBackDraft(ride: DriverRide, routes: Route[], now: Date): TripDraft | null {
  const reverse = reverseOf(routes.find((route) => route.id === ride.route.id), routes);
  if (!reverse) return null;
  const day = isoDateInAddis(ride.departureAt);
  const free = addisInstant(day, DEFAULT_RETURN_TIME).getTime() >= Date.parse(ride.arrivalAt) + BUFFER_MINUTES * 60_000;
  return {
    ...newDraft(routes, { routeId: reverse.id, time: DEFAULT_RETURN_TIME }, now),
    date: free ? day : addDays(day, 1),
    vehicleId: ride.vehicle.id,
  };
}

/** A draft kept on the phone may name things that are gone, or a day that is over. The rest stays as entered. */
export function restoreDraft(draft: TripDraft, routes: Route[], vehicles: Vehicle[], now: Date): TripDraft {
  const past = addisInstant(draft.date, draft.time).getTime() <= now.getTime();
  return {
    ...draft,
    routeId: usableRoutes(routes).some((route) => route.id === draft.routeId) ? draft.routeId : null,
    vehicleId: approvedVehicles(vehicles).some((vehicle) => vehicle.id === draft.vehicleId) ? draft.vehicleId : null,
    date: past ? nextDate(draft.time, now) : draft.date,
  };
}

export function reverseOf(route: Route | undefined, routes: Route[]): Route | undefined {
  return route?.reverseRouteId ? usableRoutes(routes).find((other) => other.id === route.reverseRouteId) : undefined;
}

/** First day from `date` on one of `days`, not already gone. */
export function firstOccurrence(date: string, days: number[], time: string, now: Date): string {
  for (let i = 0; i <= 7; i++) {
    const day = addDays(date, i);
    if (days.includes(weekdayOf(day)) && addisInstant(day, time).getTime() > now.getTime()) return day;
  }
  return date;
}

export type DraftProblem = 'route' | 'vehicle' | 'past' | 'stops' | 'returnOverlap';

export interface Trip {
  route?: Route;
  reverse?: Route;
  vehicle?: Vehicle;
  seats: number;
  maxSeats: number;
  repeats: boolean;
  /** The day of the trip, or of the first one. */
  firstDate: string;
  problem: DraftProblem | null;
}

/** The choices with the defaults filled in, and the first thing that keeps the trip from being published. */
export function readDraft(draft: TripDraft, routes: Route[], vehicles: Vehicle[], now: Date): Trip {
  const route = usableRoutes(routes).find((r) => r.id === draft.routeId);
  const approved = approvedVehicles(vehicles);
  const vehicle = approved.find((v) => v.id === draft.vehicleId) ?? approved[0];
  const reverse = reverseOf(route, routes);
  const maxSeats = vehicle?.approvedPassengerSeats ?? 0;
  const repeats = draft.days.length > 0;
  const firstDate = repeats ? firstOccurrence(draft.date, draft.days, draft.time, now) : draft.date;

  const problem = ((): DraftProblem | null => {
    if (!vehicle) return 'vehicle';
    if (!route) return 'route';
    if (!stopsWork(route.locations, draft.skipped)) return 'stops';
    if (addisInstant(firstDate, draft.time).getTime() <= now.getTime()) return 'past';
    if (repeats && draft.returnTime && reverse && overlaps(draft.time, route, draft.returnTime, reverse)) return 'returnOverlap';
    return null;
  })();

  return {
    route,
    reverse,
    vehicle,
    maxSeats,
    seats: Math.min(Math.max(draft.seats ?? maxSeats, 1), Math.max(maxSeats, 1)),
    repeats,
    firstDate,
    problem,
  };
}

/** Somebody can get on, and get off at a later stop. */
export function stopsWork(locations: RouteLocation[], skipped: string[]): boolean {
  const served = locations.filter((location) => !skipped.includes(location.placeId));
  const first = served.findIndex((location) => location.pickupAllowed);
  return first >= 0 && served.slice(first + 1).some((location) => location.dropoffAllowed);
}

function overlaps(out: string, outRoute: Route, back: string, backRoute: Route): boolean {
  const span = (time: string, route: Route) => {
    const start = minutesOf(time);
    return [start, start + (route.currentVersion?.typicalDurationS ?? 0) / 60 + BUFFER_MINUTES];
  };
  const [outStart, outEnd] = span(out, outRoute);
  const [backStart, backEnd] = span(back, backRoute);
  return outStart < backEnd && backStart < outEnd;
}

/** Undefined when every stop is served, which is the server's default. */
export function serviceLocations(locations: RouteLocation[], skipped: string[]): ServiceLocation[] | undefined {
  const served = locations.filter((location) => !skipped.includes(location.placeId));
  if (served.length === locations.length) return undefined;
  const first = served.find((location) => location.pickupAllowed);
  return served.map((location) => ({
    placeId: location.placeId,
    pickup: location.pickupAllowed,
    dropoff: location.dropoffAllowed,
    initialCollection: location === first,
  }));
}

/** What the estimate is asked for; null while something is missing. */
export function estimateRequest(draft: TripDraft, trip: Trip): RideDraft | null {
  if (!trip.route?.currentVersion || !trip.vehicle || trip.problem) return null;
  const served = serviceLocations(trip.route.locations, draft.skipped);
  return {
    vehicleId: trip.vehicle.id,
    routeVersionId: trip.route.currentVersion.id,
    departureAt: addisInstant(trip.firstDate, draft.time).toISOString(),
    seatsOffered: trip.seats,
    ...(served ? { serviceLocations: served } : {}),
  };
}

export function returnEstimateRequest(draft: TripDraft, trip: Trip): RideDraft | null {
  if (!trip.repeats || !draft.returnTime || !trip.reverse?.currentVersion || !trip.vehicle || trip.problem) return null;
  return {
    vehicleId: trip.vehicle.id,
    routeVersionId: trip.reverse.currentVersion.id,
    departureAt: addisInstant(trip.firstDate, draft.returnTime).toISOString(),
    seatsOffered: trip.seats,
  };
}

export type TripRequest = { kind: 'ride'; body: NewRide } | { kind: 'schedule'; body: NewSchedule };

export function publishRequest(draft: TripDraft, trip: Trip): TripRequest | null {
  const base = estimateRequest(draft, trip);
  if (!base) return null;
  const paymentMethods: NewRide['paymentMethods'] = draft.cash ? ['CASH', 'GATEWAY'] : ['GATEWAY'];
  const terms = { paymentMethods, enRouteBookingEnabled: draft.joinOnTheWay, blockPickupEnabled: !!draft.fromBlock };
  if (!trip.repeats) return { kind: 'ride', body: { ...base, ...terms } };
  const { departureAt: _first, ...rest } = base;
  return {
    kind: 'schedule',
    body: {
      ...rest,
      ...terms,
      daysOfWeek: [...draft.days].sort((a, b) => a - b),
      departureTime: draft.time,
      validFrom: trip.firstDate,
      ...(draft.returnTime && trip.reverse?.currentVersion
        ? { returnTrip: { routeVersionId: trip.reverse.currentVersion.id, departureTime: draft.returnTime } }
        : {}),
    },
  };
}

/**
 * What the form says about paying. Online needs no consent; cash is asked for while the platform allows it, and is the
 * only way while nobody can pay online.
 */
export type PayQuestion = 'alsoCash' | 'onlineOnly' | 'cashOnly' | 'noWay';

export function payQuestion({ online, cash }: PaymentWays): PayQuestion {
  if (online) return cash ? 'alsoCash' : 'onlineOnly';
  return cash ? 'cashOnly' : 'noWay';
}

/** Riders could pay for the trip as it stands. The server refuses one that nobody could pay for. */
export function canBePaid(draft: TripDraft, ways: PaymentWays): boolean {
  return ways.online || (ways.cash && !!draft.cash);
}

/** The route's hours on that day when the departure is outside them; null when it is inside or there are none. */
export function outsideHours(route: Route | undefined, date: string, time: string): { start: string; end: string }[] | null {
  if (!route || route.serviceWindows.length === 0) return null;
  const weekday = weekdayOf(date);
  const today = route.serviceWindows.filter((window) => window.weekday === weekday);
  const at = minutesOf(time);
  const inside = today.some((window) => at >= minutesOf(window.start) && at <= (window.end.startsWith('24') ? 1440 : minutesOf(window.end)));
  return inside ? null : today.map(({ start, end }) => ({ start, end }));
}
