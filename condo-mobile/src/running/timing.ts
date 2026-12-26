/** Clocks of a ride: when a driver may leave, how long to wait and how long a request stays open. */
import type { RunRide } from '@/api/run-types';

const MINUTE = 60_000;
/** The server's defaults (`condoride.ride.run`); used while it cannot be asked. */
export const READY_BEFORE_MS = 60 * MINUTE;
export const START_BEFORE_MS = 10 * MINUTE;
const WAIT_MINUTES = 3;
const WAIT_MINUTES_MINIBUS = 5;

/** Staff can change it, so it comes with the live ride (`waitMinutes`); this is for before that has been read. */
export function usualWait(categoryCode: string): number {
  return categoryCode === 'MINIBUS' ? WAIT_MINUTES_MINIBUS : WAIT_MINUTES;
}

/** From when a missing rider may be marked: after the grace period, never counted from before the planned departure. */
export function waitsUntil(arrivedAt: string, plannedDepartureAt: string, waitMinutes: number): number {
  return Math.max(Date.parse(arrivedAt), Date.parse(plannedDepartureAt)) + waitMinutes * MINUTE;
}

export const readyFrom = (ride: Pick<RunRide, 'departureAt'>) => Date.parse(ride.departureAt) - READY_BEFORE_MS;
export const startFrom = (ride: Pick<RunRide, 'departureAt'>) => Date.parse(ride.departureAt) - START_BEFORE_MS;

export function secondsLeft(until: number | string, now: number): number {
  const end = typeof until === 'string' ? Date.parse(until) : until;
  return Math.max(0, Math.ceil((end - now) / 1000));
}

/** "1:24" */
export function clockText(seconds: number): string {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

/** 1 = the whole wait is ahead, 0 = over. More than the grace period (an early arrival) shows as full. */
export function graceShare(until: number, now: number, waitMinutes: number): number {
  return Math.min(1, Math.max(0, (until - now) / (waitMinutes * MINUTE)));
}
