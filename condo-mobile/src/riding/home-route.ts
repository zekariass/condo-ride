import type { TimelineRide } from '@/api/booking-types';

/** Rides that can still be taken: not left yet, or on their way and open to a request. */
export function departuresAhead(rides: TimelineRide[], now: number): TimelineRide[] {
  return rides.filter((ride) => ride.onTheWay || Date.parse(ride.departureAt) > now);
}

/**
 * The route Home opens on: the first in order of preference that has departures. A route without any is shown only
 * when no other has some, or when the passenger has just chosen it. `counts`: null while not known yet.
 */
export function routeToOpen(order: string[], counts: (number | null)[], chosen?: string): { routeId?: string; waiting: boolean } {
  if (chosen && order.includes(chosen)) return { routeId: chosen, waiting: false };
  for (const [i, routeId] of order.entries()) {
    if (counts[i] === null) return { waiting: true };
    if (counts[i]) return { routeId, waiting: false };
  }
  return { routeId: order[0], waiting: false };
}
