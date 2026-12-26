/** Alerts in words: when they look for rides and what they have found. */
import type { NextRides, SavedRoute } from '@/api/alert-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { addDays } from '@/lib/addis-time';
import { isoDateInAddis, type DisplayPrefs } from '@/lib/format';
import { seatsText } from '@/riding/texts';
import { daysText, fullDay } from '@/trips/texts';

import { daysOf } from './days';
import { windowText } from './window';

export function alertText(alert: Pick<SavedRoute, 'daysOfWeek' | 'windowStart' | 'windowEnd' | 'seats'>, m: Messages, prefs: DisplayPrefs): string {
  return [
    daysText(daysOf(alert.daysOfWeek), m, prefs.language),
    windowText(alert.windowStart, alert.windowEnd, prefs),
    alert.seats > 1 ? seatsText(alert.seats, m) : null,
  ]
    .filter(Boolean)
    .join(' · ');
}

export function nextRidesText({ count, day }: NextRides, now: Date, m: Messages, prefs: DisplayPrefs): string {
  if (count === 0) return m.alerts.noRides;
  const today = isoDateInAddis(now);
  const rides = (one: string, many: string) => (count === 1 ? one : interpolate(many, { count }));
  if (day === today) return rides(m.alerts.rideToday, m.alerts.ridesToday);
  if (day === addDays(today, 1)) return rides(m.alerts.rideTomorrow, m.alerts.ridesTomorrow);
  return `${rides(m.alerts.ride, m.alerts.rides)} · ${fullDay(day, prefs)}`;
}
