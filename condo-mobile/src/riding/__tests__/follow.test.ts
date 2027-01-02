import type { Booking } from '@/api/booking-types';
import type { LiveStop, RideLive } from '@/api/run-types';

import { approach, bookingPollMs, followable, followRide, shownStops } from '../follow';

const MINUTE = 60_000;
const NOW = Date.parse('2026-12-25T04:30:00Z');
const at = (minutes: number) => new Date(NOW + minutes * MINUTE).toISOString();

type Status = Booking['ride']['status'];
const booking = (extra: { status?: Booking['status']; ride?: Status; pickup?: number; departure?: number } = {}) =>
  ({
    status: extra.status ?? 'CONFIRMED',
    participationType: 'ADVANCE',
    pickup: { seq: 3, at: at(extra.pickup ?? 10) },
    dropoff: { seq: 4, at: at((extra.pickup ?? 10) + 20) },
    ride: { status: extra.ride ?? 'IN_PROGRESS', departureAt: at(extra.departure ?? -5), vehicle: { categoryCode: 'CAR' } },
  }) as unknown as Booking;

/** Five stops on a line, 10 minutes apart from `first`; `gone` of them are behind. */
function live({ gone = 1, here, eta = 0, seen = 0, status = 'IN_PROGRESS', answered = 0, position = 0.25 }: {
  gone?: number;
  here?: number;
  eta?: number;
  seen?: number | null;
  status?: Status;
  answered?: number;
  position?: number;
} = {}): RideLive {
  const stops = [1, 2, 3, 4, 5].map((seq): LiveStop => {
    const planned = -10 + (seq - 1) * 10;
    return {
      seq, placeId: `p${seq}`, nameEn: `S${seq}`, nameAm: `S${seq}`, location: { lat: 9, lng: 38 + seq / 100 }, plannedAt: at(planned),
      approximate: seen === null, passed: seq <= gone,
      ...(seq <= gone ? { arrivedAt: at(planned), departedAt: at(planned) } : seq === here ? { arrivedAt: at(-1), waitsUntil: at(2) } : { eta: at(planned + eta) }),
    };
  });
  return {
    rideId: 'r', status, waitMinutes: 3, serverTime: at(-answered), stops,
    ...(seen === null ? {} : { position: { lat: 9, lng: 38 + (gone + position) / 100, recordedAt: at(-seen), stale: seen > 1 } }),
  };
}

it('puts the vehicle between the stop behind it and the next one', () => {
  const view = followRide(booking(), live(), NOW);
  expect(view).toMatchObject({ phase: 'coming', minutes: 10, approximate: false, stopsAway: 1, lateMinutes: 0, positionOld: false });
  expect(view.vehicle).toMatchObject({ afterSeq: 1, old: false });
  expect(view.vehicle?.share).toBeCloseTo(0.25);
  expect(view.stops.map((stop) => stop.seq)).toEqual([3, 4]);
});

it('draws it before the first stop while the driver is still on the way there', () => {
  const view = followRide(booking(), live({ gone: 0, status: 'READY_TO_DEPART' }), NOW);
  expect(view.vehicle).toEqual({ afterSeq: null, share: 0, old: false });
  expect(view.stopsAway).toBe(2);
});

it('calls a position old, and the time approximate, also when this phone lost the connection', () => {
  expect(followRide(booking(), live({ seen: 4 }), NOW)).toMatchObject({ positionOld: true, approximate: true, positionAgeMinutes: 4, vehicle: { old: true } });
  const lost = live({ answered: 0, seen: 0 });
  expect(followRide(booking(), lost, NOW + 30_000)).toMatchObject({ positionOld: false, approximate: false });
  expect(followRide(booking(), lost, NOW + 3 * MINUTE)).toMatchObject({ positionOld: true, approximate: true });
});

it('shows no vehicle without a position, and the timetable as approximate', () => {
  expect(followRide(booking(), live({ seen: null }), NOW)).toMatchObject({ vehicle: null, approximate: true, phase: 'coming' });
  expect(followRide(booking(), undefined, NOW)).toMatchObject({ vehicle: null, approximate: true, stops: [], minutes: 10 });
});

it('says how late it is, not for a minute or two', () => {
  expect(followRide(booking(), live({ eta: 2 }), NOW).lateMinutes).toBe(0);
  expect(followRide(booking(), live({ eta: 7 }), NOW).lateMinutes).toBe(7);
});

it('knows when it should have come and nothing says where it is', () => {
  const view = followRide(booking({ pickup: -6 }), live({ eta: -16, seen: 9 }), NOW);
  expect(view).toMatchObject({ overdue: true, lateMinutes: 6 });
  // With a fresh position it is just late, never overdue.
  expect(followRide(booking({ pickup: -6 }), live({ eta: -9 }), NOW).overdue).toBe(false);
  expect(followRide(booking({ ride: 'PUBLISHED', pickup: -9, departure: -9 }), undefined, NOW)).toMatchObject({ phase: 'ahead', overdue: true });
});

it('waits at the stop until the time the server says', () => {
  const view = followRide(booking(), live({ gone: 2, here: 3 }), NOW);
  expect(view).toMatchObject({ phase: 'waiting', waitsUntil: at(2), stopsAway: null, approximate: false, vehicle: { afterSeq: 3, share: 0, old: false } });
});

it('says how long the driver waits, as staff have decided', () => {
  expect(followRide(booking(), { ...live(), waitMinutes: 7 }, NOW).graceMinutes).toBe(7);
  expect(followRide(booking(), undefined, NOW).graceMinutes).toBe(3);
});

it('does not take a departure without a check-in for being on board', () => {
  expect(followRide(booking(), live({ gone: 3 }), NOW).phase).toBe('left');
  const aboard = followRide(booking({ status: 'BOARDED' }), live({ gone: 3 }), NOW);
  expect(aboard).toMatchObject({ phase: 'aboard', at: at(20) });
  expect(aboard.stops.map((stop) => stop.seq)).toEqual([3, 4]);
});

it('waits for the booking when the ride is already over', () => {
  expect(followRide(booking({ status: 'BOARDED' }), { ...live(), status: 'COMPLETED', stops: [], position: undefined }, NOW)).toMatchObject({ phase: 'ending', vehicle: null });
});

it('asks often only while something can change', () => {
  expect(followable(booking({ ride: 'PUBLISHED', departure: 59 }), NOW)).toBe(true);
  expect(followable(booking({ ride: 'PUBLISHED', departure: 61 }), NOW)).toBe(false);
  expect(bookingPollMs(booking({ status: 'PENDING_DRIVER_APPROVAL' }), NOW)).toBeLessThanOrEqual(5_000);
  expect(bookingPollMs(booking({ status: 'BOARDED' }), NOW)).toBe(15_000);
  for (const status of ['COMPLETED', 'NO_SHOW', 'REJECTED', 'EXPIRED', 'CANCELLED'] as const) expect(bookingPollMs(booking({ status }), NOW)).toBe(false);
  expect(bookingPollMs(undefined, NOW)).toBe(false);
});

it('looks for the payment often, and for money that comes late until the ride has gone', () => {
  const unpaid = (pickup: number) => ({ ...booking({ status: 'EXPIRED', pickup }), paymentMethod: 'GATEWAY', paymentStatus: 'FAILED' }) as Booking;
  expect(bookingPollMs(booking({ status: 'HELD' }), NOW)).toBeLessThanOrEqual(5_000);
  expect(bookingPollMs(unpaid(10), NOW)).toBe(15_000);
  expect(bookingPollMs(unpaid(-1), NOW)).toBe(false);
  expect(bookingPollMs({ ...unpaid(10), refund: { amount: { amountMinor: 4500, currency: 'ETB' }, sent: false } }, NOW)).toBe(false);
});

it('shows at most five stops: from the last one behind on, and always the end', () => {
  const stops = (count: number, gone: number) =>
    Array.from({ length: count }, (_, i) => ({ seq: i + 1, ...(i < gone ? { arrivedAt: at(-5), departedAt: at(-4) } : {}), passed: i < gone })) as LiveStop[];
  const shown = (count: number, gone: number) => shownStops(stops(count, gone)).map((stop) => stop.seq);
  expect(shown(4, 2)).toEqual([1, 2, 3, 4]);
  expect(shown(9, 0)).toEqual([1, 2, 3, 4, 9]);
  expect(shown(9, 4)).toEqual([4, 5, 6, 7, 9]);
  expect(shown(9, 8)).toEqual([5, 6, 7, 8, 9]);
});

it('measures the way to the pickup stop in time, and says nothing when that means nothing', () => {
  const coming = { phase: 'coming', at: at(10), overdue: false } as const;
  expect(approach(coming, at(-10), NOW)).toBeCloseTo(0.5);
  expect(approach(coming, at(0), NOW)).toBeCloseTo(0.04);
  expect(approach(coming, at(-10), NOW + 60 * MINUTE)).toBe(1);
  expect(approach(coming, null, NOW)).toBeNull();
  expect(approach({ ...coming, overdue: true }, at(-10), NOW)).toBeNull();
  expect(approach({ ...coming, phase: 'ahead' }, at(-10), NOW)).toBeNull();
});

it('counts to the block, not to the stop, for somebody collected there', () => {
  // Four minutes before the stop, which is planned in ten.
  const mine = { ...booking({ pickup: 6 }), blockPickup: { label: 'Blk 14', location: { lat: 9, lng: 38 } } };
  expect(followRide(mine, live(), NOW)).toMatchObject({ phase: 'coming', minutes: 6, earlierMs: 4 * MINUTE, lateMinutes: 0 });
  expect(followRide(mine, live({ eta: 7 }), NOW)).toMatchObject({ minutes: 13, lateMinutes: 7 });
  // Without an answer the time booked is already the one at the block.
  expect(followRide(mine, undefined, NOW)).toMatchObject({ minutes: 6, earlierMs: 0 });
  // At the stop and on board nothing is moved.
  expect(followRide(mine, live({ gone: 2, here: 3 }), NOW)).toMatchObject({ phase: 'waiting', at: at(-1) });
  expect(followRide({ ...mine, status: 'BOARDED', dropoff: { ...mine.dropoff, at: at(20) } }, live({ gone: 3 }), NOW).at).toBe(at(20));
});
