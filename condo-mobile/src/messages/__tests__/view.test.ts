import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { badgeText, groupMessages, messageDay, sentText, signOf } from '../view';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

// Friday 00:30 in Addis Ababa; in UTC it is still Thursday.
const now = new Date('2026-12-24T21:30:00Z');
const english: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const amharic: DisplayPrefs = { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' };
const ago = (minutes: number) => new Date(now.getTime() - minutes * 60_000).toISOString();

it('groups by the day in Addis Ababa', () => {
  const items = [ago(5), ago(40), ago(24 * 60)].map((createdAt) => ({ createdAt }));
  const groups = groupMessages(items);
  expect(groups.map(({ day, items: { length } }) => [day, length])).toEqual([['2026-12-25', 1], ['2026-12-24', 2]]);
  expect(groups.map(({ day }) => messageDay(day, now, en, english))).toEqual(['Today', 'Yesterday']);
  expect(messageDay('2026-12-21', now, en, english)).toBe('Mon 21 Dec');
});

it.each([
  [-3, 'just now'],
  [0, 'just now'],
  [2, '2 min ago'],
  [59, '59 min ago'],
  [90, '23:00'],
])('%i minutes after it was sent: "%s"', (minutes, text) => {
  expect(sentText(ago(minutes), now, en, english)).toBe(text);
});

it('says the day where the list does not', () => {
  expect(sentText(ago(90), now, en, english, true)).toBe('Yesterday, 23:00');
  expect(sentText(ago(90), now, am, amharic, true)).toBe('ትናንት, ማታ 5:00');
});

it('marks what was lost or has to be done, and shows types it does not know', () => {
  expect(signOf({ type: 'RIDE_CANCELLED', category: 'BOOKING' })).toEqual({ icon: 'bolt', attention: true });
  expect(signOf({ type: 'REPEAT_PAUSED_CHANGED', category: 'BOOKING' }).attention).toBe(true);
  expect(signOf({ type: 'JOIN_PAY_NOW', category: 'BOOKING' }).attention).toBe(true);
  expect(signOf({ type: 'MONEY_BACK', category: 'BOOKING' }).attention).toBe(false);
  expect(signOf({ type: 'REPEAT_STARTED', category: 'BOOKING' })).toEqual({ icon: 'repeat', attention: false });
  expect(signOf({ type: 'ROUTE_ALERT_MATCHED', category: 'ROUTE_ALERT' })).toEqual({ icon: 'live', attention: false });
  expect(signOf({ type: 'NEW', category: 'LATER' })).toEqual({ icon: 'bell', attention: false });
});

it('has a badge only for something unread', () => {
  expect([0, 1, 99, 100].map(badgeText)).toEqual([undefined, '1', '99', '99+']);
});
