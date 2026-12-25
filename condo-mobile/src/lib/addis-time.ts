/**
 * Departure days and times are Addis Ababa wall-clock (UTC+3 all year), whatever zone the phone is set to. Dates are
 * Gregorian `YYYY-MM-DD` and times `HH:mm`; both are only turned into Ethiopian ones for display (format.ts).
 */
import { ADDIS_OFFSET_MINUTES, addisParts } from './ethiopian';
import { parseIsoDate, toIsoDate } from './format';

const MINUTES_PER_DAY = 1440;

export function parseTime(time: string): { hour: number; minute: number } {
  const match = /^([01]\d|2[0-3]):([0-5]\d)/.exec(time);
  if (!match) throw new RangeError('invalid time');
  return { hour: Number(match[1]), minute: Number(match[2]) };
}

export function toTime(hour: number, minute: number): string {
  return `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`;
}

export function minutesOf(time: string): number {
  const { hour, minute } = parseTime(time);
  return hour * 60 + minute;
}

/** The instant of a wall-clock day and time in Addis Ababa. */
export function addisInstant(isoDate: string, time: string): Date {
  const { year, month, day } = parseIsoDate(isoDate);
  return new Date(Date.UTC(year, month - 1, day, 0, minutesOf(time) - ADDIS_OFFSET_MINUTES));
}

export function timeInAddis(instant: Date | string): string {
  const { hour, minute } = addisParts(new Date(instant));
  return toTime(hour, minute);
}

export function addDays(isoDate: string, days: number): string {
  const { year, month, day } = parseIsoDate(isoDate);
  const moved = new Date(Date.UTC(year, month - 1, day + days));
  return toIsoDate({ year: moved.getUTCFullYear(), month: moved.getUTCMonth() + 1, day: moved.getUTCDate() });
}

/** ISO weekday, Monday = 1 … Sunday = 7. */
export function weekdayOf(isoDate: string): number {
  const { year, month, day } = parseIsoDate(isoDate);
  return new Date(Date.UTC(year, month - 1, day)).getUTCDay() || 7;
}

/** The next or previous step on the clock face, around midnight; 07:20 goes to 07:30 or 07:15. */
export function stepTime(time: string, step: number, direction: 1 | -1): string {
  const now = minutesOf(time);
  const next = direction === 1 ? (Math.floor(now / step) + 1) * step : (Math.ceil(now / step) - 1) * step;
  const wrapped = (next + MINUTES_PER_DAY) % MINUTES_PER_DAY;
  return toTime(Math.floor(wrapped / 60), wrapped % 60);
}

