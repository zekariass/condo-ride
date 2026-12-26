import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { pillsOf } from '../pills';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const farePerSeat = { amountMinor: 4500, currency: 'ETB' };
const labels = (reasons: string[], tradeOffs?: string[], more = {}) => pillsOf({ reasons, tradeOffs, farePerSeat, ...more }, en, 'en').map(({ label }) => label);

it('says what speaks for a ride and leaves out what every result has', () => {
  expect(labels(['BEST_MATCH', 'PICKUP_IN_WINDOW', 'WALK_240M', 'CHEAPEST'])).toEqual(['Best match', 'Lowest fare']);
});

it.each([
  ['LEAVES_12_MIN_LATER', 'Leaves 12 min later'],
  ['LEAVES_5_MIN_EARLIER', 'Leaves 5 min earlier'],
  ['ARRIVES_20_MIN_EARLIER', 'Arrives 20 min earlier'],
  // As at the stop on the card: 80 metres a minute, rounded up.
  ['WALK_450M', '6 min walk'],
  ['COSTS_500_MORE', 'ETB 5 more'],
  ['COSTS_1250_MORE', 'ETB 12.50 more'],
  ['ONLY_WITH_2_RIDERS', 'Leaves only with 2 riders'],
])('%s is "%s"', (code, text) => {
  expect(pillsOf({ reasons: [], tradeOffs: [code], farePerSeat }, en, 'en')).toEqual([{ label: text, tone: 'amber' }]);
});

it('ignores codes of a later version', () => {
  expect(labels(['VERY_NICE', ''], ['LEAVES_X_MIN_LATER', 'WALK_5_MORE', 'COSTS_5M', 'LEAVES_5_MIN_LATER_2'])).toEqual([]);
});

it('does not repeat what the card says already', () => {
  expect(labels([], ['NEEDS_DRIVER_APPROVAL', 'ONLY_WITH_2_RIDERS'], { enRoute: {}, conditionalDeparture: {} })).toEqual([]);
});

it('shows three at most, and never hides a difference behind praise', () => {
  const reasons = ['BEST_MATCH', 'CHEAPEST', 'RELIABLE_DRIVER', 'FILLS_MINIMUM'];
  const tradeOffs = ['LEAVES_12_MIN_LATER', 'WALK_450M', 'COSTS_500_MORE'];
  expect(labels(reasons)).toHaveLength(3);
  expect(labels([], tradeOffs)).toHaveLength(3);
  expect(labels(reasons, tradeOffs)).toEqual(['Best match', 'Leaves 12 min later', '6 min walk']);
  expect(labels(reasons, tradeOffs.slice(0, 1))).toEqual(['Best match', 'Lowest fare', 'Leaves 12 min later']);
});

it('has Browse results without trade-offs', () => expect(labels(['CHEAPEST'])).toEqual(['Lowest fare']));

it('speaks Amharic', () => {
  expect(pillsOf({ reasons: [], tradeOffs: ['COSTS_500_MORE'], farePerSeat }, am, 'am')[0].label).toBe('በ5 ብር ይበልጣል');
});

it('counts the pill about a condition, which the card has itself', () => {
  expect(labels(['BEST_MATCH', 'CHEAPEST'], ['WALK_450M', 'COSTS_500_MORE'], { conditionalDeparture: {} })).toEqual(['Best match', '6 min walk']);
});

it('compares times only with a time that was asked for', () => {
  const ride = { reasons: ['CHEAPEST'], tradeOffs: ['LEAVES_103_MIN_LATER', 'WALK_450M'], farePerSeat };
  expect(pillsOf(ride, en, 'en', true).map(({ label }) => label)).toEqual(['Lowest fare', '6 min walk']);
});
