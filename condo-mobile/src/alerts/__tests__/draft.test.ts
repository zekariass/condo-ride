import type { SavedRoute } from '@/api/alert-types';
import { criteriaOf, newSearch, widened, type RideSearch } from '@/riding/search';

import { daysOf, maskOf, nextDayOf } from '../days';
import { alertProblem, bodyOf, draftFromAlert, draftFromSearch, newDraft, sameAlert, searchFromAlert, withStart } from '../draft';

// Friday 09:00 in Addis Ababa.
const now = new Date('2026-12-25T06:00:00Z');
const place = (id: string) => ({ id, nameEn: id, nameAm: id });
const search: RideSearch = { ...newSearch(now), from: place('a'), to: place('b'), seats: 2, walkMeters: 1000, time: '07:00' };
const saved: SavedRoute = {
  id: 'x',
  origin: { placeId: 'a', nameEn: 'a', nameAm: 'a' },
  destination: { placeId: 'b', nameEn: 'b', nameAm: 'b' },
  daysOfWeek: 31,
  windowStart: '07:00',
  windowEnd: '08:30',
  seats: 2,
  maxWalkMeters: 1000,
  alertsEnabled: true,
  createdAt: '2026-12-25T06:00:00Z',
  version: 0,
};

describe('weekdays', () => {
  it.each([
    [1, [1]],
    [31, [1, 2, 3, 4, 5]],
    [96, [6, 7]],
    [127, [1, 2, 3, 4, 5, 6, 7]],
  ])('%i is %j and back', (mask, days) => {
    expect(daysOf(mask)).toEqual(days);
    expect(maskOf(days)).toBe(mask);
  });
});

describe('the next day of an alert', () => {
  it('is today until its window is over, by the clock in Addis Ababa', () => {
    expect(nextDayOf(31, '09:30', now)).toBe('2026-12-25');
    expect(nextDayOf(31, '09:00', now)).toBe('2026-12-28');
  });
  it('is the same weekday next week when it is the only one', () => {
    expect(nextDayOf(16, '08:00', now)).toBe('2027-01-01');
  });
  it('does not exist without days', () => expect(nextDayOf(0, '08:00', now)).toBeNull());
});

describe('an alert from a search', () => {
  it('has everything the search knows', () => {
    expect(draftFromSearch(search)).toEqual({ from: place('a'), to: place('b'), days: [1, 2, 3, 4, 5], start: '07:00', end: '08:30', seats: 2, walkMeters: 1000 });
    expect(bodyOf(draftFromSearch(search))).not.toBeNull();
  });

  it.each([
    ['AROUND', '07:30', '06:30', '08:30'],
    ['ARRIVE_BY', '09:00', '07:00', '08:30'],
    ['LEAVE_AFTER', '23:30', '23:25', '23:55'],
    ['ARRIVE_BY', '00:15', '00:00', '00:30'],
  ] as const)('%s %s looks for pickups from %s to %s, within the day', (semantics, time, start, end) => {
    expect(draftFromSearch({ ...search, semantics, time })).toMatchObject({ start, end });
  });

  it('for any time covers the hours in which rides run', () => {
    expect(draftFromSearch({ ...search, time: null })).toMatchObject({ start: '05:00', end: '22:00' });
  });

  it('for the weekend is for the days searched', () => {
    expect(draftFromSearch({ ...search, date: '2026-12-26' }).days).toEqual([6]);
    expect(draftFromSearch({ ...search, time: null, days: 3 }).days).toEqual([5, 6, 7]);
    expect(draftFromSearch({ ...search, time: null, days: 7 }).days).toEqual([1, 2, 3, 4, 5, 6, 7]);
  });
});

it('says what is missing', () => {
  const draft = draftFromSearch(search);
  expect(alertProblem(newDraft())).toBe('places');
  expect(alertProblem({ ...draft, to: place('a') })).toBe('same');
  expect(alertProblem({ ...draft, days: [] })).toBe('days');
  expect(alertProblem({ ...draft, end: '07:00' })).toBe('window');
  expect(bodyOf({ ...draft, end: '06:00' })).toBeNull();
});

it('keeps the length of the window when the start moves, within the day', () => {
  const draft = draftFromSearch(search);
  expect(withStart(draft, '17:00')).toMatchObject({ start: '17:00', end: '18:30' });
  expect(withStart(draft, '23:00')).toMatchObject({ start: '23:00', end: '23:55' });
  expect(withStart({ ...draft, end: '06:00' }, '05:00')).toMatchObject({ start: '05:00', end: '06:00' });
});

it('goes from a saved alert to the form and back unchanged, also with seconds in the times', () => {
  const body = bodyOf(draftFromAlert({ ...saved, windowStart: '07:00:00', windowEnd: '08:30:00' }));
  expect(body).toEqual({ originPlaceId: 'a', destinationPlaceId: 'b', daysOfWeek: 31, windowStart: '07:00', windowEnd: '08:30', seats: 2, maxWalkMeters: 1000 });
  expect(sameAlert(saved, body!)).toBe(true);
  expect(sameAlert({ ...saved, seats: 1 }, body!)).toBe(true);
  expect(sameAlert({ ...saved, daysOfWeek: 1 }, body!)).toBe(false);
});

describe('the rides of an alert on a day', () => {
  const found = searchFromAlert(saved, '2026-12-28');
  it('are searched for in exactly its window', () => {
    // 07:00 and 08:30 in Addis Ababa.
    expect(criteriaOf(found, now)).toMatchObject({
      window: { start: '2026-12-28T04:00:00.000Z', end: '2026-12-28T05:30:00.000Z', semantics: 'LEAVE_AFTER' },
      seats: 2,
      maxWalkMeters: 1000,
    });
  });
  it('can be looked for more widely', () => {
    expect(criteriaOf(widened(found, 'WIDEN_WINDOW')!, now)?.window).toMatchObject({ start: '2026-12-27T21:00:00.000Z', end: '2026-12-28T21:00:00.000Z' });
    expect(widened(found, 'CREATE_ROUTE_ALERT')).toBeNull();
  });
  it('make the same alert again', () => {
    expect(draftFromSearch(found)).toMatchObject({ start: '07:00', end: '08:30' });
  });
});
