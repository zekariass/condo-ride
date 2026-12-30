import type { Route } from '@/api/ride-types';

import { halfHours, matching, nearestStop, running } from '../matching';

const stop = (seq: number, name: string, extra: { pickup?: boolean; dropoff?: boolean } = {}) => ({
  seq, placeId: name, offsetM: seq * 1000, typicalOffsetS: (seq - 1) * 600, pickupAllowed: extra.pickup ?? true, dropoffAllowed: extra.dropoff ?? true,
  place: { nameEn: name, nameAm: name, location: { lat: 9, lng: 38.8 + seq / 100 } },
});
const route = (id: string, names: string[], status = 'ACTIVE') =>
  ({ id, code: id, status, locations: names.map((name, i) => stop(i + 1, name, { pickup: i < names.length - 1, dropoff: i > 0 })) }) as unknown as Route;
const place = (id: string) => ({ id, nameEn: id, nameAm: id });

const there = route('there', ['ayat', 'cmc', 'megenagna', 'meskel']);
const back = route('back', ['meskel', 'megenagna', 'cmc', 'ayat']);

it('finds the routes that go this way, not those that come back', () => {
  expect(matching([there, back], place('cmc'), place('meskel'))).toMatchObject([{ route: { id: 'there' }, minutes: 20, stops: 3 }]);
  expect(matching([there, back], place('meskel'), place('cmc'))).toMatchObject([{ route: { id: 'back' } }]);
  expect(matching([there, back], place('cmc'), place('elsewhere'))).toEqual([]);
});

it('takes the end of the route for the place not chosen yet', () => {
  expect(matching([there, back], place('cmc'), null).map(({ from, to }) => [from.id, to.id])).toEqual([['cmc', 'meskel'], ['cmc', 'ayat']]);
  expect(matching([there, back], null, place('megenagna')).map(({ from, to }) => [from.id, to.id])).toEqual([['ayat', 'megenagna'], ['meskel', 'megenagna']]);
  // Nobody gets on where the route ends.
  expect(matching([there], place('meskel'), null)).toEqual([]);
});

it('offers only routes in service', () => {
  expect(running([there, route('old', ['a', 'b'], 'RETIRED'), route('stub', ['a'])]).map(({ id }) => id)).toEqual(['there']);
  expect(running(undefined)).toEqual([]);
});

it('guesses the pickup only from somebody who is near a stop', () => {
  expect(nearestStop([there], { lat: 9.001, lng: 38.8195 })?.id).toBe('cmc');
  expect(nearestStop([there], { lat: 9.1, lng: 38.82 })).toBeNull();
  expect(nearestStop([there], null)).toBeNull();
});

it('lists the half hours that are still ahead', () => {
  expect(halfHours(null)).toHaveLength(37);
  expect(halfHours(null)[0]).toBe('05:00');
  expect(halfHours('21:44')).toEqual(['22:00', '22:30', '23:00']);
  expect(halfHours('07:00')[0]).toBe('07:30');
  expect(halfHours('02:10')[0]).toBe('05:00');
  expect(halfHours('23:10')).toEqual([]);
});
