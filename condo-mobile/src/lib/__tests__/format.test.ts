import { formatDate, formatMoney, formatTime, greetingPeriod } from '../format';

describe('formatMoney', () => {
  it('formats ETB in both languages without floating point', () => {
    expect(formatMoney({ amountMinor: 12_000, currency: 'ETB' }, 'en')).toBe('ETB 120');
    expect(formatMoney({ amountMinor: 12_000, currency: 'ETB' }, 'am')).toBe('120 ብር');
    expect(formatMoney({ amountMinor: 12_050, currency: 'ETB' }, 'en')).toBe('ETB 120.50');
    expect(formatMoney({ amountMinor: 5, currency: 'ETB' }, 'en')).toBe('ETB 0.05');
    expect(formatMoney({ amountMinor: 123_456_700, currency: 'ETB' }, 'en')).toBe('ETB 1,234,567');
    expect(formatMoney({ amountMinor: -4_500, currency: 'ETB' }, 'am')).toBe('−45 ብር');
  });

  it('refuses non-integer amounts', () => {
    expect(() => formatMoney({ amountMinor: 1.5, currency: 'ETB' }, 'en')).toThrow(RangeError);
  });
});

describe('formatTime', () => {
  const sevenThirty = '2026-12-08T04:30:00Z'; // 07:30 in Addis Ababa

  it('shows international time', () => {
    expect(formatTime(sevenThirty, { clock: 'international', language: 'en' })).toBe('07:30');
  });

  it('shows Ethiopian time with the day period', () => {
    expect(formatTime(sevenThirty, { clock: 'ethiopian', language: 'am' })).toBe('ጠዋት 1:30');
    expect(formatTime(sevenThirty, { clock: 'ethiopian', language: 'en' })).toBe('1:30 morning');
    expect(formatTime('2026-12-08T15:05:00Z', { clock: 'ethiopian', language: 'am' })).toBe('ማታ 12:05');
  });
});

describe('formatDate', () => {
  const instant = '2026-12-24T09:00:00Z';

  it('shows the Ethiopian calendar', () => {
    expect(formatDate(instant, { calendar: 'ethiopian', language: 'am' })).toBe('ሐሙስ ታኅሣሥ 15 2019');
    expect(formatDate(instant, { calendar: 'ethiopian', language: 'en' })).toBe('Thu 15 Tahsas 2019');
  });

  it('shows the Gregorian calendar', () => {
    expect(formatDate(instant, { calendar: 'gregorian', language: 'en' })).toBe('Thu 24 Dec 2026');
  });

  it('uses the Addis Ababa date, not the UTC date', () => {
    expect(formatDate('2026-12-24T22:30:00Z', { calendar: 'gregorian', language: 'en' })).toBe('Fri 25 Dec 2026');
  });
});

describe('greetingPeriod', () => {
  it('follows Addis Ababa local time', () => {
    expect(greetingPeriod(new Date('2026-12-08T04:30:00Z'))).toBe('morning');
    expect(greetingPeriod(new Date('2026-12-08T10:00:00Z'))).toBe('afternoon');
    expect(greetingPeriod(new Date('2026-12-08T16:00:00Z'))).toBe('evening');
  });
});
