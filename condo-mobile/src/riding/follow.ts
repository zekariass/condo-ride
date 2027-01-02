/**
 * Following a booked ride (P09, P10): where the vehicle is between the stops and what the passenger does now, in words
 * and on the line of stops; the map draws the position itself. What is not known for certain is marked: a position turns old after a minute, also when it is this phone that has lost its connection.
 */
import type { Booking } from '@/api/booking-types';
import type { LiveStop, RideLive } from '@/api/run-types';
import { usualWait } from '@/running/timing';

import { payState } from './paying';

const MINUTE = 60_000;
/** As the server's `stale`. */
export const OLD_AFTER_MS = MINUTE;
/** The driver can set off, and the position be shared, from an hour before departure. */
const FOLLOW_BEFORE_MS = 60 * MINUTE;
/** Less than this is not called late. */
const LATE_FROM_MINUTES = 3;
const FOLLOW_POLL_MS = 15_000;
const ANSWER_POLL_MS = 4_000;

type Followed = Pick<Booking, 'status' | 'participationType' | 'pickup' | 'blockPickup' | 'dropoff' | 'ride' | 'enRoute'>;

const RUNNING: readonly string[] = ['READY_TO_DEPART', 'IN_PROGRESS'];
const ENDED: readonly string[] = ['COMPLETED', 'CANCELLED', 'NOT_OPERATED'];

export type Phase =
  /** The driver has not set off yet. */
  | 'ahead'
  | 'coming'
  /** The vehicle stands at the pickup stop. */
  | 'waiting'
  /** It has left the pickup stop, and the passenger is not checked in. */
  | 'left'
  | 'aboard'
  /** The ride is over; the booking says so with the next answer. */
  | 'ending';

export interface Follow {
  phase: Phase;
  /** Expected at the pickup stop, or at the passenger's block before it, or at the drop-off once on board. */
  at: string;
  minutes: number;
  /** An estimate without a fresh position, or from an answer that is old by now. */
  approximate: boolean;
  /** The expected time has passed and nothing says where the vehicle is. */
  overdue: boolean;
  /** The vehicle is at the block this long before the stop; 0 without a pickup there, and while it is not known. */
  earlierMs: number;
  /** Against the time booked; 0 when it is not worth saying. */
  lateMinutes: number;
  /** While it waits at the pickup stop. */
  waitsUntil: string | null;
  /** How long the driver waits after arriving (or after the planned time, if that is later). */
  graceMinutes: number;
  /** Stops before the pickup that are still ahead of the vehicle. */
  stopsAway: number | null;
  next: LiveStop | null;
  /** From where they get on to where they get off. */
  stops: LiveStop[];
  /** On the line: at a stop (`share` 0) or part of the way to the one after it; `afterSeq` null = before the first stop. */
  vehicle: { afterSeq: number | null; share: number; old: boolean } | null;
  positionAt: string | null;
  positionOld: boolean;
  positionAgeMinutes: number;
}

export function followable(booking: Pick<Booking, 'status' | 'ride'>, now: number): boolean {
  if (booking.status === 'BOARDED') return true;
  return booking.status === 'CONFIRMED' && (RUNNING.includes(booking.ride.status) || Date.parse(booking.ride.departureAt) - now < FOLLOW_BEFORE_MS);
}

/** How often to read a booking again: the driver's answer, the payment, boarding and the end of the ride come without a tap here. */
export function bookingPollMs(booking: Pick<Booking, 'status' | 'ride' | 'pickup' | 'paymentMethod' | 'paymentStatus' | 'refund'> | undefined, now: number): number | false {
  if (!booking) return false;
  if (booking.status === 'PENDING_DRIVER_APPROVAL' || booking.status === 'HELD') return ANSWER_POLL_MS;
  // Money that arrives late still books the seat, or goes back.
  if (payState(booking) === 'notPaid') return Date.parse(booking.pickup.at) > now ? FOLLOW_POLL_MS : false;
  return followable(booking, now) ? FOLLOW_POLL_MS : false;
}

interface Point {
  lat: number;
  lng: number;
}

/** Good enough to compare two short distances in one city. */
function distance(a: Point, b: Point): number {
  const east = (b.lng - a.lng) * Math.cos((((a.lat + b.lat) / 2) * Math.PI) / 180);
  return Math.hypot(b.lat - a.lat, east);
}

const behind = (stop: LiveStop) => stop.passed || !!stop.departedAt;
const standing = (stop: LiveStop) => !behind(stop) && !!stop.arrivedAt;

export function followRide(booking: Followed, live: RideLive | undefined, now: number): Follow {
  const all = live?.stops ?? [];
  const answerOld = !live || now - Date.parse(live.serverTime) > OLD_AFTER_MS;
  const position = live?.position ?? null;
  const positionOld = !!position && (position.stale || now - Date.parse(position.recordedAt) > OLD_AFTER_MS);

  const pickup = all.find((stop) => stop.seq === booking.pickup.seq);
  const dropoff = all.find((stop) => stop.seq === booking.dropoff.seq);
  const status = live?.status ?? booking.ride.status;
  const aboard = booking.status === 'BOARDED';
  const phase: Phase = ENDED.includes(status)
    ? 'ending'
    : aboard
      ? 'aboard'
      : pickup && behind(pickup)
        ? 'left'
        : pickup && standing(pickup)
          ? 'waiting'
          : RUNNING.includes(status)
            ? 'coming'
            : 'ahead';

  const target = aboard ? dropoff : pickup;
  const planned = aboard ? booking.dropoff.at : booking.pickup.at;
  // The server's estimate is for the stop.
  const earlierMs = booking.blockPickup && pickup ? Math.max(0, Date.parse(pickup.plannedAt) - Date.parse(booking.pickup.at)) : 0;
  const eta = target?.eta && !aboard ? new Date(Date.parse(target.eta) - earlierMs).toISOString() : target?.eta;
  const at = target?.arrivedAt ?? eta ?? (aboard ? null : booking.enRoute?.estimatedPickupAt) ?? planned;
  const approximate = !target?.arrivedAt && (answerOld || !position || positionOld || !target?.eta || target.approximate);
  const left = Date.parse(at) - now;
  const overdue = approximate && left < -MINUTE;
  // Past the expected time the lateness goes on growing.
  const late = Math.floor((Math.max(Date.parse(at), overdue ? now : 0) - Date.parse(planned)) / MINUTE);

  const reached = all.findLastIndex((stop) => behind(stop) || standing(stop));
  const last = all.findIndex((stop) => stop.seq === booking.dropoff.seq);
  const next = all[reached + 1] ?? null;

  return {
    phase,
    at,
    minutes: Math.max(0, Math.round(left / MINUTE)),
    approximate,
    overdue,
    earlierMs,
    lateMinutes: phase !== 'ahead' && late >= LATE_FROM_MINUTES ? late : phase === 'ahead' && overdue ? Math.max(late, 1) : 0,
    waitsUntil: (phase === 'waiting' && pickup?.waitsUntil) || null,
    graceMinutes: live?.waitMinutes ?? usualWait(booking.ride.vehicle.categoryCode),
    stopsAway: pickup && !behind(pickup) && !standing(pickup) ? all.filter((stop) => stop.seq < pickup.seq && !behind(stop)).length : null,
    next,
    stops: last < 0 ? [] : all.slice(Math.max(0, all.findIndex((stop) => stop.seq === booking.pickup.seq)), last + 1),
    vehicle: vehicleOn(all, reached, position, positionOld),
    positionAt: position?.recordedAt ?? null,
    positionOld,
    positionAgeMinutes: position ? Math.max(1, Math.round((now - Date.parse(position.recordedAt)) / MINUTE)) : 0,
  };
}

/** As many as fit side by side: from the last one behind on, and always where they get off. */
export function shownStops(stops: LiveStop[], most = 5): LiveStop[] {
  if (stops.length <= most) return stops;
  const start = Math.max(0, Math.min(stops.findLastIndex(behind), stops.length - most));
  return [...stops.slice(start, start + most - 1), stops[stops.length - 1]];
}

/** How much of the time from setting off to the pickup stop is over, 0–1; null when that says nothing. */
export function approach(view: Pick<Follow, 'phase' | 'at' | 'overdue'>, startedAt: string | null | undefined, now: number): number | null {
  if (view.phase !== 'coming' || view.overdue || !startedAt) return null;
  const [from, to] = [Date.parse(startedAt), Date.parse(view.at)];
  return to > from ? Math.min(1, Math.max(0.04, (now - from) / (to - from))) : 1;
}

export const isBehind = (stop: LiveStop) => behind(stop);

function vehicleOn(stops: LiveStop[], reached: number, position: Point | null, old: boolean): Follow['vehicle'] {
  const here = stops[reached];
  // The driver said so; that stays true without a position.
  if (here && standing(here)) return { afterSeq: here.seq, share: 0, old: false };
  if (!position) return null;
  const next = stops[reached + 1];
  if (!here || !next) return next ? { afterSeq: null, share: 0, old } : null;
  const [gone, togo] = [distance(here.location, position), distance(position, next.location)];
  const share = gone + togo > 0 ? gone / (gone + togo) : 0.5;
  // Never drawn on a stop it has not been recorded at.
  return { afterSeq: here.seq, share: Math.min(0.85, Math.max(0.15, share)), old };
}
