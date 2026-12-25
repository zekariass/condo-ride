/**
 * Days, weeks (Monday first) and Gregorian months in Addis Ababa, as `GET /v1/driver/earnings` counts them. Dates are
 * `YYYY-MM-DD`; today is given, so that nothing here depends on the phone's time zone.
 */
import type { EarningsPeriod } from '@/api/earnings-types';
import { addDays, weekdayOf } from '@/lib/addis-time';
import { parseIsoDate, toIsoDate } from '@/lib/format';

/** The server answers for a date at most this long ago. */
const MONTHS_BACK = 13;

export interface DayRange {
  from: string;
  to: string;
}

export function rangeOf(period: EarningsPeriod, date: string): DayRange {
  if (period === 'DAY') return { from: date, to: date };
  if (period === 'WEEK') {
    const from = addDays(date, 1 - weekdayOf(date));
    return { from, to: addDays(from, 6) };
  }
  const { year, month } = parseIsoDate(date);
  return { from: toIsoDate({ year, month, day: 1 }), to: toIsoDate({ year, month, day: lastDay(year, month) }) };
}

/** 31 March less a month is the last day of February, as on the server. */
export function oldestDate(today: string): string {
  const { year, month, day } = parseIsoDate(today);
  const index = year * 12 + (month - 1) - MONTHS_BACK;
  const [y, m] = [Math.floor(index / 12), (index % 12) + 1];
  return toIsoDate({ year: y, month: m, day: Math.min(day, lastDay(y, m)) });
}

/** A date in the period before, or null when the server has nothing that old. */
export function earlier(period: EarningsPeriod, date: string, today: string): string | null {
  const before = addDays(rangeOf(period, date).from, -1);
  return before < oldestDate(today) ? null : before;
}

/** A date in the period after, or null when that has not begun. */
export function later(period: EarningsPeriod, date: string, today: string): string | null {
  const after = addDays(rangeOf(period, date).to, 1);
  return after > today ? null : after;
}

export function isCurrent(period: EarningsPeriod, date: string, today: string): boolean {
  return rangeOf(period, date).from === rangeOf(period, today).from;
}

/** Whole percent more (+) or less (−) than the period before; null when there was nothing to compare with. */
export function changePercent(net: number, previous: number): number | null {
  return previous > 0 ? Math.round(((net - previous) / previous) * 100) : null;
}

function lastDay(year: number, month: number): number {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}
