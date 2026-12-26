import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { alertText, nextRidesText } from '../texts';
import { windowText } from '../window';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const now = new Date('2026-12-25T06:00:00Z');
const english: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const amharic: DisplayPrefs = { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' };

it('writes the window on the clock of the person', () => {
  expect(windowText('07:00', '08:30', english)).toBe('07:00–08:30');
  expect(windowText('07:00', '08:30', { ...english, clock: 'ethiopian' })).toBe('1:00–2:30 morning');
  expect(windowText('07:00', '08:30', amharic)).toBe('ጠዋት 1:00–2:30');
  // Noon is 6:00 and begins the afternoon.
  expect(windowText('11:00', '12:30', amharic)).toBe('ጠዋት 5:00 – ከሰዓት 6:30');
  expect(windowText('05:00', '22:00', amharic)).toBe('ሌሊት 11:00 – ማታ 4:00');
});

it('says when an alert looks for rides', () => {
  const alert = { daysOfWeek: 31, windowStart: '07:00', windowEnd: '08:30', seats: 1 };
  expect(alertText(alert, en, english)).toBe('Mon–Fri · 07:00–08:30');
  expect(alertText({ ...alert, seats: 2 }, en, english)).toBe('Mon–Fri · 07:00–08:30 · 2 seats');
  expect(alertText(alert, am, amharic)).toBe('ሰኞ–ዓርብ · ጠዋት 1:00–2:30');
});

it.each([
  [0, '2026-12-25', 'No rides yet'],
  [1, '2026-12-25', '1 ride today'],
  [3, '2026-12-25', '3 rides today'],
  [2, '2026-12-26', '2 rides tomorrow'],
  [2, '2026-12-28', '2 rides · Mon 28 Dec 2026'],
])('%i on %s is "%s"', (count, day, text) => {
  expect(nextRidesText({ count, day }, now, en, english)).toBe(text);
});
