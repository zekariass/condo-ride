/** Trips and repeating trips in words: places, days, times, statuses, reasons and refusals. */
import { windowText } from '@/alerts/window';
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DriverRide, RideStatus, Schedule } from '@/api/ride-types';
import type { IconName } from '@/components/ui';
import { driverErrorMessage, listOf } from '@/driver/texts';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { addDays, parseTime, timeInAddis } from '@/lib/addis-time';
import { addisParts } from '@/lib/ethiopian';
import { clockParts, formatClock, formatDate, formatTime, isoDateInAddis, weekdayName, type DisplayPrefs, type Language } from '@/lib/format';

import { outcomeUnknown } from './submit';
import { minutesUntil, weekdayRanges } from './view';

export function nameOf(item: { nameEn: string; nameAm: string }, language: Language): string {
  return language === 'am' ? item.nameAm : item.nameEn;
}

/** A calendar day in Addis Ababa: "Today", "Tomorrow" or the date with its weekday. */
export function dayText(isoDate: string, now: Date, m: Messages, prefs: DisplayPrefs): string {
  const today = isoDateInAddis(now);
  if (isoDate === today) return m.trips.today;
  if (isoDate === addDays(today, 1)) return m.trips.tomorrow;
  return plainDay(isoDate, now, prefs);
}

/** Nobody needs to be told the year of a day this near. */
const SAME_YEAR_MS = 180 * 86_400_000;

function plainDay(isoDate: string, now: Date, prefs: DisplayPrefs): string {
  const noon = `${isoDate}T09:00:00Z`;
  return formatDate(noon, prefs, Math.abs(Date.parse(noon) - now.getTime()) > SAME_YEAR_MS);
}

/** "Today · Thu 24 Dec". */
export function dayAndDate(isoDate: string, now: Date, m: Messages, prefs: DisplayPrefs): string {
  const [day, date] = [dayText(isoDate, now, m, prefs), plainDay(isoDate, now, prefs)];
  return day === date ? date : `${day} · ${date}`;
}

/** The peak hours of a route: until when, once they have begun. */
export function peakText({ start, end }: { start: string; end: string }, now: Date, m: Messages, prefs: DisplayPrefs): string {
  if (Date.parse(start) <= now.getTime()) return interpolate(m.home.peakUntil, { time: formatTime(end, prefs) });
  const times = windowText(timeInAddis(start), timeInAddis(end), prefs);
  return interpolate(m.home.peakNext, { when: `${dayText(isoDateInAddis(start), now, m, prefs)} ${times}` });
}

/** With weekday; noon in Addis Ababa is the same calendar day in UTC. */
export function fullDay(isoDate: string, prefs: DisplayPrefs): string {
  return formatDate(`${isoDate}T09:00:00Z`, prefs);
}

/** `HH:mm` on the person's clock. */
export function timeText(time: string, prefs: DisplayPrefs): string {
  const { hour, minute } = parseTime(time);
  return formatClock(hour, minute, prefs);
}

export function tileTime(instant: string, prefs: DisplayPrefs): { time: string; period?: string } {
  const { hour, minute } = addisParts(new Date(instant));
  return clockParts(hour, minute, prefs);
}

export function daysText(days: number[], m: Messages, language: Language): string {
  if (new Set(days).size === 7) return m.trips.everyDay;
  return listOf(
    weekdayRanges(days).map(([from, to]) =>
      from === to ? weekdayName(from, language) : `${weekdayName(from, language)}–${weekdayName(to, language)}`,
    ),
    language,
  );
}

export function nextTripText(ride: DriverRide, now: Date, m: Messages, prefs: DisplayPrefs): string {
  if (ride.status === 'IN_PROGRESS') return m.trips.statusInProgress;
  const minutes = minutesUntil(ride.departureAt, now);
  if (minutes <= 0) return m.trips.startsNow;
  if (minutes < 60) return interpolate(m.trips.startsIn, { minutes });
  return interpolate(m.trips.nextOn, { day: dayText(isoDateInAddis(ride.departureAt), now, m, prefs) });
}

export function tripLine(ride: DriverRide, prefs: DisplayPrefs): string {
  const when = `${formatDate(ride.departureAt, prefs)} ${formatTime(ride.departureAt, prefs)}–${formatTime(ride.arrivalAt, prefs)}`;
  return `${when} · ${nameOf(ride.route, prefs.language)}`;
}

export function rideStatus(status: RideStatus, m: Messages): { label: string; tone: 'teal' | 'success' | 'gray' | 'danger' | 'amber' } {
  switch (status) {
    case 'PUBLISHED':
      return { label: m.trips.statusPublished, tone: 'teal' };
    case 'READY_TO_DEPART':
      return { label: m.trips.statusReady, tone: 'amber' };
    case 'IN_PROGRESS':
      return { label: m.trips.statusInProgress, tone: 'success' };
    case 'COMPLETED':
      return { label: m.trips.statusCompleted, tone: 'gray' };
    case 'CANCELLED':
      return { label: m.trips.statusCancelled, tone: 'danger' };
    case 'NOT_OPERATED':
      return { label: m.trips.statusNotOperated, tone: 'gray' };
    case 'DRAFT':
      return { label: m.trips.statusDraft, tone: 'gray' };
  }
}

export function scheduleStatus(status: Schedule['status'], m: Messages): { label: string; tone: 'success' | 'amber' | 'gray' } {
  if (status === 'ACTIVE') return { label: m.trips.active, tone: 'success' };
  if (status === 'PAUSED') return { label: m.trips.paused, tone: 'amber' };
  return { label: m.trips.ended, tone: 'gray' };
}

/** Sent as `reason`, so that staff and the driver each read it in their own language. */
export const CANCEL_REASONS = ['VEHICLE_PROBLEM', 'DRIVER_ILL', 'PLANS_CHANGED'] as const;
export type CancelReason = (typeof CANCEL_REASONS)[number];

export function cancelReasonText(reason: string, m: Messages): string {
  switch (reason) {
    case 'VEHICLE_PROBLEM':
      return m.trips.reasonVehicle;
    case 'DRIVER_ILL':
      return m.trips.reasonIll;
    case 'PLANS_CHANGED':
      return m.trips.reasonPlans;
    default:
      // A code from the system (for example a suspension) means nothing to the driver; staff write sentences.
      return /^[A-Z0-9_]+$/.test(reason) ? m.trips.reasonSystem : reason;
  }
}

export function skipReasonText(reason: string, m: Messages): string {
  if (reason.includes('JOURNEY_CONFLICT')) return m.trips.skipConflict;
  if (/DRIVER_NOT_ELIGIBLE|VEHICLE|DOCUMENT|SEATS_EXCEED/.test(reason)) return m.trips.skipEligible;
  if (/ROUTE|COLLECTION/.test(reason)) return m.trips.skipRoute;
  return m.trips.skipOther;
}

export interface Refusal {
  tone: 'warning' | 'danger';
  icon: IconName;
  title: string;
  body: string;
  /** Where the driver can put it right. */
  help?: 'conflict' | 'documents';
}

/**
 * Why a trip was not published. `sent`: the request itself failed, so without an answer it may have been published.
 * The server's `detail` follows the app's language and is more exact than our own words.
 */
export function refusalOf(error: unknown, sent: boolean, conflict: string | null, m: Messages): Refusal {
  if (sent && outcomeUnknown(error)) {
    return { tone: 'warning', icon: 'wifiOff', title: m.trips.unknownTitle, body: m.trips.unknownBody };
  }
  const code = error instanceof ApiError ? error.code : null;
  const detail = error instanceof ApiError ? error.problem.detail : undefined;
  const refusal = (title: string, body: string, help?: Refusal['help']): Refusal => ({ tone: 'danger', icon: 'alert', title, body, help });
  switch (code) {
    case NETWORK_ERROR:
      return { tone: 'warning', icon: 'wifiOff', title: m.trips.offlineTitle, body: m.trips.offlineBody };
    case 'JOURNEY_CONFLICT':
      return refusal(
        m.trips.conflictTitle,
        conflict ? interpolate(m.trips.conflictBody, { trip: conflict }) : (detail ?? m.trips.conflictGeneric),
        conflict ? 'conflict' : undefined,
      );
    case 'DRIVER_NOT_ELIGIBLE':
    case 'VEHICLE_NOT_APPROVED':
    case 'DOCUMENT_EXPIRED':
      return refusal(m.trips.eligibleTitle, detail ?? m.trips.eligibleBody, 'documents');
    case 'ROUTE_INCOMPATIBLE':
      return refusal(m.trips.routeChangedTitle, detail ?? m.trips.routeChangedBody);
    case 'COLLECTION_LOCATION_INVALID':
      return refusal(m.trips.stopsRefusedTitle, detail ?? m.trips.stopsInvalid);
    case 'SEATS_EXCEED_CAPACITY':
      return refusal(m.trips.seatsRefusedTitle, detail ?? m.trips.seatsRefusedBody);
    case 'FARE_NOT_AVAILABLE':
      return refusal(m.trips.fareTitle, m.trips.fareBody);
    default: {
      const fields = error instanceof ApiError ? (error.problem.errors ?? []).map((e) => e.message).join(' ') : '';
      return refusal(m.trips.refusedTitle, fields || detail || driverErrorMessage(error, m));
    }
  }
}
