import { fromParam, toParam } from '../params';
import { criteriaOf, newSearch, problemOf, widened, windowOf, withRecent, type RideSearch } from '../search';

// Friday 09:00 in Addis Ababa.
const now = new Date('2026-12-25T06:00:00Z');
const place = (id: string) => ({ id, nameEn: id, nameAm: id });
const base: RideSearch = { ...newSearch(now), from: place('a'), to: place('b') };

it('starts with today, any time, one seat', () => {
  expect(newSearch(now)).toMatchObject({ date: '2026-12-25', time: null, seats: 1, days: 1, walkMeters: 500 });
});

describe('the time window', () => {
  it('begins now, not this morning', () => {
    expect(windowOf(base, now)).toEqual({ start: '2026-12-25T06:00:00.000Z', end: '2026-12-25T21:00:00.000Z', semantics: 'LEAVE_AFTER' });
  });

  it.each([
    ['LEAVE_AFTER', '2026-12-26T04:30:00.000Z', '2026-12-26T07:30:00.000Z'],
    ['ARRIVE_BY', '2026-12-26T01:30:00.000Z', '2026-12-26T04:30:00.000Z'],
    ['AROUND', '2026-12-26T03:30:00.000Z', '2026-12-26T05:30:00.000Z'],
  ] as const)('is as chosen for %s 07:30', (semantics, start, end) => {
    expect(windowOf({ ...base, date: '2026-12-26', time: '07:30', semantics }, now)).toEqual({ start, end, semantics });
  });

  it('that has passed is a problem', () => {
    const early = { ...base, time: '05:00' };
    expect(windowOf(early, now)).toBeNull();
    expect(problemOf(early, now)).toBe('past');
    expect(criteriaOf(early, now)).toBeNull();
  });
});

it('needs two different places', () => {
  expect(problemOf({ ...base, to: null }, now)).toBe('places');
  expect(problemOf({ ...base, to: place('a') }, now)).toBe('same');
  expect(problemOf(base, now)).toBeNull();
});

it('widens step by step and stops at what the server allows', () => {
  const timed = { ...base, time: '10:00' };
  const day = widened(timed, 'WIDEN_WINDOW')!;
  expect(day).toMatchObject({ time: null, days: 1 });
  const three = widened(day, 'WIDEN_WINDOW')!;
  expect(three.days).toBe(3);
  const seven = widened(three, 'WIDEN_WINDOW')!;
  expect(seven.days).toBe(7);
  expect(widened(seven, 'WIDEN_WINDOW')).toBeNull();
  const window = windowOf({ ...seven, date: '2026-12-26' }, now)!;
  expect(Date.parse(window.end) - Date.parse(window.start)).toBe(7 * 86_400_000);

  expect(widened(base, 'INCREASE_WALK')!.walkMeters).toBe(1000);
  expect(widened({ ...base, walkMeters: 2000 }, 'INCREASE_WALK')).toBeNull();
});

it('keeps three recent trips, newest first and each once', () => {
  let recents = withRecent([], place('a'), place('b'));
  recents = withRecent(recents, place('b'), place('a'));
  recents = withRecent(recents, place('a'), place('b'));
  expect(recents.map(({ from }) => from.id)).toEqual(['a', 'b']);
  recents = withRecent(withRecent(recents, place('c'), place('d')), place('d'), place('c'));
  expect(recents).toHaveLength(3);
});

it('travels in a link, and a broken or old one falls back', () => {
  expect(fromParam(toParam(base), now)).toEqual(base);
  expect(fromParam('{', now)).toEqual(newSearch(now));
  expect(fromParam(toParam({ ...base, date: '2026-12-01' }), now).date).toBe('2026-12-25');
});
