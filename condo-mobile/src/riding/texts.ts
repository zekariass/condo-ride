/** Searches, rides and bookings in words: when, conditions, statuses, reasons and refusals. */
import { windowText } from '@/alerts/window';
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Booking, ConditionalDeparture, NotBookableReason, RideResult, SearchCriteria } from '@/api/booking-types';
import type { IconName } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { timeInAddis } from '@/lib/addis-time';
import { formatDate, formatMoney, formatTime, isoDateInAddis, type DisplayPrefs, type Language } from '@/lib/format';
import { outcomeUnknown } from '@/trips/submit';
import { dayText, timeText } from '@/trips/texts';

import { joinState } from './join';
import type { RideSearch } from './search';

/** 80 metres a minute; the metres are approximate already. */
const METRES_PER_MINUTE = 80;

export const walkMinutes = (metres: number) => Math.ceil(metres / METRES_PER_MINUTE);

export const worthWalking = (metres: number | null | undefined): metres is number => metres != null && metres >= METRES_PER_MINUTE / 2;

export function walkText(metres: number | null | undefined, m: Messages): string | null {
  return !worthWalking(metres) ? null : interpolate(m.riding.walk, { minutes: walkMinutes(metres) });
}

export function seatsText(count: number, m: Messages): string {
  return count === 1 ? m.riding.seatOne : interpolate(m.trips.seatCount, { count });
}

export function freeText(count: number, m: Messages): string {
  return count === 1 ? m.riding.freeOne : interpolate(m.riding.free, { count });
}

/** "Tomorrow · leave after 07:00 · 1 seat". */
export function searchText(search: RideSearch, now: Date, m: Messages, prefs: DisplayPrefs): string {
  const day = dayText(search.date, now, m, prefs);
  const time = search.time ? timeText(search.time, prefs) : null;
  const when = search.time && search.until
    ? windowText(search.time, search.until, prefs)
    : time
    ? interpolate({ LEAVE_AFTER: m.riding.leaveAfterTime, ARRIVE_BY: m.riding.arriveByTime, AROUND: m.riding.aroundTime }[search.semantics], { time })
    : search.days > 1
      ? interpolate(m.riding.andDays, { count: search.days - 1 })
      : m.riding.anyTime;
  return [day, when, seatsText(search.seats, m)].join(' · ');
}

/** Under the number of rides found: the time they were looked for in. */
export function windowLine(search: RideSearch, window: SearchCriteria['window'], now: Date, m: Messages, prefs: DisplayPrefs): string {
  const day = dayText(search.date, now, m, prefs);
  if (!search.time || !window) return `${day} · ${search.days > 1 ? interpolate(m.riding.andDays, { count: search.days - 1 }) : m.riding.anyTime}`;
  const when = windowText(timeInAddis(window.start), timeInAddis(window.end), prefs);
  return interpolate(m.riding.nearestStop, { when: search.semantics === 'ARRIVE_BY' ? interpolate(m.riding.arriving, { when }) : when });
}

/** "3 min walk to pickup · driver waits 3 min"; a stop nobody has to walk to is not worth a word. */
export function walkLine({ pickup, dropoff, waitMinutes }: Pick<RideResult, 'pickup' | 'dropoff' | 'waitMinutes'>, m: Messages): string | undefined {
  const [to, after] = [pickup.walkMeters, dropoff.walkMeters].map((metres) => (worthWalking(metres) ? walkMinutes(metres) : null));
  const waits = { minutes: waitMinutes };
  if (!to && !after) return waitMinutes > 0 ? interpolate(m.riding.driverWaitsOnly, waits) : undefined;
  return [
    to ? interpolate(m.riding.walkToPickup, { minutes: to }) : null,
    waitMinutes > 0 ? interpolate(m.riding.driverWaits, waits) : null,
    after ? interpolate(m.riding.walkAfter, { minutes: after }) : null,
  ].filter(Boolean).join(' · ');
}

export function colourOf(vehicle: { colourEn: string; colourAm?: string | null }, language: Language): string {
  return (language === 'am' && vehicle.colourAm) || vehicle.colourEn;
}

/** Parts in a row, of which any may come first. */
export function sentence(parts: (string | null | undefined)[]): string {
  const text = parts.filter(Boolean).join(' · ');
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** "16 km" is not divided at the end of a line. */
export const together = (text: string) => text.replaceAll(' ', '\u00A0');

/** As it is looked for at the stop: "Silver Toyota Vitz". */
export function carText(vehicle: { colourEn: string; colourAm?: string | null; make: string; model: string }, language: Language): string {
  return `${colourOf(vehicle, language)} ${vehicle.make} ${vehicle.model}`;
}

/** Said for "4.8 (23)". */
export function ratingText(rating: number, count: number | null | undefined, m: Messages): string {
  const score = rating.toFixed(1);
  return count ? interpolate(m.rate.scoreOf, { score, count }) : interpolate(m.rate.score, { score });
}

export function seatsFreeText(count: number, m: Messages): string {
  return count === 1 ? m.join.seatOpenOne : interpolate(m.join.seatsOpen, { count });
}

/** Said before booking, with the numbers it depends on (product requirements §13.7). */
export function conditionText(condition: ConditionalDeparture, m: Messages, prefs: DisplayPrefs): { title: string; body: string } {
  const { minimumPassengers, minimumJourneyRevenue, confirmedPassengers, committedRevenue, decisionDeadlineAt } = condition;
  const facts = [
    minimumPassengers ? interpolate(m.riding.conditionBooked, { count: confirmedPassengers }) : null,
    minimumJourneyRevenue
      ? interpolate(m.riding.conditionFares, { booked: formatMoney(committedRevenue, prefs.language), needed: formatMoney(minimumJourneyRevenue, prefs.language) })
      : null,
    interpolate(m.riding.conditionDecided, { time: `${formatDate(decisionDeadlineAt, prefs)}, ${formatTime(decisionDeadlineAt, prefs)}` }),
  ];
  return { title: conditionTitle(condition, m), body: facts.filter(Boolean).join(' ') };
}

export function conditionTitle({ minimumPassengers }: ConditionalDeparture, m: Messages): string {
  if (!minimumPassengers) return m.riding.conditionRevenue;
  return minimumPassengers === 1 ? m.riding.conditionOne : interpolate(m.riding.conditionTitle, { count: minimumPassengers });
}

export function fareLineName(code: string, m: Messages): string {
  switch (code) {
    case 'FIXED_FARE':
      return m.riding.lineFixed;
    case 'BASE':
      return m.riding.lineBase;
    case 'DISTANCE':
      return m.riding.lineDistance;
    case 'TIME':
      return m.riding.lineTime;
    case 'MINIMUM_FARE':
      return m.riding.lineMinimum;
    case 'MAXIMUM_FARE':
      return m.riding.lineMaximum;
    case 'ROUNDING':
      return m.riding.lineRounding;
    default:
      return m.riding.lineOther;
  }
}

export function notBookableText(reason: NotBookableReason | null | undefined, m: Messages): { title: string; body: string } {
  switch (reason) {
    case 'CUTOFF_PASSED':
      return { title: m.riding.cutoffTitle, body: m.riding.cutoffBody };
    case 'FULL':
      return { title: m.riding.fullTitle, body: m.riding.fullBody };
    case 'OWN_RIDE':
      return { title: m.riding.ownTitle, body: m.riding.ownBody };
    case 'NOT_REACHABLE':
      return { title: m.join.tooLateTitle, body: m.join.tooLateBody };
    case 'ALREADY_ASKED':
      // Also when they have booked it ahead.
      return { title: m.join.yoursTitle, body: m.join.yoursBody };
    case 'CASH_NOT_AVAILABLE':
      return { title: m.riding.driverPausedTitle, body: m.riding.driverPausedBody };
    default:
      return { title: m.riding.unavailableTitle, body: m.riding.unavailableBody };
  }
}

export function bookingStatus(
  booking: Pick<Booking, 'status' | 'participationType' | 'cancelledBy'>,
  m: Messages,
): { label: string; tone: 'teal' | 'success' | 'gray' | 'danger' | 'amber' } {
  const asked = joinState(booking);
  if (asked === 'withdrawn') return { label: m.join.withdrawnPill, tone: 'gray' };
  if (asked === 'expired') return { label: m.join.expiredPill, tone: 'gray' };
  switch (booking.status) {
    case 'CONFIRMED':
      return { label: m.riding.statusConfirmed, tone: 'success' };
    case 'HELD':
      return { label: m.riding.statusHeld, tone: 'amber' };
    case 'PENDING_DRIVER_APPROVAL':
      return { label: m.riding.statusPending, tone: 'amber' };
    case 'BOARDED':
      return { label: m.riding.statusBoarded, tone: 'teal' };
    case 'COMPLETED':
      return { label: m.trips.statusCompleted, tone: 'gray' };
    case 'NO_SHOW':
      return { label: m.riding.statusNoShow, tone: 'gray' };
    case 'CANCELLED':
      return { label: m.trips.statusCancelled, tone: 'danger' };
    case 'EXPIRED':
      return { label: m.riding.statusExpired, tone: 'gray' };
    case 'REJECTED':
      return { label: m.riding.statusRejected, tone: 'gray' };
  }
}

/** `cancelReason` is a code when the ride itself was cancelled, and the passenger's own words otherwise: never shown. */
export function cancelledText({ cancelledBy, cancelReason }: Pick<Booking, 'cancelledBy' | 'cancelReason'>, m: Messages): string {
  if (cancelledBy === 'PASSENGER') return m.riding.cancelledByYou;
  if (cancelledBy === 'DRIVER' || cancelReason === 'DRIVER_CANCELLED') return m.riding.cancelledByDriver;
  if (cancelReason === 'RIDE_NOT_OPERATED') return m.follow.notRunTitle;
  if (cancelReason === 'RIDE_CANCELLED') return m.riding.cancelledRide;
  return m.riding.cancelledByUs;
}

export function stopsAwayText(count: number, m: Messages): string {
  return count === 0 ? m.join.nextStop : count === 1 ? m.join.stopAway : interpolate(m.join.stopsAway, { count });
}

/** Whether the free time is over: it ends `freeUntilMinutes` before the pickup. */
export function freeUntilText(pickupAt: string, minutes: number, now: Date, m: Messages, prefs: DisplayPrefs): string {
  const until = new Date(Date.parse(pickupAt) - minutes * 60_000);
  if (until <= now) return m.riding.freeOver;
  const time = formatTime(until, prefs);
  return interpolate(m.riding.freeUntil, { time: isoDateInAddis(until) === isoDateInAddis(now) ? time : `${formatDate(until, prefs)}, ${time}` });
}

export interface BookingRefusal {
  tone: 'warning' | 'danger';
  icon: IconName;
  title: string;
  body: string;
  /** Where to go on: other rides, the booking they already have, another try, or the stop instead of the block. */
  help: 'rides' | 'booking' | 'retry' | 'stop';
}

/**
 * Why there is no booking. `sent`: the booking itself failed, so without an answer it may exist. `asking`: the ride is
 * on its way, so it would only have been a request; the words never speak of a booking then.
 */
export function bookingRefusal(error: unknown, sent: boolean, m: Messages, asking = false): BookingRefusal {
  if (sent && outcomeUnknown(error)) {
    const [title, body] = asking ? [m.join.unknownTitle, m.join.unknownBody] : [m.riding.unknownTitle, m.riding.unknownBody];
    return { tone: 'warning', icon: 'wifiOff', title, body, help: 'retry' };
  }
  const code = error instanceof ApiError ? error.code : null;
  const detail = error instanceof ApiError ? error.problem.detail : undefined;
  const refusal = (title: string, body: string, help: BookingRefusal['help']): BookingRefusal => ({ tone: 'danger', icon: 'alert', title, body, help });
  switch (code) {
    case NETWORK_ERROR:
      return { tone: 'warning', icon: 'wifiOff', title: m.trips.offlineTitle, body: asking ? m.join.offlineBody : m.riding.offlineBody, help: 'retry' };
    case 'SEATS_UNAVAILABLE':
      return refusal(m.riding.fullTitle, detail ?? m.riding.fullBody, 'rides');
    // Also for a ride that left while its fare was on the screen.
    case 'PICKUP_NOT_REACHABLE':
      return refusal(m.join.tooLateTitle, m.join.tooLateBody, 'rides');
    case 'JOIN_REQUEST_CLOSED':
      return refusal(m.join.askedTitle, m.join.askedBody, 'booking');
    case 'BOOKING_CUTOFF_PASSED':
      return refusal(m.riding.cutoffTitle, m.riding.cutoffBody, 'rides');
    case 'RIDE_NOT_BOOKABLE':
    case 'NOT_FOUND':
      return refusal(m.riding.unavailableTitle, detail ?? m.riding.unavailableBody, 'rides');
    case 'DUPLICATE_ACTIVE_BOOKING':
      return refusal(m.riding.duplicateTitle, m.riding.duplicateBody, 'booking');
    case 'OVERLAPPING_BOOKING':
      return refusal(m.riding.overlapTitle, m.riding.overlapBody, 'booking');
    // Two others were quicker, the driver has set off, or the block is too far.
    case 'BLOCK_PICKUP_NOT_AVAILABLE':
      return refusal(m.riding.noBlockTitle, detail ?? m.riding.noBlockBody, 'stop');
    case 'INVALID_STOPS':
      return refusal(m.riding.stopsTitle, detail ?? m.riding.stopsBody, 'rides');
    // Never why: what a driver owes is nobody else's business.
    case 'CASH_NOT_AVAILABLE':
      return refusal(m.riding.driverPausedTitle, m.riding.driverPausedBody, 'rides');
    case 'PAYMENT_METHOD_NOT_ALLOWED':
      return refusal(m.riding.noCashTitle, m.riding.noCashBody, 'rides');
    case 'FARE_NOT_AVAILABLE':
      return refusal(m.riding.noFareTitle, m.riding.noFareBody, 'rides');
    case 'QUOTE_EXPIRED':
      return { tone: 'warning', icon: 'clock', title: m.riding.expiredTitle, body: m.riding.expiredBody, help: 'retry' };
    default:
      return refusal(asking ? m.join.refusedTitle : m.riding.refusedTitle, detail ?? driverErrorMessage(error, m), 'retry');
  }
}
