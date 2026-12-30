/** The way the map of the results shows: that of the first ride, or without rides that of a route between the two places. */
import type { RideResult } from '@/api/booking-types';
import type { Route } from '@/api/ride-types';
import { between, type Line, type Spot } from '@/map/geo';

import type { RideSearch } from './search';

export interface WayEnd {
  placeId: string;
  nameEn: string;
  nameAm: string;
  location: Spot;
}

export interface Way {
  routeId: string | null;
  from: WayEnd;
  to: WayEnd;
  /** The stops it passes, without the two ends. */
  between: WayEnd[];
  line: Line;
}

const endOf = ({ placeId, place }: Route['locations'][number]): WayEnd => ({ placeId, nameEn: place.nameEn, nameAm: place.nameAm, location: place.location });

export function wayOf(routes: Route[], search: Pick<RideSearch, 'from' | 'to'>, first?: Pick<RideResult, 'route' | 'pickup' | 'dropoff'>): Way | null {
  const [fromId, toId] = first ? [first.pickup.placeId, first.dropoff.placeId] : [search.from?.id, search.to?.id];
  if (!fromId || !toId) return null;
  const route = routes.find((one) => {
    if (first ? one.id !== first.route.id : one.status !== 'ACTIVE') return false;
    const [a, b] = [fromId, toId].map((id) => one.locations.findIndex((stop) => stop.placeId === id));
    return a >= 0 && b > a;
  });
  const known = (id: string) => routes.flatMap((one) => one.locations).find((stop) => stop.placeId === id);
  const [a, b] = [known(fromId), known(toId)];
  const from = first?.pickup ?? (a && endOf(a));
  const to = first?.dropoff ?? (b && endOf(b));
  if (!from || !to) return null;
  const stops = route?.locations ?? [];
  const index = (id: string) => stops.findIndex((stop) => stop.placeId === id);
  return {
    routeId: route?.id ?? null,
    from,
    to,
    between: route ? stops.slice(index(fromId) + 1, index(toId)).map(endOf) : [],
    line: between(from.location, to.location, route?.geometry?.coordinates),
  };
}
