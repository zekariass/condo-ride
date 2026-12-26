/** Repeating bookings in words: days, states, why one stopped and what went wrong. */
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Repeat, RepeatDay } from '@/api/repeat-types';
import { daysOf } from '@/alerts/days';
import { driverErrorMessage, listOf } from '@/driver/texts';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatMoney, type DisplayPrefs } from '@/lib/format';
import { outcomeUnknown } from '@/trips/submit';
import { daysText, fullDay, scheduleStatus, timeText } from '@/trips/texts';

import { changedTerms, nextBooked, type Released } from './days';

export type Tone = 'teal' | 'success' | 'gray' | 'amber';

/** "Mon–Fri · 07:30": when they get on. Only the days while another time is offered, or when no ride serves the stop. */
export function whenText(repeat: Pick<Repeat, 'daysOfWeek' | 'pickup' | 'proposal'>, m: Messages, prefs: DisplayPrefs): string {
  const days = daysText(daysOf(repeat.daysOfWeek), m, prefs.language);
  return repeat.proposal || !repeat.pickup.time ? days : `${days} · ${timeText(repeat.pickup.time, prefs)}`;
}

/** The last day it can book: the passenger's own, or that of the driver's schedule when it comes first. */
export function lastDayOf({ validUntil, scheduleValidUntil }: Pick<Repeat, 'validUntil' | 'scheduleValidUntil'>): string | null {
  const days = [validUntil, scheduleValidUntil].filter((day) => day != null).sort();
  return days[0] ?? null;
}

export const untilText = (until: string | null | undefined, m: Messages, prefs: DisplayPrefs) =>
  until ? interpolate(m.repeat.untilDay, { day: fullDay(until, prefs) }) : m.repeat.untilStopped;

export const repeatStatus = (status: Repeat['status'], m: Messages) => scheduleStatus(status, m);

export function bookLabel(count: number, m: Messages): string {
  if (count === 0) return m.repeat.title;
  return count === 1 ? m.repeat.bookOne : interpolate(m.repeat.book, { count });
}

/** Why a day has no seat, other than that it is full. */
function missedText({ reason }: Pick<RepeatDay, 'reason'>, m: Messages): string {
  switch (reason) {
    case 'OVERLAPPING_BOOKING':
      return m.riding.overlapTitle;
    case 'OTHER_TIME':
      return m.repeat.otherTime;
    case 'CASH_NOT_AVAILABLE':
      return m.repeat.noCash;
    default:
      return m.repeat.notAvailable;
  }
}

/** Before repeating: what would happen with this day. */
export function offeredDay(day: RepeatDay, time: string, m: Messages): { label: string; tone: Tone; detail: string } {
  switch (day.state) {
    case 'OPEN':
      return { label: m.repeat.seatFree, tone: 'success', detail: time };
    case 'BOOKED':
      return { label: m.repeat.haveSeat, tone: 'teal', detail: time };
    case 'SKIPPED':
      return { label: m.repeat.skipped, tone: 'gray', detail: time };
    case 'MISSED':
      return day.reason === 'FULL' ? { label: m.repeat.full, tone: 'amber', detail: time } : { label: m.repeat.notBooked, tone: 'amber', detail: missedText(day, m) };
  }
}

export function repeatedDay(day: RepeatDay, m: Messages): { label: string; tone: Tone; detail: string } {
  switch (day.state) {
    case 'BOOKED':
      return { label: m.repeat.booked, tone: 'success', detail: [day.bookingCode, day.byHand ? m.repeat.byHand : null].filter(Boolean).join(' · ') };
    case 'OPEN':
      return { label: m.repeat.soon, tone: 'gray', detail: m.repeat.soonHelp };
    case 'SKIPPED':
      return { label: m.repeat.skipped, tone: 'gray', detail: m.repeat.skippedHelp };
    case 'MISSED':
      return day.reason === 'FULL' ? { label: m.repeat.full, tone: 'amber', detail: m.repeat.fullHelp } : { label: m.repeat.notBooked, tone: 'amber', detail: missedText(day, m) };
  }
}

/** Why it does not book new days, and what that means for the ones there are. Null while it runs. */
export function stoppedText(repeat: Pick<Repeat, 'status' | 'pauseReason' | 'endReason' | 'days'>, m: Messages): { title: string; body: string; tone: 'warning' | 'info' } | null {
  if (repeat.status === 'ACTIVE') return null;
  const stay = nextBooked(repeat) ? ` ${m.repeat.stay}` : '';
  if (repeat.status === 'ENDED') {
    const [title, body] =
      repeat.endReason === 'DRIVER' ? [m.repeat.endedDriver, m.repeat.endedDriverBody] : repeat.endReason === 'EXPIRED' ? [m.repeat.endedOver, m.repeat.endedOverBody] : [m.repeat.endedYou, m.repeat.endedYouBody];
    return { title, body: body + stay, tone: repeat.endReason === 'DRIVER' ? 'warning' : 'info' };
  }
  switch (repeat.pauseReason) {
    case 'TIME_CHANGED':
      return { title: m.repeat.timeChanged, body: m.repeat.changedBody + stay, tone: 'warning' };
    case 'FARE_CHANGED':
      return { title: m.repeat.fareChanged, body: m.repeat.changedBody + stay, tone: 'warning' };
    case 'NO_SHOWS':
      return { title: m.repeat.noShows, body: m.repeat.noShowsBody + stay, tone: 'warning' };
    default:
      return { title: m.repeat.pausedYou, body: m.repeat.pausedYouBody + stay, tone: 'info' };
  }
}

/** The last line of a card in My rides. */
export function cardLine(repeat: Pick<Repeat, 'status' | 'pauseReason' | 'days'>, m: Messages, prefs: DisplayPrefs): { text: string; attention: boolean } {
  if (repeat.status === 'PAUSED') {
    if (repeat.pauseReason === 'TIME_CHANGED') return { text: m.repeat.lookTime, attention: true };
    if (repeat.pauseReason === 'FARE_CHANGED') return { text: m.repeat.lookFare, attention: true };
    if (repeat.pauseReason === 'NO_SHOWS') return { text: m.repeat.lookNoShows, attention: true };
    return { text: m.repeat.lookPaused, attention: false };
  }
  const next = nextBooked(repeat);
  return { text: next ? interpolate(m.repeat.next, { day: fullDay(next.date, prefs) }) : m.repeat.nextNone, attention: false };
}

/** "Go on at 07:15 for ETB 50": says what is new, so that pressing it agrees to it. */
export function goOnLabel(repeat: Pick<Repeat, 'departureTime' | 'agreedPayable' | 'proposal'>, m: Messages, prefs: DisplayPrefs): string {
  const { proposal } = repeat;
  const changed = proposal && changedTerms(repeat, proposal);
  if (!changed) return m.repeat.goOn;
  const values = { time: timeText(proposal.pickupTime ?? proposal.departureTime, prefs), amount: formatMoney(proposal.payablePerDay, prefs.language) };
  return interpolate(changed.time ? (changed.price ? m.repeat.goOnBoth : m.repeat.goOnAt) : m.repeat.goOnFor, values);
}

/** What happens to the booked days, for pausing, ending or changing. Null when there are none. */
export function releasedText({ cancelled }: Released, m: Messages): string | null {
  if (cancelled.length === 0) return null;
  return cancelled.length === 1 ? m.repeat.cancelsOne : interpolate(m.repeat.cancels, { count: cancelled.length });
}

/** The days that stay, each kind with its own reason. */
export function stayingTexts({ late, byHand }: Released, m: Messages, prefs: DisplayPrefs): { title: string; body: string }[] {
  const title = (days: RepeatDay[]) =>
    interpolate(days.length === 1 ? m.repeat.staysOne : m.repeat.staysMany, { day: listOf(days.map(({ date }) => fullDay(date, prefs)), prefs.language) });
  return [
    ...(late.length > 0 ? [{ title: title(late), body: late.length === 1 ? m.repeat.lateOne : m.repeat.lateMany }] : []),
    ...(byHand.length > 0 ? [{ title: title(byHand), body: byHand.length === 1 ? m.repeat.ownOne : m.repeat.ownMany }] : []),
  ];
}

/** Why a change was not made. The screen shows the state of now by then. */
export function changeProblem(error: unknown, what: 'skip' | 'change', m: Messages): string {
  const code = error instanceof ApiError ? error.code : null;
  if (code === NETWORK_ERROR) return m.repeat.offline;
  if (outcomeUnknown(error)) return m.repeat.unknown;
  if (code === 'PRECONDITION_FAILED') return m.repeat.changedElsewhere;
  if (code === 'QUOTE_CHANGED') return m.repeat.changedAgain;
  if (code === 'INVALID_STATE' && what === 'skip') return m.repeat.skipLate;
  return driverErrorMessage(error, m);
}

export interface StartProblem {
  tone: 'warning' | 'danger';
  title: string;
  body: string;
  help: 'retry' | 'rides';
}

/** Why nothing repeats. `sent`: without an answer it may have been started. */
export function startProblem(error: unknown, sent: boolean, m: Messages): StartProblem {
  if (sent && outcomeUnknown(error)) return { tone: 'warning', title: m.repeat.unknownTitle, body: m.repeat.unknownBody, help: 'retry' };
  const { code, problem } = error instanceof ApiError ? error : { code: null, problem: undefined };
  switch (code) {
    case NETWORK_ERROR:
      return { tone: 'warning', title: m.trips.offlineTitle, body: m.riding.offlineBody, help: 'retry' };
    case 'INVALID_STATE':
    case 'NOT_FOUND':
      return { tone: 'danger', title: m.repeat.noSchedule, body: m.repeat.noScheduleBody, help: 'rides' };
    case 'RIDE_NOT_BOOKABLE':
      return { tone: 'danger', title: m.riding.ownTitle, body: m.riding.ownBody, help: 'rides' };
    case 'INVALID_STOPS':
      return { tone: 'danger', title: m.riding.stopsTitle, body: problem?.detail ?? m.riding.stopsBody, help: 'rides' };
    default:
      return { tone: 'danger', title: m.repeat.refused, body: problem?.detail ?? driverErrorMessage(error, m), help: 'retry' };
  }
}
