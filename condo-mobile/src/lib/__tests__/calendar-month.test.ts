import { addMonths, dayOf, daysInMonth, isoOf } from '../calendar-month';
import { formatDay, isoDateInAddis } from '../format';

it('shows a Gregorian date in the Ethiopian calendar and sends it back unchanged', () => {
  expect(dayOf('2030-01-22', 'ethiopian')).toEqual({ year: 2022, month: 5, day: 14 });
  expect(isoOf('ethiopian', { year: 2022, month: 5, day: 14 })).toBe('2030-01-22');
  expect(isoOf('gregorian', dayOf('2030-01-22', 'gregorian'))).toBe('2030-01-22');
});

it('converts across Pagume and the new year', () => {
  expect(isoOf('ethiopian', { year: 2019, month: 13, day: 6 })).toBe('2027-09-11');
  expect(isoOf('ethiopian', { year: 2020, month: 1, day: 1 })).toBe('2027-09-12');
});

it('knows the length of every month', () => {
  expect(daysInMonth('ethiopian', { year: 2019, month: 12 })).toBe(30);
  expect(daysInMonth('ethiopian', { year: 2019, month: 13 })).toBe(6);
  expect(daysInMonth('ethiopian', { year: 2020, month: 13 })).toBe(5);
  expect(daysInMonth('gregorian', { year: 2028, month: 2 })).toBe(29);
  expect(daysInMonth('gregorian', { year: 2027, month: 2 })).toBe(28);
});

it('steps through 13 or 12 months', () => {
  expect(addMonths('ethiopian', { year: 2019, month: 13 }, 1)).toEqual({ year: 2020, month: 1 });
  expect(addMonths('ethiopian', { year: 2020, month: 1 }, -1)).toEqual({ year: 2019, month: 13 });
  expect(addMonths('gregorian', { year: 2026, month: 12 }, 1)).toEqual({ year: 2027, month: 1 });
  expect(addMonths('ethiopian', { year: 2019, month: 5 }, 13)).toEqual({ year: 2020, month: 5 });
});

it('formats a day in the chosen calendar and language', () => {
  expect(formatDay('2030-01-22', { calendar: 'ethiopian', language: 'en' })).toBe('14 Tir 2022');
  expect(formatDay('2030-01-22', { calendar: 'ethiopian', language: 'am' })).toBe('ጥር 14 2022');
  expect(formatDay('2030-01-22', { calendar: 'gregorian', language: 'en' })).toBe('22 Jan 2030');
  expect(() => formatDay('22/01/2030', { calendar: 'gregorian', language: 'en' })).toThrow(RangeError);
});

it('takes the date in Addis Ababa, not in UTC', () => {
  expect(isoDateInAddis('2026-12-31T22:00:00Z')).toBe('2027-01-01');
});
