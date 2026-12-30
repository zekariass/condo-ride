import { windowText } from '@/alerts/window';
import type { PeakWindow, TimelineRide } from '@/api/booking-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { timeInAddis } from '@/lib/addis-time';
import { formatTime, isoDateInAddis, type DisplayPrefs } from '@/lib/format';
import { distanceM, type Spot } from '@/map/geo';
import { dayText } from '@/trips/texts';

const MINUTE = 60_000;
/** Said in minutes when it leaves within the hour. */
const SOON_MINUTES = 60;
/** Half an hour on foot: farther away a ride is not "near you". */
const NEAR_M = 2_500;

/** Rides that can still be taken: not left yet, or on their way and open to a request. */
export function departuresAhead(rides: TimelineRide[], now: number): TimelineRide[] {
  return rides.filter((ride) => ride.onTheWay || Date.parse(ride.departureAt) > now);
}

/** Those that pick up near the passenger first, then the ones that can be boarded soonest. */
export function nearestFirst(rides: TimelineRide[], me: Spot | null): TimelineRide[] {
  const far = (ride: TimelineRide) => Number(!isNear(ride, me));
  return [...rides].sort((a, b) => far(a) - far(b) || Date.parse(a.pickup.at) - Date.parse(b.pickup.at));
}

export const isNear = (ride: TimelineRide, me: Spot | null) => me !== null && distanceM(me, ride.pickup.location) <= NEAR_M;

/** The mark on a ride card: how far away it is, how soon it leaves, or the day. A condition is always said. */
export function departureNote(ride: Pick<TimelineRide, 'enRoute' | 'pickup' | 'departureCommitment'>, now: Date, m: Messages, prefs: DisplayPrefs): { label: string; tone: 'teal' | 'amber' | 'gray'; icon: 'live' | 'clock' | 'calendar' } {
  if (ride.enRoute) {
    const minutes = ride.enRoute.waitingTimeMinutes;
    return { label: minutes < 1 ? m.join.awayNow : interpolate(m.home.away, { minutes }), tone: 'teal', icon: 'live' };
  }
  const minutes = Math.ceil((Date.parse(ride.pickup.at) - now.getTime()) / MINUTE);
  const soon = minutes <= SOON_MINUTES;
  const when = soon ? interpolate(m.home.departsIn, { minutes: Math.max(1, minutes) }) : dayText(isoDateInAddis(ride.pickup.at), now, m, prefs);
  const conditional = ride.departureCommitment === 'CONDITIONAL';
  return { label: conditional ? `${when} · ${m.riding.conditional}` : when, tone: soon || conditional ? 'amber' : 'gray', icon: soon ? 'clock' : 'calendar' };
}

/** Over the map there is room for a few words: only peak hours of today, those of tomorrow are with the departures. */
export function peakPill({ start, end }: Pick<PeakWindow, 'start' | 'end'>, now: Date, m: Messages, prefs: DisplayPrefs): string | null {
  if (isoDateInAddis(start) !== isoDateInAddis(now)) return null;
  const begun = Date.parse(start) <= now.getTime();
  const when = begun ? interpolate(m.home.untilTime, { time: formatTime(end, prefs) }) : windowText(timeInAddis(start), timeInAddis(end), prefs);
  return interpolate(m.home.peakPill, { when });
}

/**
 * The route Home opens on: the first in order of preference that has departures. A route without any is shown only
 * when no other has some, or when the passenger has just chosen it. `counts`: null while not known yet.
 */
export function routeToOpen(order: string[], counts: (number | null)[], chosen?: string): { routeId?: string; waiting: boolean } {
  if (chosen && order.includes(chosen)) return { routeId: chosen, waiting: false };
  for (const [i, routeId] of order.entries()) {
    if (counts[i] === null) return { waiting: true };
    if (counts[i]) return { routeId, waiting: false };
  }
  return { routeId: order[0], waiting: false };
}
