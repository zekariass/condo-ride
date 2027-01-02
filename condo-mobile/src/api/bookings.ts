/** The passenger's side: search, ride details, fare quotes and bookings. */
import { keepPreviousData, useInfiniteQuery, useQueries, useQuery } from '@tanstack/react-query';

import { learnServerTime } from '@/running/clock';
import { isUnderWay } from '@/riding/paying';
import { savedBookings } from '@/riding/saved-bookings';
import type { HeldQuote } from '@/riding/quote';
import { useSession } from '@/session/session';
import { pause } from '@/storage/low-data';

import type { Booking, NewBooking, NewRating, QuoteRequest, RideDetails, SearchCriteria, SearchSort, SearchTab } from './booking-types';
import type { FoundPage } from './alert-types';
import { api, clockOffset, unwrap } from './client';
import { optimistically } from './optimistic';
import { queryClient } from './queries';
import { runApi } from './runs';

const PAGE = 50;
const MAX_PAGES = 5;
const RESULTS = 20;

const idempotent = (key: string) => ({ 'Idempotency-Key': key });

export interface Section {
  pickupPlaceId?: string;
  dropoffPlaceId?: string;
  seats?: number;
}

/** With the server's clock, so that countdowns are right on a phone whose clock is not. */
async function timed<T extends object>(result: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T & { offsetMs: number }> {
  let offsetMs = 0;
  const data = await unwrap(
    result.then((outcome) => {
      offsetMs = clockOffset(outcome.response);
      return outcome;
    }),
  );
  return { ...data, offsetMs };
}

export const bookingApi = {
  places: (query: string) => unwrap(api.GET('/v1/places', { params: { query: { query, limit: 20 } } })),

  search: (criteria: SearchCriteria, tab?: SearchTab, sort?: SearchSort, cursor?: string) =>
    unwrap(api.POST('/v1/rides/search', { body: { criteria, limit: RESULTS, ...(tab ? { tab } : {}), ...(sort ? { sort } : {}), ...(cursor ? { cursor } : {}) } })),
  smartSearch: (criteria: SearchCriteria, sort?: SearchSort, cursor?: string) =>
    unwrap(api.POST('/v1/rides/smart-search', { body: { criteria, limit: RESULTS, ...(sort ? { sort } : {}), ...(cursor ? { cursor } : {}) } })),
  ride: (rideId: string, section: Section) => unwrap(api.GET('/v1/rides/{rideId}', { params: { path: { rideId }, query: section } })),
  timeline: (id: string) => unwrap(api.GET('/v1/routes/{id}/timeline', { params: { path: { id }, query: { days: 2 } } })),
  peak: (id: string) => unwrap(api.GET('/v1/routes/{id}/peak', { params: { path: { id } } })),
  /** A ride like the last ones; nothing is booked. */
  usualRide: () => unwrap(api.GET('/v1/me/usual-ride')),

  quote: (body: QuoteRequest): Promise<HeldQuote> => timed(api.POST('/v1/fare-quotes', { body })),
  book: (body: NewBooking, key: string) => unwrap(api.POST('/v1/bookings', { params: { header: idempotent(key) }, body })),

  /** A HELD booking: starts a payment, or gives the one that is under way. */
  pay: (id: string, key: string) => unwrap(api.POST('/v1/bookings/{id}/payments', { params: { path: { id }, header: idempotent(key) } })),
  /** Asking also makes the server look sooner whether the money is there. */
  payment: (id: string) => unwrap(api.GET('/v1/payments/{id}', { params: { path: { id } } })),

  page: (scope: 'upcoming' | 'past', cursor?: string) =>
    unwrap(api.GET('/v1/bookings', { params: { query: { scope, limit: PAGE, ...(cursor ? { cursor } : {}) } } })),
  async upcoming(): Promise<Booking[]> {
    const bookings: Booking[] = [];
    let cursor: string | undefined;
    for (let i = 0; i < MAX_PAGES; i++) {
      const page = await bookingApi.page('upcoming', cursor);
      bookings.push(...page.items);
      cursor = page.nextCursor ?? undefined;
      if (!cursor) break;
    }
    return bookings;
  },
  booking: (id: string) => timed(api.GET('/v1/bookings/{id}', { params: { path: { id } } })),
  cancellationPreview: (id: string) => timed(api.GET('/v1/bookings/{id}/cancellation-preview', { params: { path: { id } } })),
  cancel: (id: string, previewToken: string, key: string) =>
    unwrap(api.POST('/v1/bookings/{id}/cancel', { params: { path: { id }, header: idempotent(key) }, body: { previewToken } })),
  /** Null turns the reminder off. */
  leaveReminder: (id: string, walkMinutes: number | null) => unwrap(api.PUT('/v1/bookings/{id}/leave-reminder', { params: { path: { id } }, body: { walkMinutes } })),
  /** Once; INVALID_STATE after that. */
  rate: (id: string, body: NewRating, key: string) =>
    unwrap(api.POST('/v1/bookings/{id}/rating', { params: { path: { id }, header: idempotent(key) }, body })),
};

export const bookingKeys = {
  all: ['passenger'] as const,
  places: (query: string) => ['passenger', 'places', query] as const,
  search: (criteria: SearchCriteria | null, tab?: SearchTab | 'SMART', sort?: SearchSort) => ['passenger', 'search', criteria, tab, sort] as const,
  rides: ['passenger', 'ride'] as const,
  ride: (id: string, section: Section) => ['passenger', 'ride', id, section] as const,
  timelines: ['passenger', 'timeline'] as const,
  timeline: (routeId?: string) => ['passenger', 'timeline', routeId] as const,
  peak: (routeId?: string) => ['passenger', 'timeline', routeId, 'peak'] as const,
  bookings: ['passenger', 'bookings'] as const,
  upcoming: ['passenger', 'bookings', 'upcoming'] as const,
  past: ['passenger', 'bookings', 'past'] as const,
  /** With the bookings: a new one for that time leaves nothing to offer. */
  usual: ['passenger', 'bookings', 'usual'] as const,
  booking: (id: string) => ['passenger', 'bookings', 'one', id] as const,
  saved: ['passenger', 'saved'] as const,
  /** Everything about repeating ones (repeats.ts). */
  repeats: ['passenger', 'repeats'] as const,
  payment: (id?: string) => ['passenger', 'payment', id] as const,
  live: (rideId: string) => ['passenger', 'live', rideId] as const,
};

const STALE = 15_000;

async function keepOnPhone(userId: string, bookings: Booking[], whole: boolean): Promise<void> {
  await savedBookings.keep(userId, bookings, whole);
  void queryClient.invalidateQueries({ queryKey: bookingKeys.saved });
}

export function useUserId(): string | null {
  const { session } = useSession();
  return session.status === 'signedIn' ? session.user.id : null;
}

export function usePlaces(query: string) {
  return useQuery({
    queryKey: bookingKeys.places(query),
    queryFn: () => bookingApi.places(query),
    enabled: query.length > 0,
    staleTime: 5 * 60_000,
    placeholderData: keepPreviousData,
  });
}

/**
 * Another page keeps the criteria, the tab and the order; changing one of them is another key, so it starts without a
 * cursor, and shows what was found before until it is there. `SMART`: every ride that fits, with what speaks for it and
 * what is different from what was asked for. `watching`: the screen is in front, and rides on their way come closer.
 */
export function useRideSearch(criteria: SearchCriteria | null, tab?: SearchTab | 'SMART', sort?: SearchSort, watching = false) {
  return useInfiniteQuery({
    queryKey: bookingKeys.search(criteria, tab, sort),
    queryFn: async ({ pageParam }): Promise<FoundPage> => {
      const wanted = criteria as SearchCriteria;
      return tab === 'SMART' ? bookingApi.smartSearch(wanted, sort, pageParam) : bookingApi.search(wanted, tab, sort, pageParam);
    },
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    enabled: criteria !== null,
    staleTime: STALE,
    placeholderData: (previous, query) => (query?.queryKey[2] === criteria ? previous : undefined),
    refetchInterval: ({ state }) => (watching && state.data?.pages.some((page) => page.items.some((ride) => ride.enRoute)) ? pause(SEARCH_MS) : false),
  });
}

/** Every search is kept by the server, so less often than a timeline. */
const SEARCH_MS = 60_000;

/** `everyMs`: a ride on its way comes closer while it is looked at. */
export function useRideDetails(id: string, section: Section, everyMs?: (ride: RideDetails | undefined) => number | false) {
  return useQuery({
    queryKey: bookingKeys.ride(id, section),
    queryFn: () => bookingApi.ride(id, section),
    staleTime: STALE,
    // The same ride with another stop or seat count: keep the screen while its numbers are read.
    placeholderData: (previous) => (previous?.rideId === id ? previous : undefined),
    refetchInterval: ({ state }) => pause(everyMs?.(state.data) ?? false),
  });
}

/** Vehicles on their way send a position every few seconds; their cards count minutes. */
const TIMELINE_MS = 30_000;

/** Departures of several routes, in their order; read again and again only while `watching`: the screen is in front. */
export function useTimelines(routeIds: string[], watching = false) {
  return useQueries({
    queries: routeIds.map((routeId) => ({
      queryKey: bookingKeys.timeline(routeId),
      queryFn: () => bookingApi.timeline(routeId),
      staleTime: STALE,
      refetchInterval: watching ? pause(TIMELINE_MS) : (false as const),
    })),
  });
}

/** The peak hours of a route going on, or coming until the end of tomorrow. */
export function usePeak(routeId: string | undefined) {
  return useQuery({
    queryKey: bookingKeys.peak(routeId),
    queryFn: () => bookingApi.peak(routeId as string),
    enabled: routeId !== undefined,
    staleTime: STALE,
  });
}

export function useUsualRide() {
  const userId = useUserId();
  return useQuery({ queryKey: bookingKeys.usual, queryFn: bookingApi.usualRide, enabled: userId !== null, staleTime: STALE });
}

/** Between 10 and 15 seconds, twice as long with low data (API specification §3.7). */
const LIVE_MS = 12_000;

/**
 * Where the ride is and when it reaches each stop, asked again and again only while `watching`: the screen is in front.
 * The last answer stays through a lost connection; what it says about time is judged by its age (src/riding/follow.ts).
 */
export function useLiveRide(rideId: string, watching: boolean) {
  return useQuery({
    queryKey: bookingKeys.live(rideId),
    queryFn: async () => {
      const live = await runApi.live(rideId);
      learnServerTime(live.serverTime);
      return live;
    },
    enabled: watching,
    staleTime: LIVE_MS / 2,
    // The next poll is the retry.
    retry: false,
    refetchInterval: () => pause(LIVE_MS),
  });
}

function useSaved(userId: string | null) {
  return useQuery({
    queryKey: bookingKeys.saved,
    queryFn: () => savedBookings.load(userId as string),
    enabled: userId !== null,
    networkMode: 'always',
    staleTime: Infinity,
  });
}

/** From the server, and until it answers or without a network from this phone. `saved`: it is the phone's copy. */
export function useUpcomingBookings() {
  const userId = useUserId();
  const query = useQuery({
    queryKey: bookingKeys.upcoming,
    queryFn: async () => {
      const bookings = await bookingApi.upcoming();
      void keepOnPhone(userId as string, bookings, true);
      return bookings;
    },
    enabled: userId !== null,
    staleTime: STALE,
  });
  const saved = useSaved(userId);
  const phone = saved.data?.length ? saved.data : undefined;
  return { query, bookings: query.data ?? phone, saved: !query.data && !!phone };
}

export function usePastBookings(enabled: boolean) {
  return useInfiniteQuery({
    queryKey: bookingKeys.past,
    queryFn: ({ pageParam }) => bookingApi.page('past', pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    staleTime: STALE,
    enabled,
  });
}

/** `everyMs`: how often to ask again while something about it can change by itself. */
export function useBooking(id: string, everyMs: (booking: Booking | undefined) => number | false = () => false) {
  const userId = useUserId();
  const query = useQuery({
    queryKey: bookingKeys.booking(id),
    queryFn: async () => {
      const { offsetMs, ...booking } = await bookingApi.booking(id);
      // Countdowns are by the server's clock.
      if (offsetMs) learnServerTime(new Date(Date.now() + offsetMs).toISOString());
      void keepOnPhone(userId as string, [booking], false);
      return booking;
    },
    enabled: userId !== null,
    staleTime: STALE,
    refetchInterval: ({ state }) => pause(everyMs(state.data)),
  });
  const saved = useSaved(userId);
  return { query, booking: query.data ?? saved.data?.find((booking) => booking.id === id) };
}

const PAYMENT_MS = 4_000;

/** `watching`: the screen is in front, and the payment may still bring the money. */
export function useBookingPayment(id: string | undefined, watching: boolean) {
  return useQuery({
    queryKey: bookingKeys.payment(id),
    queryFn: () => bookingApi.payment(id as string),
    enabled: id !== undefined && watching,
    refetchInterval: ({ state }) => (!state.data || isUnderWay(state.data) ? pause(PAYMENT_MS) : false),
  });
}

/** After booking or cancelling: the lists, seats and departures that may show it are read again. */
export function bookingChanged(userId: string, booking?: Booking): void {
  if (booking) {
    queryClient.setQueryData(bookingKeys.booking(booking.id), booking);
    void keepOnPhone(userId, [booking], false);
  }
  seatsChanged();
}

export function seatsChanged(): void {
  for (const queryKey of [bookingKeys.bookings, bookingKeys.repeats, bookingKeys.rides, bookingKeys.timelines, ['passenger', 'search']]) {
    void queryClient.invalidateQueries({ queryKey });
  }
}

/** When to be told to leave; null: not at all. Shown at once, and taken back when it could not be saved. */
export async function setLeaveReminder(userId: string, { id, walkMinutes: before = null }: Pick<Booking, 'id' | 'walkMinutes'>, walkMinutes: number | null): Promise<void> {
  const set = (value: number | null) => (booking: Booking) => ({ ...booking, walkMinutes: value });
  try {
    const saved = await optimistically<Booking, Booking>(queryClient, bookingKeys.booking(id), {
      change: set(walkMinutes),
      undo: set(before),
      send: () => bookingApi.leaveReminder(id, walkMinutes),
    });
    queryClient.setQueryData(bookingKeys.booking(id), saved);
    void keepOnPhone(userId, [saved], false);
  } finally {
    // Also the later days of a repeating booking; and after a lost answer it may have been saved.
    void queryClient.invalidateQueries({ queryKey: bookingKeys.bookings });
  }
}
