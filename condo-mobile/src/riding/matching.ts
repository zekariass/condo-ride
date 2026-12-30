/** What the search form can offer before anything is searched: the stop nearest to the person, and the routes that fit. */
import type { Route, RouteLocation } from '@/api/ride-types';
import { minutesOf, toTime } from '@/lib/addis-time';
import { distanceM, type Spot } from '@/map/geo';

import type { PlaceRef } from './search';

/** Further away than that they hardly start there. */
const NEAR_M = 1500;
const HALF_HOUR = 30;
const FIRST = 5 * 60;
const LAST = 23 * 60;

export const running = (routes: Route[] | undefined): Route[] => (routes ?? []).filter((route) => route.status === 'ACTIVE' && route.locations.length > 1);

const refOf = ({ placeId, place }: RouteLocation): PlaceRef => ({ id: placeId, nameEn: place.nameEn, nameAm: place.nameAm });

/** Where they can get on nearby. */
export function nearestStop(routes: Route[], me: Spot | null | undefined): PlaceRef | null {
  if (!me) return null;
  const near = routes
    .flatMap((route) => route.locations.filter((stop) => stop.pickupAllowed))
    .map((stop) => ({ stop, metres: distanceM(me, stop.place.location) }))
    .filter(({ metres }) => metres <= NEAR_M)
    .sort((a, b) => a.metres - b.metres)[0];
  return near ? refOf(near.stop) : null;
}

export interface Match {
  route: Route;
  from: PlaceRef;
  to: PlaceRef;
  minutes: number;
  /** Stops on the way, both ends included. */
  stops: number;
}

/** Routes that go from one place to the other, in this order. An end not chosen yet is that of the route. */
export function matching(routes: Route[], from: PlaceRef | null, to: PlaceRef | null): Match[] {
  return routes.flatMap((route) => {
    const stops = [...route.locations].sort((a, b) => a.seq - b.seq);
    const start = stops.findIndex((stop) => stop.pickupAllowed && (!from || stop.placeId === from.id));
    const end = stops.findLastIndex((stop) => stop.dropoffAllowed && (!to || stop.placeId === to.id));
    if (start < 0 || end <= start) return [];
    const minutes = Math.max(1, Math.round((stops[end].typicalOffsetS - stops[start].typicalOffsetS) / 60));
    return [{ route, from: refOf(stops[start]), to: refOf(stops[end]), minutes, stops: end - start + 1 }];
  });
}

/** Every half hour of the day; `after` leaves out what has passed. */
export function halfHours(after: string | null): string[] {
  const from = after ? Math.max(FIRST, (Math.floor(minutesOf(after) / HALF_HOUR) + 1) * HALF_HOUR) : FIRST;
  return Array.from({ length: Math.max(0, (LAST - from) / HALF_HOUR + 1) }, (_, i) => toTime(Math.floor((from + i * HALF_HOUR) / 60), (from + i * HALF_HOUR) % 60));
}
