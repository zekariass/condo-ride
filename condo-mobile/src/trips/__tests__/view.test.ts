import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DriverRide, Schedule } from '@/api/ride-types';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { cancelReasonText, dayText, daysText, nextTripText, refusalOf, skipReasonText, timeText } from '../texts';
import { bookedAfter, canCancel, conflictingRide, groupByDay, listedSchedules, tripsAhead, weekdayRanges } from '../view';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const EN: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const AM: DisplayPrefs = { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' };
const NOW = new Date('2026-12-25T05:00:00Z');
const ride = (id: string, departureAt: string, arrivalAt = departureAt, extra: Partial<DriverRide> = {}) =>
  ({ id, status: 'PUBLISHED', departureAt, arrivalAt, ...extra }) as DriverRide;

it('lists only trips still to drive, soonest first', () => {
  const rides = [
    ride('late', '2026-12-27T04:30:00Z'),
    ride('gone', '2026-12-25T04:30:00Z', undefined, { status: 'CANCELLED' }),
    ride('soon', '2026-12-25T06:30:00Z'),
  ];
  expect(tripsAhead(rides).map((r) => r.id)).toEqual(['soon', 'late']);
});

it('groups by the day in Addis Ababa, not in UTC', () => {
  const groups = groupByDay([ride('a', '2026-12-25T20:30:00Z'), ride('b', '2026-12-25T21:30:00Z')]);
  expect(groups.map((g) => g.day)).toEqual(['2026-12-25', '2026-12-26']);
});

it('finds the trip a departure runs into, with the 15 minutes between trips', () => {
  const other = ride('other', '2026-12-26T04:00:00Z', '2026-12-26T05:00:00Z');
  expect(conflictingRide([other], '2026-12-26T05:14:00Z', '2026-12-26T06:00:00Z')).toBe(other);
  expect(conflictingRide([other], '2026-12-26T05:15:00Z', '2026-12-26T06:00:00Z')).toBeUndefined();
  expect(conflictingRide([other], '2026-12-26T03:00:00Z', '2026-12-26T03:45:00Z')).toBeUndefined();
});

it('reads the seats of the section after a stop', () => {
  const trip = ride('t', '2026-12-26T04:00:00Z', undefined, {
    stops: [{ seq: 1, placeId: 'a' }, { seq: 2, placeId: 'b' }],
    segments: [{ seq: 1, startSeq: 1, endSeq: 2, capacitySeats: 4, seatsReserved: 3 }],
  } as Partial<DriverRide>);
  expect(bookedAfter(trip, 1)).toEqual({ seats: 3, to: 'b' });
  expect(bookedAfter(trip, 2)).toBeUndefined();
});

it('allows cancelling only before the start', () => {
  expect((['PUBLISHED', 'READY_TO_DEPART', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'] as const).map((status) => canCancel({ status }))).toEqual([true, true, false, false, false]);
});

it('puts running schedules first and leaves out ended ones', () => {
  const all = (['PAUSED', 'ENDED', 'ACTIVE'] as const).map((status) => ({ status }) as Schedule);
  expect(listedSchedules(all).map((s) => s.status)).toEqual(['ACTIVE', 'PAUSED']);
});

describe('words', () => {
  it('shortens weekdays', () => {
    expect(weekdayRanges([7, 1, 2, 3])).toEqual([[1, 3], [7, 7]]);
    expect(daysText([1, 2, 3, 4, 5], en, 'en')).toBe('Mon–Fri');
    expect(daysText([6, 7], en, 'en')).toBe('Sat, Sun');
    expect(daysText([1, 2, 3, 4, 5, 6, 7], en, 'en')).toBe('Every day');
    expect(daysText([1, 2, 3, 4, 5], am, 'am')).toBe('ሰኞ–ዓርብ');
  });

  it('writes wall-clock times on the chosen clock', () => {
    expect(timeText('07:30', EN)).toBe('07:30');
    expect(timeText('07:30', AM)).toBe('ጠዋት 1:30');
    expect(timeText('17:45', { ...AM, language: 'en' })).toBe('11:45 afternoon');
  });

  it('names today and tomorrow by the calendar of Addis Ababa', () => {
    const lateEvening = new Date('2026-12-25T21:30:00Z');
    expect(dayText('2026-12-26', lateEvening, en, EN)).toBe('Today');
    expect(dayText('2026-12-26', NOW, en, EN)).toBe('Tomorrow');
    expect(dayText('2026-12-28', NOW, en, EN)).toBe('Mon 28 Dec');
    expect(dayText('2026-12-28', NOW, am, AM)).toBe('ሰኞ ታኅሣሥ 19');
    expect(dayText('2027-01-04', NOW, en, EN)).toBe('Mon 4 Jan');
    // So far away that the year has to be said.
    expect(dayText('2027-09-06', NOW, en, EN)).toBe('Mon 6 Sep 2027');
  });

  it('counts down only in the last hour', () => {
    expect(nextTripText(ride('a', '2026-12-25T05:25:00Z'), NOW, en, EN)).toBe('Next trip · starts in 25 min');
    expect(nextTripText(ride('a', '2026-12-25T07:00:00Z'), NOW, en, EN)).toBe('Next trip · Today');
    expect(nextTripText(ride('a', '2026-12-25T04:59:00Z'), NOW, en, EN)).toBe('Next trip · it is time to leave');
  });

  it('never shows a system code to the driver', () => {
    expect(cancelReasonText('PLANS_CHANGED', en)).toBe('My plans changed');
    expect(cancelReasonText('DRIVER_SUSPENDED', en)).toBe('Cancelled by Condo Ride');
    expect(cancelReasonText('Road closed by the city', en)).toBe('Road closed by the city');
    expect(skipReasonText('SOMETHING_NEW', en)).toBe(en.trips.skipOther);
  });
});

describe('refusals', () => {
  const error = (code: string, detail?: string) => new ApiError({ status: 409, code, detail });

  it('says the outcome is unknown only when the request itself got no answer', () => {
    const lost = new ApiError({ status: 0, code: NETWORK_ERROR });
    expect(refusalOf(lost, true, null, en).title).toBe(en.trips.unknownTitle);
    expect(refusalOf(lost, false, null, en).title).toBe(en.trips.offlineTitle);
  });

  it('points to the trip in the way, else uses the text of the server', () => {
    expect(refusalOf(error('JOURNEY_CONFLICT', 'server text'), false, 'Mon 07:00', en)).toMatchObject({ help: 'conflict', body: expect.stringContaining('Mon 07:00') });
    expect(refusalOf(error('JOURNEY_CONFLICT', 'server text'), false, null, en)).toMatchObject({ body: 'server text', help: undefined });
    expect(refusalOf(error('DRIVER_NOT_ELIGIBLE'), false, null, en)).toMatchObject({ help: 'documents', body: en.trips.eligibleBody });
  });
});
