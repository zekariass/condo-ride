import type { CreditEntry, RewardGoal } from '@/api/rewards';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { awardState, awardText, cleanCode, conditions, creditAmount, creditName, goalText, journeysLeft, lastDay, offerLimits, offerLine, offerText, pastDay } from '../texts';

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const prefs: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const ROUTE = { id: 'r', code: 'R-12', nameEn: 'Ayat → Bole', nameAm: 'አያት → ቦሌ' };

it('says what has to be reached, and by when it starts again', () => {
  const goal = (metric: RewardGoal['metric'], threshold: number, period: RewardGoal['period']) => goalText({ metric, threshold, period }, en);
  expect(goal('COMPLETED_RIDES', 20, 'WEEKLY')).toBe('20 completed trips this week');
  expect(goal('ON_TIME_RIDES', 1, 'MONTHLY')).toBe('1 trip that leaves on time this month');
  expect(goal('OCCUPIED_SEATS', 100, 'WHOLE')).toBe('100 riders');
  expect(goalText({ metric: 'COMPLETED_RIDES', threshold: 20, period: 'WEEKLY' }, am)).toBe('በዚህ ሳምንት 20 የተጠናቀቁ ጉዞዎች');
});

it('names only the limits there are', () => {
  const none = { minRiders: 1, peakOnly: false, routes: [], vehicleCategories: [] };
  expect(conditions(none, en)).toBe('');
  expect(conditions({ ...none, minRiders: 2, peakOnly: true, routes: [ROUTE] }, en)).toBe('with at least 2 riders · in peak hours · only on R-12');
});

it('shows rewards as money or journeys', () => {
  expect(offerText({ reward: { amount: etb(30_000) } }, en, 'en')).toBe('ETB 300');
  expect(offerText({ reward: { freeJourneys: 5 } }, en, 'en')).toBe('5 free journeys');
  expect(awardText({ freeJourneys: 1 }, en, 'en')).toBe('1 journey');
  expect(awardState({ status: 'PAID' }, en)).toBeNull();
  expect(awardState({ status: 'EXPIRED' }, en)).toBe('expired');
  expect(journeysLeft([{ left: 2 }, { left: 1 }])).toBe(3);
});

it('gives the last day something can be used', () => {
  // Midnight in Addis Ababa ends the day before.
  expect(lastDay('2027-01-25T21:00:00Z')).toBe('2027-01-25');
  expect(lastDay('2027-01-25T21:00:01Z')).toBe('2027-01-26');
});

it('names days that have been', () => {
  const now = new Date('2026-12-26T09:00:00Z');
  expect(pastDay('2026-12-25T21:00:00Z', now, en, prefs)).toBe('Today');
  expect(pastDay('2026-12-25T20:59:00Z', now, en, prefs)).toBe('Yesterday');
  expect(pastDay('2026-12-20T09:00:00Z', now, en, prefs)).toBe('20 Dec 2026');
});

it('gives every entry its sign, and a name to one it does not know', () => {
  const shown = (type: CreditEntry['type']) => creditAmount({ type, amount: etb(500) }, 'en');
  for (const type of ['CASHBACK', 'INVITED_SOMEBODY', 'WAS_INVITED'] as const) expect(shown(type)).toEqual({ text: '+ETB 5', more: true });
  for (const type of ['USED', 'EXPIRED', 'TAKEN_BACK'] as const) expect(shown(type)).toEqual({ text: '−ETB 5', more: false });
  expect(creditName('NEW' as CreditEntry['type'], en)).toBe('Other');
});

it('says what a ride gives back', () => {
  const offer = { id: 'o', nameEn: 'x', nameAm: 'x', peakOnly: false, routes: [] };
  expect(offerLine({ ...offer, percent: 10, maxAmount: etb(1_500) }, en, 'en')).toBe('10% of the fare back, up to ETB 15 each ride');
  expect(offerLine({ ...offer, amount: etb(1_000) }, en, 'en')).toBe('ETB 10 back for each ride you pay');
  expect(offerLimits(offer, en, prefs)).toBe('');
  expect(offerLimits({ peakOnly: true, routes: [ROUTE], endsOn: '2027-01-15' }, en, prefs)).toBe('in peak hours · R-12 Ayat → Bole · until 15 Jan 2027');
});

it('takes a code as people type it', () => {
  expect(cleanCode(' condo 7kq2m ')).toBe('CONDO-7KQ2M');
  expect(cleanCode('CONDO – 7KQ2M')).toBe('CONDO-7KQ2M');
  expect(cleanCode('   ')).toBe('');
});
