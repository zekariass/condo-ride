import type { Vehicle } from '@/api/driver-types';
import type { DriverRide, Route } from '@/api/ride-types';
import { addDays, addisInstant, stepTime, weekdayOf } from '@/lib/addis-time';

import {
  askedDraft,
  canBePaid,
  estimateRequest,
  firstOccurrence,
  lastTripOf,
  newDraft,
  nextDate,
  outsideHours,
  payQuestion,
  publishRequest,
  readDraft,
  restoreDraft,
  returnEstimateRequest,
  serviceLocations,
  stopsWork,
  wayBackDraft,
  type TripDraft,
} from '../draft';

function route(id: string, reverseRouteId?: string, extra: Partial<Route> = {}): Route {
  const stop = (placeId: string, seq: number, pickupAllowed: boolean, dropoffAllowed: boolean) => ({ placeId, seq, pickupAllowed, dropoffAllowed });
  return {
    id,
    status: 'ACTIVE',
    reverseRouteId,
    serviceWindows: [],
    currentVersion: { id: `${id}-v1`, typicalDurationS: 3000 },
    locations: [stop('a', 1, true, false), stop('b', 2, true, true), stop('c', 3, false, true)],
    ...extra,
  } as unknown as Route;
}
const ROUTES = [route('out', 'back'), route('back', 'out')];
const CAR = { id: 'car', status: 'APPROVED', approvedPassengerSeats: 4 } as Vehicle;
// Friday 25 December 2026, 08:00 in Addis Ababa.
const NOW = new Date('2026-12-25T05:00:00Z');
const base: TripDraft = {
  routeId: 'out', vehicleId: null, date: '2026-12-26', time: '07:30', days: [], seats: null, skipped: [], joinOnTheWay: true, returnTime: null,
};
const read = (patch: Partial<TripDraft> = {}) => {
  const draft = { ...base, ...patch };
  return { draft, trip: readDraft(draft, ROUTES, [CAR], NOW) };
};

describe('Addis Ababa wall-clock', () => {
  it('is three hours ahead of UTC whatever the zone of the phone', () => {
    expect(addisInstant('2026-12-26', '07:30').toISOString()).toBe('2026-12-26T04:30:00.000Z');
    expect(addisInstant('2026-12-26', '01:15').toISOString()).toBe('2026-12-25T22:15:00.000Z');
  });

  it('steps along the quarter hours and around midnight', () => {
    expect(stepTime('07:20', 15, 1)).toBe('07:30');
    expect(stepTime('07:20', 15, -1)).toBe('07:15');
    expect(stepTime('07:30', 15, 1)).toBe('07:45');
    expect(stepTime('23:45', 15, 1)).toBe('00:00');
    expect(stepTime('00:00', 15, -1)).toBe('23:45');
  });

  it('counts days across months and names ISO weekdays', () => {
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(weekdayOf('2026-12-25')).toBe(5);
    expect(weekdayOf('2026-12-27')).toBe(7);
  });
});

describe('defaults', () => {
  it('suggests today only when riders still have time to book', () => {
    expect(nextDate('07:30', NOW)).toBe('2026-12-26');
    expect(nextDate('08:20', NOW)).toBe('2026-12-26');
    expect(nextDate('08:30', NOW)).toBe('2026-12-25');
    // 23:00 UTC is already the next day in Addis Ababa.
    expect(nextDate('07:30', new Date('2026-12-25T23:00:00Z'))).toBe('2026-12-26');
  });

  it('takes the last route and time, every approved seat, every stop, joining on the way, and no cash', () => {
    const draft = newDraft(ROUTES, { routeId: 'back', time: '17:45' }, NOW);
    expect(draft).toMatchObject({ routeId: 'back', time: '17:45', date: '2026-12-25', joinOnTheWay: true });
    const trip = readDraft(draft, ROUTES, [CAR], NOW);
    expect(publishRequest(draft, trip)).toEqual({
      kind: 'ride',
      body: {
        vehicleId: 'car',
        routeVersionId: 'back-v1',
        departureAt: '2026-12-25T14:45:00.000Z',
        seatsOffered: 4,
        paymentMethods: ['GATEWAY'],
        enRouteBookingEnabled: true,
        blockPickupEnabled: false,
      },
    });
  });

  it('chooses the only route, and asks when there are several and none was used before', () => {
    expect(newDraft([ROUTES[0]], null, NOW).routeId).toBe('out');
    expect(newDraft(ROUTES, null, NOW).routeId).toBeNull();
    expect(newDraft([route('x', undefined, { status: 'PAUSED' })], null, NOW).routeId).toBeNull();
  });

  it('reads the last trip from the server on a new phone', () => {
    const rides = [
      { route: { id: 'out' }, departureAt: '2026-12-26T04:30:00Z', publishedAt: '2026-12-20T00:00:00Z' },
      { route: { id: 'back' }, departureAt: '2026-12-26T14:45:00Z', publishedAt: '2026-12-21T00:00:00Z' },
    ] as DriverRide[];
    expect(lastTripOf(rides)).toEqual({ routeId: 'back', time: '17:45' });
    expect(lastTripOf([])).toBeNull();
  });

  it('prepares the way back on the same day, or the next when the driver arrives too late', () => {
    const ride = { route: { id: 'out' }, vehicle: { id: 'car' }, departureAt: '2026-12-26T04:30:00Z', arrivalAt: '2026-12-26T05:20:00Z' } as DriverRide;
    expect(wayBackDraft(ride, ROUTES, NOW)).toMatchObject({ routeId: 'back', date: '2026-12-26', time: '17:30' });
    expect(wayBackDraft({ ...ride, arrivalAt: '2026-12-26T14:20:00Z' }, ROUTES, NOW)?.date).toBe('2026-12-27');
    expect(wayBackDraft(ride, [route('out')], NOW)).toBeNull();
  });
});

describe('a trip that riders need', () => {
  const ask = { routeId: 'back', departureAt: '2026-12-26T14:00:00.000Z' };

  it('starts with that route and time, and nothing else chosen', () => {
    expect(askedDraft(ask, ROUTES, NOW)).toMatchObject({ routeId: 'back', date: '2026-12-26', time: '17:00', days: [], seats: null, vehicleId: null });
    // The same day, although a trip so soon would not be suggested.
    expect(askedDraft({ ...ask, departureAt: '2026-12-25T05:15:00Z' }, ROUTES, NOW)).toMatchObject({ date: '2026-12-25', time: '08:15' });
  });

  it('moves on when the time has passed and is nothing without the route', () => {
    expect(askedDraft({ ...ask, departureAt: '2026-12-25T04:00:00Z' }, ROUTES, NOW)).toMatchObject({ date: '2026-12-26', time: '07:00' });
    expect(askedDraft({ ...ask, routeId: 'gone' }, ROUTES, NOW)).toBeNull();
    expect(askedDraft({ ...ask, departureAt: 'soon' }, ROUTES, NOW)).toBeNull();
  });
});

describe('a draft kept on the phone', () => {
  it('comes back as entered', () => {
    const draft = { ...base, seats: 2, skipped: ['b'], days: [1, 2] };
    expect(restoreDraft(draft, ROUTES, [CAR], NOW)).toEqual(draft);
  });

  it('moves a day that is over and drops a route or vehicle that is gone', () => {
    const restored = restoreDraft({ ...base, date: '2026-12-24', routeId: 'gone', vehicleId: 'old' }, ROUTES, [CAR], NOW);
    expect(restored).toMatchObject({ date: '2026-12-26', routeId: null, vehicleId: null, time: '07:30' });
  });
});

describe('problems', () => {
  it('names what is missing or cannot work', () => {
    expect(read().trip.problem).toBeNull();
    expect(read({ routeId: null }).trip.problem).toBe('route');
    expect(readDraft(base, ROUTES, [{ ...CAR, status: 'PENDING' } as Vehicle], NOW).problem).toBe('vehicle');
    expect(read({ date: '2026-12-25' }).trip.problem).toBe('past');
    expect(read({ skipped: ['b', 'c'] }).trip.problem).toBe('stops');
    expect(read({ days: [1], returnTime: '08:00' }).trip.problem).toBe('returnOverlap');
    expect(read({ days: [1], returnTime: '08:35' }).trip.problem).toBeNull();
  });

  it('never offers more seats than approved', () => {
    expect(read({ seats: 9 }).trip.seats).toBe(4);
    expect(publishRequest(read({ skipped: ['b', 'c'] }).draft, read({ skipped: ['b', 'c'] }).trip)).toBeNull();
  });
});

describe('repeating', () => {
  it('starts on the first chosen day that is not over', () => {
    // Friday 07:30 is over at 08:00, so the next Friday.
    expect(firstOccurrence('2026-12-25', [5], '07:30', NOW)).toBe('2027-01-01');
    expect(firstOccurrence('2026-12-25', [5], '09:00', NOW)).toBe('2026-12-25');
    expect(firstOccurrence('2026-12-26', [1, 3], '07:30', NOW)).toBe('2026-12-28');
  });

  it('makes a schedule in wall-clock time with the way back', () => {
    const { draft, trip } = read({ days: [5, 1], returnTime: '17:30' });
    expect(publishRequest(draft, trip)).toEqual({
      kind: 'schedule',
      body: {
        vehicleId: 'car',
        routeVersionId: 'out-v1',
        daysOfWeek: [1, 5],
        departureTime: '07:30',
        seatsOffered: 4,
        paymentMethods: ['GATEWAY'],
        enRouteBookingEnabled: true,
        blockPickupEnabled: false,
        validFrom: '2026-12-28',
        returnTrip: { routeVersionId: 'back-v1', departureTime: '17:30' },
      },
    });
    expect(estimateRequest(draft, trip)?.departureAt).toBe('2026-12-28T04:30:00.000Z');
    expect(returnEstimateRequest(draft, trip)?.departureAt).toBe('2026-12-28T14:30:00.000Z');
  });

  it('asks for no way back for one trip', () => {
    const { draft, trip } = read({ returnTime: '17:30' });
    expect(returnEstimateRequest(draft, trip)).toBeNull();
  });
});

describe('how riders pay', () => {
  const [both, online, cash, none] = [
    { online: true, cash: true },
    { online: true, cash: false },
    { online: false, cash: true },
    { online: false, cash: false },
  ];

  it('asks for cash only while the platform allows it', () => {
    expect([both, online, cash, none].map(payQuestion)).toEqual(['alsoCash', 'onlineOnly', 'cashOnly', 'noWay']);
  });

  it('offers cash only when the driver has switched it on', () => {
    const methods = (patch: Partial<TripDraft>) => {
      const { draft, trip } = read(patch);
      return publishRequest(draft, trip)?.body.paymentMethods;
    };
    expect(methods({})).toEqual(['GATEWAY']);
    expect(methods({ cash: true })).toEqual(['CASH', 'GATEWAY']);
    expect(methods({ cash: true, days: [1] })).toEqual(['CASH', 'GATEWAY']);
  });

  it('starts every trip without cash, also the way back', () => {
    const ride = { route: { id: 'out' }, vehicle: { id: 'car' }, departureAt: '2026-12-26T04:30:00Z', arrivalAt: '2026-12-26T05:20:00Z', paymentMethods: ['CASH', 'GATEWAY'] } as DriverRide;
    expect([newDraft(ROUTES, null, NOW).cash, wayBackDraft(ride, ROUTES, NOW)?.cash]).toEqual([undefined, undefined]);
  });

  it('can be published only when somebody could pay', () => {
    const paid = (draft: TripDraft) => [both, online, cash, none].map((ways) => canBePaid(draft, ways));
    expect(paid(base)).toEqual([true, true, false, false]);
    expect(paid({ ...base, cash: true })).toEqual([true, true, true, false]);
  });
});

describe('stops', () => {
  const { locations } = ROUTES[0];
  it('leaves the default to the server and otherwise sends the served stops', () => {
    expect(serviceLocations(locations, [])).toBeUndefined();
    expect(serviceLocations(locations, ['a'])).toEqual([
      { placeId: 'b', pickup: true, dropoff: true, initialCollection: true },
      { placeId: 'c', pickup: false, dropoff: true, initialCollection: false },
    ]);
  });
  it('needs a stop to get on before one to get off', () => {
    expect(stopsWork(locations, ['a'])).toBe(true);
    expect(stopsWork(locations, ['a', 'b'])).toBe(false);
  });
});

describe('hours of the route', () => {
  const limited = route('x', undefined, { serviceWindows: [{ weekday: 5, start: '06:00', end: '09:00' }] } as Partial<Route>);
  it('tells the hours of the day when the departure is outside them', () => {
    expect(outsideHours(limited, '2026-12-25', '07:30')).toBeNull();
    expect(outsideHours(limited, '2026-12-25', '10:00')).toEqual([{ start: '06:00', end: '09:00' }]);
    expect(outsideHours(limited, '2026-12-26', '07:30')).toEqual([]);
    expect(outsideHours(ROUTES[0], '2026-12-26', '03:00')).toBeNull();
  });
});
