/** What the trips screens show, worked out from the server's rides and schedules. */
import type { DriverRide, RideStatus, Schedule } from '@/api/ride-types';
import { isoDateInAddis } from '@/lib/format';

import { BUFFER_MINUTES } from './draft';

const NOT_STARTED: readonly RideStatus[] = ['PUBLISHED', 'READY_TO_DEPART'];
const AHEAD: readonly RideStatus[] = [...NOT_STARTED, 'IN_PROGRESS'];

/** The server refuses once the trip has started. */
export function canCancel(ride: Pick<DriverRide, 'status'>): boolean {
  return NOT_STARTED.includes(ride.status);
}

/** From an hour before departure the trip is run, not planned (the server lets a driver set off from then). */
export function isTimeToRun(ride: Pick<DriverRide, 'status' | 'departureAt'>, now: Date): boolean {
  if (ride.status === 'READY_TO_DEPART' || ride.status === 'IN_PROGRESS') return true;
  return ride.status === 'PUBLISHED' && minutesUntil(ride.departureAt, now) <= 60;
}

/** Trips still to drive, soonest first. */
export function tripsAhead(rides: DriverRide[]): DriverRide[] {
  return rides
    .filter((ride) => AHEAD.includes(ride.status))
    .sort((a, b) => Date.parse(a.departureAt) - Date.parse(b.departureAt));
}

export function groupByDay(rides: DriverRide[]): { day: string; rides: DriverRide[] }[] {
  const groups: { day: string; rides: DriverRide[] }[] = [];
  for (const ride of rides) {
    const day = isoDateInAddis(ride.departureAt);
    const last = groups[groups.length - 1];
    if (last?.day === day) last.rides.push(ride);
    else groups.push({ day, rides: [ride] });
  }
  return groups;
}

/** The driver's other trip that a refused departure runs into, buffer included. */
export function conflictingRide(rides: DriverRide[], departureAt: string, arrivalAt: string): DriverRide | undefined {
  const buffer = BUFFER_MINUTES * 60_000;
  const start = Date.parse(departureAt);
  const end = Date.parse(arrivalAt) + buffer;
  return tripsAhead(rides).find((ride) => Date.parse(ride.departureAt) < end && start < Date.parse(ride.arrivalAt) + buffer);
}

/** Seats taken when leaving each stop; undefined at the last one. */
export function bookedAfter(ride: DriverRide, seq: number): { seats: number; to: string } | undefined {
  const segment = ride.segments.find((s) => s.startSeq === seq);
  const to = ride.stops.find((stop) => stop.seq === segment?.endSeq);
  return segment && to ? { seats: segment.seatsReserved, to: to.placeId } : undefined;
}

export function minutesUntil(instant: string, now: Date): number {
  return Math.ceil((Date.parse(instant) - now.getTime()) / 60_000);
}

/** Consecutive weekdays from three on become a range: [1,2,3,4,5,7] → [[1,5],[7,7]]. */
export function weekdayRanges(days: number[]): [number, number][] {
  const ranges: [number, number][] = [];
  for (const day of [...days].sort((a, b) => a - b)) {
    const last = ranges[ranges.length - 1];
    if (last && last[1] === day - 1) last[1] = day;
    else ranges.push([day, day]);
  }
  return ranges.flatMap(([from, to]): [number, number][] => (to === from + 1 ? [[from, from], [to, to]] : [[from, to]]));
}

/** Active first, then paused; ended ones are not listed. */
export function listedSchedules(schedules: Schedule[]): Schedule[] {
  const alive = schedules.filter((schedule) => schedule.status !== 'ENDED');
  return [...alive.filter((s) => s.status === 'ACTIVE'), ...alive.filter((s) => s.status === 'PAUSED')];
}
