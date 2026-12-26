import { parseTime } from '@/lib/addis-time';
import { clockParts, formatClock, type DisplayPrefs } from '@/lib/format';

/** "07:00–08:30", "ጠዋት 1:00–2:30"; the part of the day is said once when both have the same. */
export function windowText(start: string, end: string, prefs: DisplayPrefs): string {
  const [a, b] = [parseTime(start), parseTime(end)];
  const [from, to] = [clockParts(a.hour, a.minute, prefs), clockParts(b.hour, b.minute, prefs)];
  if (from.period !== to.period) return `${formatClock(a.hour, a.minute, prefs)} – ${formatClock(b.hour, b.minute, prefs)}`;
  const times = `${from.time}–${to.time}`;
  if (!from.period) return times;
  return prefs.language === 'am' ? `${from.period} ${times}` : `${times} ${from.period}`;
}
