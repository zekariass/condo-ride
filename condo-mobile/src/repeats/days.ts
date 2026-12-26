/** Which days a repeating booking has, and which of them go when it is paused, ended or changed. */
import type { NewRepeat, Repeat, RepeatDay, RepeatPreview, RepeatProposal } from '@/api/repeat-types';
import { daysOf, maskOf } from '@/alerts/days';
import { weekdayOf } from '@/lib/addis-time';
import { sameMoney } from '@/riding/quote';

/** Null: every day the driver drives, until something is changed. */
export interface Chosen {
  days: number[] | null;
  /** Last day, `YYYY-MM-DD`. */
  until: string | null;
}

const covers = (mask: number, until: string | null | undefined, date: string) => daysOf(mask).includes(weekdayOf(date)) && (!until || date <= until);

export function chosenDays({ scheduleDays }: Pick<RepeatPreview, 'scheduleDays'>, chosen: Chosen): number[] {
  const driven = daysOf(scheduleDays);
  return chosen.days ? chosen.days.filter((day) => driven.includes(day)) : driven;
}

/** The preview has every day of the schedule. */
export function comingDays(preview: Pick<RepeatPreview, 'scheduleDays' | 'days'>, chosen: Chosen): RepeatDay[] {
  const mask = maskOf(chosenDays(preview, chosen));
  return preview.days.filter(({ date }) => covers(mask, chosen.until, date));
}

export const toBook = (days: RepeatDay[]) => days.filter(({ state }) => state === 'OPEN').length;

export function bodyOf(preview: RepeatPreview, chosen: Chosen): NewRepeat {
  return {
    scheduleId: preview.scheduleId,
    pickupPlaceId: preview.pickup.placeId,
    dropoffPlaceId: preview.dropoff.placeId,
    seats: preview.seats,
    daysOfWeek: maskOf(chosenDays(preview, chosen)),
    ...(chosen.until ? { validUntil: chosen.until } : {}),
    paymentMethod: 'CASH',
    agreedDepartureTime: preview.departureTime,
    agreedPayable: preview.payablePerDay,
  };
}

export interface Released {
  /** Cancelled along with it, without a fee. */
  cancelled: RepeatDay[];
  /** Too late to be free: still booked. */
  late: RepeatDay[];
  byHand: RepeatDay[];
}

/** What pausing or ending does to the days already booked; with `next`, what other days or another end do. */
export function released(days: RepeatDay[], next?: { daysOfWeek: number; validUntil: string | null }): Released {
  const gone = days.filter((day) => day.state === 'BOOKED' && !(next && covers(next.daysOfWeek, next.validUntil, day.date)));
  return {
    cancelled: gone.filter((day) => !day.byHand && day.freeToCancel),
    late: gone.filter((day) => !day.byHand && !day.freeToCancel),
    byHand: gone.filter((day) => day.byHand),
  };
}

export const nextBooked = ({ days }: Pick<Repeat, 'days'>) => days.find(({ state }) => state === 'BOOKED') ?? null;

/** What is different in what the driver offers now; null when nothing is. */
export function changedTerms({ departureTime, agreedPayable }: Pick<Repeat, 'departureTime' | 'agreedPayable'>, now: Pick<RepeatProposal, 'departureTime' | 'payablePerDay'>) {
  const time = departureTime !== now.departureTime;
  const price = !sameMoney(agreedPayable, now.payablePerDay);
  return time || price ? { time, price } : null;
}
