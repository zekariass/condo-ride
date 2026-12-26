import type { CashEligibility, TransactionType } from '@/api/earnings-types';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { limitsOf, standingOf } from '../standing';
import { transactionAmount, transactionName } from '../texts';

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const at = (rides: number, amount: number, extra: Partial<CashEligibility> = {}): CashEligibility => ({
  eligible: true,
  warning: false,
  unsettledRides: rides,
  maxRides: 10,
  outstanding: etb(amount),
  maxOutstanding: etb(100_000),
  warningAtPercent: 80,
  ...extra,
});

it("follows the server's decision", () => {
  expect(standingOf(at(3, 20_000))).toBe('fine');
  expect(standingOf(at(8, 60_000, { warning: true }))).toBe('near');
  expect(standingOf(at(9, 104_000, { eligible: false, warning: true, reason: 'MAX_AMOUNT' }))).toBe('paused');
});

it('mentions an override only where it makes a difference', () => {
  const overrideUntil = '2026-12-27T15:00:00Z';
  expect(standingOf(at(9, 104_000, { warning: true, overrideUntil }))).toBe('allowed');
  expect(standingOf(at(10, 1_000, { overrideUntil }))).toBe('allowed');
  expect(standingOf(at(1, 1_000, { overrideUntil }))).toBe('fine');
  expect(standingOf(at(10, 1_000, { eligible: false, overrideUntil }))).toBe('paused');
});

it('colours each limit by itself, exactly from the percentage and from the limit', () => {
  const levels = (rides: number, amount: number) => limitsOf(at(rides, amount)).map(({ level }) => level);
  expect(levels(7, 79_999)).toEqual(['fine', 'fine']);
  expect(levels(8, 80_000)).toEqual(['near', 'near']);
  expect(levels(9, 99_999)).toEqual(['near', 'near']);
  expect(levels(9, 104_000)).toEqual(['near', 'full']);
  expect(levels(10, 100_000)).toEqual(['full', 'full']);
  expect(limitsOf(at(12, 25_000)).map(({ share }) => share)).toEqual([1, 0.25]);
});

it('gives each change its sign for the commission owed', () => {
  const shown = (type: TransactionType) => transactionAmount({ type, amount: etb(12_450) }, 'en');
  expect(shown('COMMISSION')).toBe('+ETB 124.50');
  for (const type of ['PAYMENT', 'FROM_PREPAID', 'CORRECTION', 'WRITE_OFF', 'FROM_EARNINGS'] as const) expect(shown(type)).toBe('−ETB 124.50');
  for (const type of ['TO_PREPAID', 'REWARD', 'REWARD_TAKEN_BACK'] as const) expect(shown(type)).toBe('ETB 124.50');
  expect(transactionAmount({ type: 'PAYMENT', amount: etb(60_000) }, 'am')).toBe('−600 ብር');
});

it('names the route, and a type it does not know', () => {
  expect(transactionName({ type: 'COMMISSION', routeCode: 'R-12' }, en)).toBe('Commission · R-12');
  expect(transactionName({ type: 'PAYMENT' }, am)).toBe('የእርስዎ ክፍያ');
  expect(transactionName({ type: 'NEW' as TransactionType }, en)).toBe('Other');
});
