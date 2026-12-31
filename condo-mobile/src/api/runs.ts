/** Endpoints for running a ride (API specification §2.5, §3.7, §3.8, §3.11). */
import { useQuery } from '@tanstack/react-query';

import { learnServerTime } from '@/running/clock';

import { api, unwrap } from './client';
import { rideKeys } from './rides';
import type { JoinRequest, LocationPoint, RunEvent } from './run-types';

const at = (id: string) => ({ path: { id } });
const once = (id: string, key: string) => ({ path: { id }, header: { 'Idempotency-Key': key } });

export const runApi = {
  ride: (id: string) => unwrap(api.GET('/v1/driver/rides/{id}', { params: at(id) })),
  manifest: (id: string) => unwrap(api.GET('/v1/driver/rides/{id}/manifest', { params: at(id) })),
  live: (id: string) => unwrap(api.GET('/v1/rides/{id}/live', { params: at(id) })),
  events: (id: string, events: RunEvent[]) =>
    unwrap(api.POST('/v1/driver/rides/{id}/events', { params: at(id), body: { events } })),

  ready: (id: string, key: string) => unwrap(api.POST('/v1/driver/rides/{id}/ready', { params: once(id, key) })),
  start: (id: string, key: string, deviceRecordedAt: string) =>
    unwrap(api.POST('/v1/driver/rides/{id}/start', { params: once(id, key), body: { deviceRecordedAt } })),
  complete: (id: string, key: string, deviceRecordedAt: string) =>
    unwrap(api.POST('/v1/driver/rides/{id}/complete', { params: once(id, key), body: { deviceRecordedAt } })),
  operateAnyway: (id: string, key: string) =>
    unwrap(api.POST('/v1/driver/rides/{id}/operate-anyway', { params: once(id, key) })),

  requests: (id: string) => unwrap(api.GET('/v1/driver/rides/{id}/requests', { params: at(id) })),
  accept: (bookingId: string, key: string) =>
    unwrap(api.POST('/v1/driver/bookings/{id}/accept', { params: once(bookingId, key) })),
  reject: (bookingId: string, key: string) =>
    unwrap(api.POST('/v1/driver/bookings/{id}/reject', { params: once(bookingId, key), body: {} })),

  locations: (rideId: string, points: LocationPoint[]) =>
    unwrap(api.POST('/v1/driver/locations', { body: { rideId, points } })),
};

/** Under the driver's rides, so that everything that reads those again reads the running one too. */
export const runKeys = {
  run: (id: string) => [...rideKeys.rides, 'run', id] as const,
  requests: (id: string) => ['driver', 'requests', id] as const,
};

const REQUEST_POLL_MS = 5_000;

export function useJoinRequests(rideId: string, enabled: boolean) {
  return useQuery({
    queryKey: runKeys.requests(rideId),
    queryFn: async (): Promise<JoinRequest[]> => {
      const { items, serverTime } = await runApi.requests(rideId);
      // The countdown is by the server's clock, not by this phone's.
      learnServerTime(serverTime);
      return items;
    },
    enabled,
    staleTime: 0,
    // The next poll is the retry.
    retry: false,
    // As often with low data: a passenger waits for the answer.
    refetchInterval: REQUEST_POLL_MS,
    refetchOnWindowFocus: true,
  });
}
