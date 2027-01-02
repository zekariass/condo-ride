/** The driver's trips, repeating trips and the earnings estimate (API specification §2.5; M3a contract, "Rides"). */
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';

import { api, unwrap } from './client';
import { optimistically } from './optimistic';
import { queryClient } from './queries';
import type { DriverAvailability, DriverRide, NewRide, NewSchedule, RideDraft, SchedulePatch } from './ride-types';

const PAGE = 50;
const MAX_PAGES = 10;

const idempotent = (key: string) => ({ 'Idempotency-Key': key });

export const rideApi = {
  routes: () => unwrap(api.GET('/v1/routes')),
  estimate: (body: RideDraft) => unwrap(api.POST('/v1/driver/earnings/estimate', { body })),

  page: (scope: 'upcoming' | 'past', cursor?: string) =>
    unwrap(api.GET('/v1/driver/rides', { params: { query: { scope, limit: PAGE, ...(cursor ? { cursor } : {}) } } })),

  /** All of them, soonest first: there are at most a few weeks of trips ahead. */
  async upcoming(): Promise<DriverRide[]> {
    const rides: DriverRide[] = [];
    let cursor: string | undefined;
    for (let i = 0; i < MAX_PAGES; i++) {
      const page = await rideApi.page('upcoming', cursor);
      rides.push(...page.items);
      cursor = page.nextCursor ?? undefined;
      if (!cursor) break;
    }
    return rides;
  },

  ride: (id: string) => unwrap(api.GET('/v1/driver/rides/{id}', { params: { path: { id } } })),
  publish: (body: NewRide, key: string) =>
    unwrap(api.POST('/v1/driver/rides', { params: { header: idempotent(key) }, body })),
  cancel: (id: string, reason: string, key: string) =>
    unwrap(
      api.POST('/v1/driver/rides/{id}/cancel', { params: { path: { id }, header: idempotent(key) }, body: { reason } }),
    ),

  /** What the platform has switched on: riders pay online, or in cash where the driver agrees to it. */
  paymentWays: () => unwrap(api.GET('/v1/driver/payment-ways')),
  blockPickup: () => unwrap(api.GET('/v1/driver/block-pickup')),

  /** Peak hours that lack seats and at which the driver is free, the best one first. */
  demand: () => unwrap(api.GET('/v1/driver/demand')),

  availability: () => unwrap(api.GET('/v1/driver/availability')),
  setAvailability: (online: boolean) => unwrap(api.PUT('/v1/driver/availability', { body: { online } })),

  schedules: () => unwrap(api.GET('/v1/driver/recurring-schedules')),
  schedule: (id: string) => unwrap(api.GET('/v1/driver/recurring-schedules/{id}', { params: { path: { id } } })),
  createSchedule: (body: NewSchedule, key: string) =>
    unwrap(api.POST('/v1/driver/recurring-schedules', { params: { header: idempotent(key) }, body })),
  updateSchedule: (id: string, body: SchedulePatch) =>
    unwrap(api.PATCH('/v1/driver/recurring-schedules/{id}', { params: { path: { id } }, body })),
};

export const rideKeys = {
  /** Routes are public data, but kept with the driver's so a sign-out or a fixture clears them together. */
  routes: ['driver', 'routes'] as const,
  blockPickup: ['driver', 'blockPickup'] as const,
  paymentWays: ['driver', 'paymentWays'] as const,
  rides: ['driver', 'rides'] as const,
  upcoming: ['driver', 'rides', 'upcoming'] as const,
  past: ['driver', 'rides', 'past'] as const,
  /** With the trips: a new one at that time answers it. */
  demand: ['driver', 'rides', 'demand'] as const,
  ride: (id: string) => ['driver', 'rides', 'one', id] as const,
  availability: ['driver', 'availability'] as const,
  schedules: ['driver', 'schedules'] as const,
  scheduleList: ['driver', 'schedules', 'list'] as const,
  schedule: (id: string) => ['driver', 'schedules', 'one', id] as const,
  estimate: (body: RideDraft | null) => ['driver', 'estimate', body] as const,
};

const STALE = 15_000;

export function useRoutes() {
  return useQuery({ queryKey: rideKeys.routes, queryFn: rideApi.routes, staleTime: 5 * 60_000 });
}

export function useUpcomingRides(enabled = true) {
  return useQuery({ queryKey: rideKeys.upcoming, queryFn: rideApi.upcoming, staleTime: STALE, enabled });
}

export function useDemand() {
  return useQuery({ queryKey: rideKeys.demand, queryFn: rideApi.demand, staleTime: STALE });
}

export function useAvailability() {
  return useQuery({ queryKey: rideKeys.availability, queryFn: rideApi.availability, staleTime: STALE });
}

/** Whether new riders can ask to join on the way. Until the server said otherwise they can. */
export const useOnline = () => useAvailability().data?.online ?? true;

export async function goOnline(online: boolean): Promise<void> {
  const answer = await optimistically<DriverAvailability, DriverAvailability>(queryClient, rideKeys.availability, {
    change: () => ({ online }),
    undo: () => ({ online: !online }),
    send: () => rideApi.setAvailability(online),
  });
  queryClient.setQueryData(rideKeys.availability, answer);
}

export function usePastRides(enabled: boolean) {
  return useInfiniteQuery({
    queryKey: rideKeys.past,
    queryFn: ({ pageParam }) => rideApi.page('past', pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    staleTime: STALE,
    enabled,
  });
}

export function useRide(id: string) {
  return useQuery({ queryKey: rideKeys.ride(id), queryFn: () => rideApi.ride(id), staleTime: STALE });
}

export function useSchedules() {
  return useQuery({ queryKey: rideKeys.scheduleList, queryFn: rideApi.schedules, staleTime: STALE });
}

export function useSchedule(id: string) {
  return useQuery({ queryKey: rideKeys.schedule(id), queryFn: () => rideApi.schedule(id), staleTime: STALE });
}

/** Null while there is nothing to estimate yet. Never shows the numbers of another draft. */
export function useEstimate(body: RideDraft | null) {
  return useQuery({
    queryKey: rideKeys.estimate(body),
    queryFn: () => rideApi.estimate(body as RideDraft),
    enabled: body !== null,
    staleTime: 60_000,
  });
}

/** What collecting riders at their block means at the moment: Condo Ride can change it. */
export function useBlockPickup() {
  return useQuery({ queryKey: rideKeys.blockPickup, queryFn: rideApi.blockPickup, staleTime: 5 * 60_000 });
}

/** How riders can pay at the moment: Condo Ride can change it, and it decides what the driver is asked. */
export function usePaymentWays() {
  return useQuery({ queryKey: rideKeys.paymentWays, queryFn: rideApi.paymentWays, staleTime: 60_000 });
}

/** After publishing, cancelling or changing a schedule: every list that may show it is read again. */
export function tripsChanged(ride?: DriverRide): void {
  if (ride) queryClient.setQueryData(rideKeys.ride(ride.id), ride);
  void queryClient.invalidateQueries({ queryKey: rideKeys.rides });
  void queryClient.invalidateQueries({ queryKey: rideKeys.schedules });
}
