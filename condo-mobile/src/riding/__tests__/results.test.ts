import type { RideResult } from '@/api/booking-types';
import type { Route } from '@/api/ride-types';
import { am } from '@/i18n/am';
import { en, type Messages } from '@/i18n/en';

import { wayOf } from '../results-map';
import { newSearch, windowOf } from '../search';
import { walkLine, windowLine } from '../texts';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const NOW = new Date('2026-12-30T03:00:00Z');
const PREFS = { language: 'en', clock: 'international', calendar: 'gregorian' } as const;

describe('the line about walking and waiting', () => {
  const line = (to?: number, after?: number, waitMinutes = 3, m: Messages = en) => walkLine({ pickup: { walkMeters: to }, dropoff: { walkMeters: after }, waitMinutes } as RideResult, m);
  it('says both walks and how long the driver waits', () => {
    expect(line(240, 380)).toBe('3 min walk to pickup · driver waits 3 min · 5 min walk at the end');
    expect(line(240)).toBe('3 min walk to pickup · driver waits 3 min');
    expect(line(240, undefined, 0)).toBe('3 min walk to pickup');
    expect(line(240, undefined, 3, am)).not.toContain('{');
  });
  it('leaves out a few steps', () => {
    expect(line(20, 30)).toBe('Driver waits 3 min at the stop');
    expect(line(undefined, undefined, 0)).toBeUndefined();
  });
});

describe('the time that was looked at', () => {
  const line = (change: object) => {
    const search = { ...newSearch(NOW), ...change };
    return windowLine(search, windowOf(search, NOW) ?? undefined, NOW, en, PREFS);
  };
  it('is a window when a time was asked for', () => {
    expect(line({ time: '07:30', semantics: 'AROUND' })).toBe('06:30–08:30 · nearest pickup stop');
    expect(line({ time: '09:00', semantics: 'ARRIVE_BY' })).toBe('Arriving 06:00–09:00 · nearest pickup stop');
  });
  it('is the day otherwise', () => {
    expect(line({})).toBe('Today · Any time');
    expect(line({ days: 3 })).toBe('Today · and the next 2 days');
  });
});

describe('the way on the map', () => {
  const stop = (placeId: string, lat: number, lng: number) => ({ placeId, seq: 0, place: { nameEn: placeId, nameAm: placeId, location: { lat, lng } } });
  const route = (id: string, stops: ReturnType<typeof stop>[], status = 'ACTIVE') =>
    ({ id, status, locations: stops, geometry: { type: 'LineString', coordinates: stops.map(({ place }) => [place.location.lng, place.location.lat]) } }) as unknown as Route;
  const [a, b, c, d] = [stop('a', 9, 38.7), stop('b', 9.01, 38.72), stop('c', 9.02, 38.74), stop('d', 9.03, 38.8)];
  const search = { from: { id: 'a', nameEn: 'a', nameAm: 'a' }, to: { id: 'c', nameEn: 'c', nameAm: 'c' } };
  const end = ({ placeId, place }: ReturnType<typeof stop>) => ({ placeId, ...place });

  it('is that of the first ride, between its own stops', () => {
    const first = { route: { id: 'one' }, pickup: end(b), dropoff: end(d) } as unknown as RideResult;
    const way = wayOf([route('two', [a, c]), route('one', [a, b, c, d])], search, first);
    expect(way).toMatchObject({ routeId: 'one', from: { placeId: 'b' }, to: { placeId: 'd' } });
    expect(way?.between.map(({ placeId }) => placeId)).toEqual(['c']);
    expect(way?.line).toHaveLength(3);
  });
  it('is a route that goes there when there is no ride', () => {
    expect(wayOf([route('back', [c, b, a]), route('closed', [a, c], 'DRAFT'), route('one', [a, b, c, d])], search)?.routeId).toBe('one');
  });
  it('is straight when no route goes there, and nothing for places it does not know', () => {
    expect(wayOf([route('back', [c, b, a])], search)).toMatchObject({ routeId: null, between: [], line: [[38.7, 9], [38.74, 9.02]] });
    expect(wayOf([route('one', [a, b])], search)).toBeNull();
    // The ride's own route is not among those that were read.
    const first = { route: { id: 'new' }, pickup: end(a), dropoff: end(c) } as unknown as RideResult;
    expect(wayOf([], search, first)?.line).toHaveLength(2);
    expect(wayOf([], { from: null, to: null })).toBeNull();
  });
});
