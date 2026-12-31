/**
 * DEVELOPMENT ONLY. Bookings on a ride that is running, or has just ended, each with what the server would say about
 * the vehicle. Reached only through src/dev (riding-answers.ts, scenario `road`). Times count from the moment the
 * scenario was chosen, so estimates come closer while a screen is open.
 */
import type { Booking } from '@/api/booking-types';
import type { LiveStop, RideLive } from '@/api/run-types';
import type { Route } from '@/api/ride-types';

const MINUTE = 60_000;

interface Spec {
  /** Planned minutes until the passenger's pickup, and how much later than planned the vehicle runs. */
  pickupIn: number;
  late?: number;
  ride: Booking['ride']['status'];
  /** Stops departed from, and the one it stands at. */
  gone?: number;
  at?: number;
  /** Minutes since the last position; absent: none. */
  seen?: number;
  /** Seconds the driver still waits at the stop. */
  waits?: number;
  booking?: Partial<Booking>;
}

const PICKUP = 2;
const BLOCK = { blockPickup: { label: 'Site 5, Blk 9', location: { lat: 9.0231, lng: 38.8609 } } } as const;
const JOINED = { participationType: 'EN_ROUTE' } as const;
const OVER = { boarding: undefined, cancellable: false } as const;

export const ROAD: Record<string, Spec> = {
  /** Not set off, half an hour to go / planned a while ago and still not started. */
  ahead: { pickupIn: 30, ride: 'PUBLISHED', booking: { cancellable: true } },
  notstarted: { pickupIn: -9, ride: 'PUBLISHED', booking: { cancellable: true } },
  ready: { pickupIn: 14, ride: 'READY_TO_DEPART', seen: 0, booking: { cancellable: true } },
  coming: { pickupIn: 6, ride: 'IN_PROGRESS', gone: 1, seen: 0 },
  behind: { pickupIn: -2, late: 9, ride: 'IN_PROGRESS', gone: 1, seen: 0 },
  old: { pickupIn: 4, ride: 'IN_PROGRESS', gone: 1, seen: 4 },
  blind: { pickupIn: 7, ride: 'IN_PROGRESS', gone: 1 },
  overdue: { pickupIn: -6, ride: 'IN_PROGRESS', gone: 1, seen: 11 },
  here: { pickupIn: -1, ride: 'IN_PROGRESS', gone: 1, at: 2, seen: 0, waits: 110 },
  waited: { pickupIn: -5, ride: 'IN_PROGRESS', gone: 1, at: 2, seen: 0, waits: 0 },
  /** Collected at the block, four minutes before the stop: ahead, coming, nobody knows where, and already at the stop. */
  blockahead: { pickupIn: 34, ride: 'PUBLISHED', booking: { ...BLOCK, cancellable: true } },
  block: { pickupIn: 10, ride: 'IN_PROGRESS', gone: 1, seen: 0, booking: BLOCK },
  blocklost: { pickupIn: -3, ride: 'IN_PROGRESS', gone: 1, seen: 11, booking: BLOCK },
  blockhere: { pickupIn: -1, ride: 'IN_PROGRESS', gone: 1, at: 2, seen: 0, waits: 110, booking: BLOCK },
  left: { pickupIn: -8, ride: 'IN_PROGRESS', gone: 2, seen: 0 },
  accepted: { pickupIn: 7, ride: 'IN_PROGRESS', gone: 1, seen: 0, booking: JOINED },
  aboard: { pickupIn: -9, ride: 'IN_PROGRESS', gone: 2, seen: 0, booking: { ...OVER, status: 'BOARDED' } },
  arriving: { pickupIn: -21, ride: 'IN_PROGRESS', gone: 3, at: 4, seen: 0, booking: { ...OVER, status: 'BOARDED', cashCollectionStatus: 'COLLECTED' } },
  arrived: { pickupIn: -28, ride: 'COMPLETED', booking: { ...OVER, status: 'COMPLETED', cashCollectionStatus: 'COLLECTED', canRate: true } },
  rated: { pickupIn: -300, ride: 'COMPLETED', booking: { ...OVER, status: 'COMPLETED', cashCollectionStatus: 'NOT_COLLECTED', rating: { stars: 4 } } },
  missed: { pickupIn: -40, ride: 'IN_PROGRESS', booking: { ...OVER, status: 'NO_SHOW' } },
  notrun: { pickupIn: -20, ride: 'NOT_OPERATED', booking: { ...OVER, status: 'CANCELLED', cancelledBy: 'SYSTEM', cancelReason: 'RIDE_NOT_OPERATED' } },
  calledoff: { pickupIn: 10, ride: 'CANCELLED', booking: { ...OVER, status: 'CANCELLED', cancelledBy: 'DRIVER', cancelReason: 'DRIVER_CANCELLED' } },
  declined: { pickupIn: 8, ride: 'IN_PROGRESS', booking: { ...JOINED, ...OVER, status: 'REJECTED' } },
  noanswer: { pickupIn: 8, ride: 'IN_PROGRESS', booking: { ...JOINED, ...OVER, status: 'EXPIRED' } },
};

let chosenAt = 0;
export const startRoad = () => {
  chosenAt = Date.now();
};

const plannedAt = (route: Route, spec: Spec, seq: number) => {
  const offset = (n: number) => route.locations[n - 1].typicalOffsetS * 1000;
  return chosenAt + spec.pickupIn * MINUTE + offset(seq) - offset(PICKUP);
};
export const roadDeparture = (route: Route, name: string) => plannedAt(route, ROAD[name], 1);

const iso = (at: number) => new Date(at).toISOString();

/** Null: this ride is not one of them. */
export function roadLive(route: Route, name: string): RideLive | null {
  const spec = ROAD[name];
  if (!spec) return null;
  const { gone = 0, at, late = 0, seen, waits = 0 } = spec;
  const head = { rideId: name, status: spec.ride, waitMinutes: 3, serverTime: iso(Date.now()) };
  if (['COMPLETED', 'CANCELLED', 'NOT_OPERATED'].includes(spec.ride)) return { ...head, stops: [] };
  const stops = route.locations.map((stop): LiveStop => {
    const planned = plannedAt(route, spec, stop.seq);
    const passed = stop.seq <= gone;
    const here = stop.seq === at;
    return {
      seq: stop.seq,
      placeId: stop.placeId,
      nameEn: stop.place.nameEn,
      nameAm: stop.place.nameAm,
      location: stop.place.location,
      plannedAt: iso(planned),
      passed,
      approximate: seen === undefined || seen > 1,
      ...(passed ? { arrivedAt: iso(planned - MINUTE), departedAt: iso(planned) } : here ? { arrivedAt: iso(chosenAt - MINUTE), waitsUntil: iso(chosenAt + waits * 1000) } : { eta: iso(planned + late * MINUTE) }),
    };
  });
  const [from, to] = [stops[Math.max(0, gone - 1)].location, stops[Math.min(stops.length - 1, gone)].location];
  const here = at ? stops[at - 1].location : { lat: (from.lat + 2 * to.lat) / 3, lng: (from.lng + 2 * to.lng) / 3 };
  return {
    ...head,
    ...(gone ? { startedAt: iso(plannedAt(route, spec, 1)) } : {}),
    ...(seen === undefined ? {} : { position: { ...here, recordedAt: iso(seen === 0 ? Date.now() - 5_000 : chosenAt - seen * MINUTE), stale: seen > 1 } }),
    stops,
  };
}
