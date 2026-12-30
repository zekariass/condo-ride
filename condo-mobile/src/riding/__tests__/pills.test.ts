import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { pillOf } from '../pills';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const farePerSeat = { amountMinor: 4500, currency: 'ETB' };
const label = (reasons: string[], tradeOffs?: string[], more = {}) => pillOf({ reasons, tradeOffs, farePerSeat, ...more }, en, 'en')?.label;

it('says what speaks for a ride and leaves out what every result has', () => {
  expect(label(['PICKUP_IN_WINDOW', 'WALK_240M', 'CHEAPEST'])).toBe('Lowest fare');
});

it.each([
  ['LEAVES_12_MIN_LATER', 'Leaves 12 min later'],
  ['LEAVES_5_MIN_EARLIER', 'Leaves 5 min earlier'],
  ['ARRIVES_20_MIN_EARLIER', 'Arrives 20 min earlier'],
  ['COSTS_500_MORE', 'ETB 5 more'],
  ['COSTS_1250_MORE', 'ETB 12.50 more'],
  ['ONLY_WITH_2_RIDERS', 'Leaves only with 2 riders'],
])('%s is "%s"', (code, text) => {
  expect(pillOf({ reasons: [], tradeOffs: [code], farePerSeat }, en, 'en')).toEqual({ label: text, tone: 'amber' });
});

it('ignores codes of a later version', () => {
  expect(label(['VERY_NICE', ''], ['LEAVES_X_MIN_LATER', 'WALK_5_MORE', 'COSTS_5M', 'LEAVES_5_MIN_LATER_2'])).toBeUndefined();
});

it('does not repeat what the card says already', () => {
  expect(label([], ['NEEDS_DRIVER_APPROVAL', 'WALK_450M', 'ONLY_WITH_2_RIDERS'], { enRoute: {}, conditionalDeparture: {} })).toBeUndefined();
});

it('shows one, and never hides a difference behind praise', () => {
  const reasons = ['BEST_MATCH', 'CHEAPEST', 'RELIABLE_DRIVER', 'FILLS_MINIMUM'];
  const tradeOffs = ['LEAVES_12_MIN_LATER', 'WALK_450M', 'COSTS_500_MORE'];
  expect(label(reasons)).toBe('Best match');
  expect(label([], tradeOffs)).toBe('Leaves 12 min later');
  expect(label(reasons, tradeOffs)).toBe('Leaves 12 min later');
  expect(label(reasons, ['WALK_450M'])).toBe('Best match');
});

it('has Browse results without trade-offs', () => expect(label(['CHEAPEST'])).toBe('Lowest fare'));

it('speaks Amharic', () => {
  expect(pillOf({ reasons: [], tradeOffs: ['COSTS_500_MORE'], farePerSeat }, am, 'am')?.label).toBe('በ5 ብር ይበልጣል');
});

it('compares times only with a time that was asked for', () => {
  const ride = { reasons: ['CHEAPEST'], tradeOffs: ['LEAVES_103_MIN_LATER', 'COSTS_500_MORE'], farePerSeat };
  expect(pillOf(ride, en, 'en', true)?.label).toBe('ETB 5 more');
  expect(pillOf({ ...ride, tradeOffs: ['LEAVES_103_MIN_LATER'] }, en, 'en', true)?.label).toBe('Lowest fare');
});
