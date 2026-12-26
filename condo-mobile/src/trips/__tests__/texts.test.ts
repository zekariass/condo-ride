import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { peakText } from '../texts';

const ENGLISH: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const AMHARIC: DisplayPrefs = { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' };
// 06:30 to 09:00 in Addis Ababa.
const PEAK = { start: '2026-12-28T03:30:00Z', end: '2026-12-28T06:00:00Z' };

it('says until when peak hours last once they have begun, and before that when they are', () => {
  expect(peakText(PEAK, new Date('2026-12-28T03:30:00Z'), en, ENGLISH)).toBe('Peak hours until 09:00');
  expect(peakText(PEAK, new Date('2026-12-28T03:29:00Z'), en, ENGLISH)).toBe('Peak hours: Today 06:30–09:00');
  expect(peakText(PEAK, new Date('2026-12-27T12:00:00Z'), en, ENGLISH)).toBe('Peak hours: Tomorrow 06:30–09:00');
});

it('uses the Ethiopian clock', () => {
  const text = peakText(PEAK, new Date('2026-12-27T12:00:00Z'), am, AMHARIC);
  expect(text).toContain('ነገ');
  expect(text).toMatch(/12:30.*3:00/);
});
