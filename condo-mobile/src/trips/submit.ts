/**
 * Publishing exactly once. One idempotency key belongs to one intent (this exact request): it is written to the phone
 * before the request leaves and used again until the server has given an answer, also after the app was closed. An
 * edited request is a new intent; before it is sent, the one whose outcome is unknown is looked up on the server.
 */
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DriverRide, NewRide, NewSchedule, Schedule } from '@/api/ride-types';
import { minutesOf } from '@/lib/addis-time';

import type { TripRequest } from './draft';

export interface Attempt {
  key: string;
  request: TripRequest;
}

export type Published = { kind: 'ride'; id: string } | { kind: 'schedule'; id: string };

export type Outcome =
  | { result: 'published'; trip: Published }
  /** An earlier try whose answer was lost had worked: nothing new was sent. */
  | { result: 'earlier'; trip: Published }
  /** `attempt` stays when the outcome is unknown and the same key has to be used again. */
  | { result: 'failed'; error: unknown; attempt: Attempt | null };

export interface SubmitPorts {
  newKey(): string;
  /** Durable: returns once it survives the app being closed. */
  remember(attempt: Attempt): void;
  send(attempt: Attempt): Promise<Published>;
  find(request: TripRequest): Promise<Published | null>;
}

/** The server may have acted: no answer, a failure on its side, or the first request is still running there. */
export function outcomeUnknown(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  return error.code === NETWORK_ERROR || error.code === 'REQUEST_IN_PROGRESS' || error.problem.status >= 500;
}

export function sameRequest(a: TripRequest, b: TripRequest): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

export async function submitTrip(request: TripRequest, pending: Attempt | null, ports: SubmitPorts): Promise<Outcome> {
  if (pending && !sameRequest(pending.request, request)) {
    try {
      const trip = await ports.find(pending.request);
      if (trip) return { result: 'earlier', trip };
    } catch (error) {
      return { result: 'failed', error, attempt: pending };
    }
  }
  const attempt = pending && sameRequest(pending.request, request) ? pending : { key: ports.newKey(), request };
  ports.remember(attempt);
  try {
    return { result: 'published', trip: await ports.send(attempt) };
  } catch (error) {
    // A refusal is an answer: the server would repeat it for this key, so the next try needs a new one.
    return { result: 'failed', error, attempt: outcomeUnknown(error) ? attempt : null };
  }
}

/** The trip a request made. A driver cannot have two at the same time, so these fields identify it. */
export function findRide(rides: DriverRide[], body: NewRide): DriverRide | undefined {
  return rides.find(
    (ride) =>
      ride.status !== 'CANCELLED' &&
      ride.routeVersionId === body.routeVersionId &&
      ride.vehicle.id === body.vehicleId &&
      Date.parse(ride.departureAt) === Date.parse(body.departureAt),
  );
}

export function findSchedule(schedules: Schedule[], body: NewSchedule): Schedule | undefined {
  return schedules.find(
    (schedule) =>
      schedule.status !== 'ENDED' &&
      schedule.routeVersionId === body.routeVersionId &&
      schedule.vehicle.id === body.vehicleId &&
      minutesOf(schedule.departureTime) === minutesOf(body.departureTime) &&
      [...schedule.daysOfWeek].sort().join() === [...body.daysOfWeek].sort().join(),
  );
}
