/** The API keeps weekdays as bits (bit 0 = Monday), the app as ISO weekdays (Monday = 1). */
import { addDays, minutesOf, timeInAddis, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

export function daysOf(mask: number): number[] {
  return [1, 2, 3, 4, 5, 6, 7].filter((day) => mask & (1 << (day - 1)));
}

export function maskOf(days: number[]): number {
  return days.reduce((mask, day) => mask | (1 << (day - 1)), 0);
}

/** The next day of the week chosen whose window is not over; null without days. */
export function nextDayOf(mask: number, windowEnd: string, now: Date): string | null {
  const today = isoDateInAddis(now);
  const overToday = minutesOf(timeInAddis(now)) >= minutesOf(windowEnd);
  for (let i = overToday ? 1 : 0; i <= 7; i++) {
    const day = addDays(today, i);
    if (daysOf(mask).includes(weekdayOf(day))) return day;
  }
  return null;
}
