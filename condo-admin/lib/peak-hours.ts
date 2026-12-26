/**
 * Pure rules of the peak hours screens, checked by lib/peak-hours.test.mjs. The API checks everything again. No imports
 * at run time, so Node can load this file alone.
 */
import type { ServiceWindow } from "./api-types";

const SHORT = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

/** What one row of the dialog can be for: the value is its ISO weekdays. */
export const DAY_CHOICES = ["12345", "1234567", "67", "1", "2", "3", "4", "5", "6", "7"] as const;
export type DayChoice = (typeof DAY_CHOICES)[number];

export type PeakRow = { days: DayChoice; start: string; end: string };

const byTime = (a: { start: string; end: string }, b: { start: string; end: string }) => a.start.localeCompare(b.start) || a.end.localeCompare(b.end);

/** ISO weekdays in words: "Mon – Fri", "Mon, Wed, Fri", "Every day". */
export function daysText(days: number[]): string {
  const sorted = [...new Set(days)].sort((a, b) => a - b);
  if (sorted.length === 7) return "Every day";
  const runs: number[][] = [];
  for (const day of sorted) {
    const run = runs.at(-1);
    if (run && run[run.length - 1] === day - 1) run.push(day);
    else runs.push([day]);
  }
  const name = (day: number) => SHORT[day - 1];
  return runs.map((run) => (run.length > 2 ? `${name(run[0])} – ${name(run[run.length - 1])}` : run.map(name).join(", "))).join(", ");
}

/** Bit 0 = Monday, as in the API. */
export const daysOfBits = (bits: number): number[] => [1, 2, 3, 4, 5, 6, 7].filter((day) => bits & (1 << (day - 1)));

/** "Mon – Fri 06:30–09:00, 17:00–19:30 · Sat 13:00–15:00"; days with the same times go together. Empty without windows. */
export function describeHours(windows: ServiceWindow[]): string {
  const groups = new Map<string, number[]>();
  for (let day = 1; day <= 7; day++) {
    const times = windows
      .filter((w) => w.weekday === day)
      .sort(byTime)
      .map((w) => `${w.start}–${w.end}`)
      .join(", ");
    if (times) groups.set(times, [...(groups.get(times) ?? []), day]);
  }
  return [...groups].map(([times, days]) => `${daysText(days)} ${times}`).join(" · ");
}

/** The fewest rows that say the same: a time on Monday to Friday is one row. */
export function toRows(windows: ServiceWindow[]): PeakRow[] {
  const rows: PeakRow[] = [];
  const times = [...new Map(windows.map((w) => [`${w.start} ${w.end}`, { start: w.start, end: w.end }])).values()].sort(byTime);
  for (const time of times) {
    const left = new Set(windows.filter((w) => w.start === time.start && w.end === time.end).map((w) => w.weekday));
    for (const days of ["1234567", "12345", "67", "1", "2", "3", "4", "5", "6", "7"] as const) {
      if ([...days].every((day) => left.has(Number(day)))) {
        rows.push({ days, ...time });
        for (const day of days) left.delete(Number(day));
      }
    }
  }
  return rows.sort((a, b) => Number(a.days[0]) - Number(b.days[0]) || byTime(a, b));
}

export const toWindows = (rows: PeakRow[]): ServiceWindow[] =>
  rows.flatMap(({ days, start, end }) => [...days].map((day) => ({ weekday: Number(day), start, end }))).sort((a, b) => a.weekday - b.weekday || byTime(a, b));

/** By row: the end is after the start, and no two rows overlap on a day. */
export function rowErrors(rows: PeakRow[]): Record<number, "range" | "overlap"> {
  const errors: Record<number, "range" | "overlap"> = {};
  rows.forEach((row, i) => {
    if (!row.start || !row.end || row.start >= row.end) errors[i] = "range";
    else if (rows.slice(0, i).some((other) => [...other.days].some((day) => row.days.includes(day)) && row.start < other.end && other.start < row.end)) errors[i] = "overlap";
  });
  return errors;
}

/** `YYYY-MM-DD` in Addis Ababa, this many days after today. */
export function addisDayAhead(now: number, days: number): string {
  return new Date(now + 3 * 3_600_000 + days * 86_400_000).toISOString().slice(0, 10);
}
