/**
 * One month of the person's chosen calendar for the date picker. Selection happens in that calendar; the value
 * in and out is always a Gregorian `YYYY-MM-DD`, which is what the API takes.
 */
import { ethiopianToGregorian, gregorianToEthiopian, isEthiopianLeapYear } from './ethiopian';
import { parseIsoDate, toIsoDate, type CalendarStyle } from './format';

export interface YearMonth {
  year: number;
  /** 1–12, or 1–13 in the Ethiopian calendar. */
  month: number;
}

export interface CalendarDay extends YearMonth {
  day: number;
}

export function monthsInYear(calendar: CalendarStyle): number {
  return calendar === 'ethiopian' ? 13 : 12;
}

export function daysInMonth(calendar: CalendarStyle, { year, month }: YearMonth): number {
  if (calendar === 'ethiopian') return month < 13 ? 30 : isEthiopianLeapYear(year) ? 6 : 5;
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

export function dayOf(isoDate: string, calendar: CalendarStyle): CalendarDay {
  const gregorian = parseIsoDate(isoDate);
  return calendar === 'ethiopian' ? gregorianToEthiopian(gregorian) : gregorian;
}

export function isoOf(calendar: CalendarStyle, date: CalendarDay): string {
  return toIsoDate(calendar === 'ethiopian' ? ethiopianToGregorian(date) : date);
}

export function addMonths(calendar: CalendarStyle, { year, month }: YearMonth, delta: number): YearMonth {
  const perYear = monthsInYear(calendar);
  const index = year * perYear + (month - 1) + delta;
  return { year: Math.floor(index / perYear), month: (index % perYear) + 1 };
}
