import type { RideDetails } from '@/api/booking-types';

import { atBlock, blockFor, blockOf, blockParams, sameBlock, tooFar } from '../block';

const STOP = { lat: 9.0227, lng: 38.8745 };
const offer: NonNullable<RideDetails['blockPickup']> = { surcharge: { amountMinor: 1000, currency: 'ETB' }, maxDistanceMetres: 500, minutesBefore: 4 };
/** Metres north of the stop. */
const north = (metres: number) => ({ lat: STOP.lat + metres / 111_320, lng: STOP.lng });
const block = { label: 'Site 2, Blk 14', location: north(300) };

it('says no a little before the server does', () => {
  expect(tooFar(north(490), STOP, offer)).toBe(false);
  expect(tooFar(north(499), STOP, offer)).toBe(true);
  expect(tooFar(north(620), STOP, offer)).toBe(true);
});

it('keeps the block only while the ride offers it and the stop is near enough', () => {
  expect(blockFor(block, STOP, offer)).toBe(block);
  expect(blockFor(block, STOP, null)).toBeNull();
  expect(blockFor(block, STOP, undefined)).toBeNull();
  expect(blockFor(block, north(-400), offer)).toBeNull();
  expect(blockFor(null, STOP, offer)).toBeNull();
});

it('is there before the stop', () => {
  expect(atBlock('2026-12-31T04:30:00Z', offer)).toBe('2026-12-31T04:26:00.000Z');
});

it('reaches the next screen unchanged, or not at all', () => {
  expect(blockOf(blockParams(block))).toEqual(block);
  expect(blockParams(null)).toEqual({});
  expect(blockOf({})).toBeNull();
  expect(blockOf({ block: 'Blk 14', blockLat: 'x', blockLng: '38' })).toBeNull();
  expect(blockOf({ block: 'Blk 14' })).toBeNull();
});

it('tells two pickups apart', () => {
  expect(sameBlock(undefined, null)).toBe(true);
  expect(sameBlock(block, null)).toBe(false);
  expect(sameBlock(block, { ...block })).toBe(true);
  expect(sameBlock(block, { ...block, label: 'Blk 15' })).toBe(false);
  expect(sameBlock(block, { ...block, location: north(301) })).toBe(false);
});
