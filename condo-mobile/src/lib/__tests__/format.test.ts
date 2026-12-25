import { dayNumber, formatDayRange, formatDate, formatMoney, formatTime, greetingPeriod } from '../format';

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

describe('formatDayRange', () => {
  const EN = { language: 'en', calendar: 'gregorian' } as const;
  const AM = { language: 'am', calendar: 'ethiopian' } as const;

  it('says month and year once when they are the same', () => {
    expect(formatDayRange('2026-12-21', '2026-12-27', EN)).toBe('21 – 27 Dec 2026');
    expect(formatDayRange('2026-11-30', '2026-12-06', EN)).toBe('30 Nov – 6 Dec 2026');
    expect(formatDayRange('2026-12-28', '2027-01-03', EN)).toBe('28 Dec 2026 – 3 Jan 2027');
    expect(formatDayRange('2026-12-25', '2026-12-25', EN)).toBe('25 Dec 2026');
  });

  it('uses the Ethiopian calendar for both ends', () => {
    expect(formatDayRange('2026-12-21', '2026-12-27', AM)).toBe('ታኅሣሥ 12 – 18 2019');
    expect(formatDayRange('2026-12-01', '2026-12-31', AM)).toBe('ኅዳር 22 – ታኅሣሥ 22 2019');
    expect(formatDayRange('2026-12-01', '2026-12-31', { language: 'en', calendar: 'ethiopian' })).toBe('22 Hidar – 22 Tahsas 2019');
    expect(dayNumber('2026-12-25', 'ethiopian')).toBe(16);
    expect(dayNumber('2026-12-25', 'gregorian')).toBe(25);
  });
});
