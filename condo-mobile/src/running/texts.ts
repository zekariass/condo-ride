/** Riders, refusals and times of a running trip in words. */
import type { ManifestPassenger } from '@/api/run-types';
import type { CodeCheck } from './boarding';
import type { StoredAction } from './store';
import type { RunStop } from './view';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatMoney, formatTime, type DisplayPrefs } from '@/lib/format';
import { nameOf } from '@/trips/texts';

export function riderName(rider: { firstName?: string | null; code?: string }, m: Messages): string {
  return rider.firstName ?? (rider.code ? interpolate(m.run.riderCode, { code: rider.code }) : m.run.rider);
}

export function seatsText(count: number, m: Messages): string {
  return count === 1 ? m.run.seatOne : interpolate(m.trips.seatCount, { count });
}

/** "1 seat · ETB 45 in cash" */
export function seatsAndFare(rider: Pick<ManifestPassenger, 'seats' | 'payable' | 'paymentMethod'>, m: Messages, prefs: DisplayPrefs): string {
  const pay =
    rider.paymentMethod === 'CASH' ? interpolate(m.run.inCash, { amount: formatMoney(rider.payable, prefs.language) }) : m.run.paidInApp;
  return `${seatsText(rider.seats, m)} · ${pay}`;
}

/** "Doorstep · Blk 14 · 7:26": where and when somebody waits who does not come to the stop. */
export function doorstepText(rider: Pick<ManifestPassenger, 'blockPickup' | 'pickupAt'>, m: Messages, prefs: DisplayPrefs): string | null {
  return rider.blockPickup ? interpolate(m.run.doorstepAt, { block: rider.blockPickup.label, time: formatTime(rider.pickupAt, prefs) }) : null;
}

export function minutesText(minutes: number, m: Messages): string {
  return minutes < 1 ? m.run.now : interpolate(m.trips.minutes, { count: minutes });
}

/** Whole minutes until an instant; 0 for less than half a minute or the past. */
export const minutesTo = (instant: string, now: number) => Math.max(0, Math.round((Date.parse(instant) - now) / 60_000));

export function checkMessage(check: Exclude<CodeCheck, { result: 'ok' | 'several' }>, stops: RunStop[], m: Messages, prefs: DisplayPrefs): string {
  switch (check.result) {
    case 'invalid':
      return m.run.codeWrong;
    case 'expired':
      return m.run.codeExpired;
    case 'otherTrip':
      return m.run.codeOtherTrip;
    case 'unknown':
      return m.run.codeUnknown;
    case 'alreadyDone':
      return interpolate(check.passenger.status === 'NO_SHOW' ? m.run.codeNoShow : m.run.codeAlready, { name: riderName(check.passenger, m) });
    case 'wrongStop': {
      const stop = stops.find((s) => s.seq === check.passenger.pickupSeq);
      return interpolate(m.run.codeWrongStop, { name: riderName(check.passenger, m), stop: stop ? nameOf(stop, prefs.language) : '' });
    }
  }
}

function actionName(action: StoredAction, m: Messages): string {
  switch (action.type) {
    case 'READY':
      return m.run.didReady;
    case 'START':
      return m.run.didStart;
    case 'COMPLETE':
      return m.run.didComplete;
    case 'ARRIVED_AT_STOP':
      return m.run.didArrive;
    case 'DEPARTED_STOP':
      return m.run.didDepart;
    case 'BOARDED':
      return m.run.didBoard;
    case 'NO_SHOW':
      return m.run.didNoShow;
    case 'CASH_COLLECTED':
    case 'CASH_NOT_COLLECTED':
      return m.run.didCash;
    case 'DROPPED_OFF':
      return m.run.didDropOff;
  }
}

/** What was refused, and what the driver can do now. */
export function refusalText(action: StoredAction, rider: string | null, m: Messages, prefs: DisplayPrefs): { title: string; body: string } {
  const what = `${actionName(action, m)} · ${formatTime(action.at, prefs)}`;
  const title = interpolate(m.run.refused, { what: rider ? `${rider}: ${what}` : what });
  switch (action.code) {
    case 'CODE_INVALID':
      return { title, body: m.run.whyCode };
    case 'GRACE_NOT_OVER':
      return { title, body: m.run.whyGrace };
    case 'CASH_AMOUNT_MISMATCH':
      return { title, body: m.run.whyAmount };
    case 'CASH_NOT_RECORDED':
      return { title, body: m.run.whyCashFirst };
    case 'TIMESTAMP_IMPLAUSIBLE':
      return { title, body: m.run.whyClock };
    case 'VALIDATION_FAILED':
      return { title, body: m.run.whyInvalid };
    case 'NOT_FOUND':
      return { title, body: m.run.whyGone };
    case 'BOOKINGS_UNRESOLVED':
      return { title, body: action.type === 'START' ? m.run.whyUnresolvedStart : m.run.whyUnresolved };
    case 'DRIVER_NOT_ELIGIBLE':
    case 'VEHICLE_NOT_APPROVED':
    case 'DOCUMENT_EXPIRED':
      return { title, body: m.trips.eligibleBody };
    default:
      return { title, body: m.run.whyState };
  }
}
