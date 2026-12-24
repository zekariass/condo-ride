/**
 * Ethiopian clock and calendar (technical design §17).
 *
 * The backend always sends UTC instants. This module converts them for display only:
 * - Addis Ababa local time is UTC+3 all year (Ethiopia has no daylight saving time).
 * - Ethiopian hour = (hour24 − 6) mod 12, with 0 shown as 12. The day starts at sunrise (06:00 = 12:00 ጠዋት).
 * - The Ethiopian calendar has 12 months of 30 days and a 13th month (Pagume) of 5 days, or 6 in the year
 *   before the Gregorian leap year (Ethiopian year % 4 === 3). New year (1 Meskerem) is 11 September,
 *   or 12 September in the Gregorian year before a leap year.
 *
 * Conversion goes through the Julian Day Number (JDN) with the Amete Mihret epoch.
 */

export const ADDIS_OFFSET_MINUTES = 180;

const MS_PER_DAY = 86_400_000;
/** JDN of 1970-01-01 (Unix epoch). */
const UNIX_EPOCH_JDN = 2_440_588;
/** Amete Mihret epoch offset used by the JDN ↔ Ethiopian conversion. */
const ETHIOPIAN_EPOCH_OFFSET = 1_723_856;

export type DayPeriod = 'morning' | 'afternoon' | 'evening' | 'night';

export interface EthiopianDate {
  year: number;
  /** 1–13; 13 is Pagume. */
  month: number;
  /** 1–30 (1–5 or 1–6 in Pagume). */
  day: number;
}

export interface EthiopianClockTime {
  /** 1–12 on the Ethiopian clock. */
  hour: number;
  minute: number;
  period: DayPeriod;
}

export interface GregorianDate {
  year: number;
  month: number;
  day: number;
}

/** Wall-clock fields of an instant in Addis Ababa (UTC+3). */
export function addisParts(instant: Date): {
  date: GregorianDate;
  hour: number;
  minute: number;
  weekday: number;
} {
  const local = new Date(instant.getTime() + ADDIS_OFFSET_MINUTES * 60_000);
  return {
    date: { year: local.getUTCFullYear(), month: local.getUTCMonth() + 1, day: local.getUTCDate() },
    hour: local.getUTCHours(),
    minute: local.getUTCMinutes(),
    weekday: local.getUTCDay(),
  };
}

export function toEthiopianClock(hour24: number, minute: number): EthiopianClockTime {
  if (!Number.isInteger(hour24) || hour24 < 0 || hour24 > 23) throw new RangeError('hour24 must be 0–23');
  if (!Number.isInteger(minute) || minute < 0 || minute > 59) throw new RangeError('minute must be 0–59');
  const raw = (hour24 - 6 + 24) % 12;
  return { hour: raw === 0 ? 12 : raw, minute, period: dayPeriod(hour24) };
}

/** 06–11 morning, 12–17 afternoon, 18–23 evening, 00–05 night: each is one Ethiopian 12-hour half-cycle. */
export function dayPeriod(hour24: number): DayPeriod {
  if (hour24 >= 6 && hour24 < 12) return 'morning';
  if (hour24 >= 12 && hour24 < 18) return 'afternoon';
  if (hour24 >= 18) return 'evening';
  return 'night';
}

export function gregorianToJdn({ year, month, day }: GregorianDate): number {
  const ms = Date.UTC(year, month - 1, day);
  const check = new Date(ms);
  if (check.getUTCFullYear() !== year || check.getUTCMonth() !== month - 1 || check.getUTCDate() !== day) {
    throw new RangeError('invalid Gregorian date');
  }
  return Math.floor(ms / MS_PER_DAY) + UNIX_EPOCH_JDN;
}

export function jdnToGregorian(jdn: number): GregorianDate {
  const d = new Date((jdn - UNIX_EPOCH_JDN) * MS_PER_DAY);
  return { year: d.getUTCFullYear(), month: d.getUTCMonth() + 1, day: d.getUTCDate() };
}

export function isEthiopianLeapYear(year: number): boolean {
  return mod(year, 4) === 3;
}

export function ethiopianToJdn({ year, month, day }: EthiopianDate): number {
  const daysInMonth = month === 13 ? (isEthiopianLeapYear(year) ? 6 : 5) : 30;
  if (!Number.isInteger(month) || month < 1 || month > 13 || !Number.isInteger(day) || day < 1 || day > daysInMonth) {
    throw new RangeError('invalid Ethiopian date');
  }
  return ETHIOPIAN_EPOCH_OFFSET + 365 + 365 * (year - 1) + Math.floor(year / 4) + 30 * month + day - 31;
}

export function jdnToEthiopian(jdn: number): EthiopianDate {
  const offset = jdn - ETHIOPIAN_EPOCH_OFFSET;
  const r = mod(offset, 1461);
  const n = mod(r, 365) + 365 * Math.floor(r / 1460);
  const year = 4 * Math.floor(offset / 1461) + Math.floor(r / 365) - Math.floor(r / 1460);
  return { year, month: Math.floor(n / 30) + 1, day: mod(n, 30) + 1 };
}

export function gregorianToEthiopian(date: GregorianDate): EthiopianDate {
  return jdnToEthiopian(gregorianToJdn(date));
}

export function ethiopianToGregorian(date: EthiopianDate): GregorianDate {
  return jdnToGregorian(ethiopianToJdn(date));
}

function mod(a: number, n: number): number {
  return ((a % n) + n) % n;
}
