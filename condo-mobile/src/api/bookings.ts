/** The passenger's side: search, ride details, fare quotes and bookings. */
import { keepPreviousData, useInfiniteQuery, useQuery } from '@tanstack/react-query';

import { savedBookings } from '@/riding/saved-bookings';
import type { HeldQuote } from '@/riding/quote';
import { useSession } from '@/session/session';

import type { Booking, NewBooking, QuoteRequest, SearchCriteria, SearchTab } from './booking-types';
import { api, clockOffset, unwrap } from './client';
import { queryClient } from './queries';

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

  search: (criteria: SearchCriteria, tab?: SearchTab, cursor?: string) =>
    unwrap(api.POST('/v1/rides/search', { body: { criteria, limit: RESULTS, ...(tab ? { tab } : {}), ...(cursor ? { cursor } : {}) } })),
  ride: (rideId: string, section: Section) => unwrap(api.GET('/v1/rides/{rideId}', { params: { path: { rideId }, query: section } })),
  timeline: (id: string) => unwrap(api.GET('/v1/routes/{id}/timeline', { params: { path: { id }, query: { days: 2 } } })),

  quote: (body: QuoteRequest): Promise<HeldQuote> => timed(api.POST('/v1/fare-quotes', { body })),
  book: (body: NewBooking, key: string) => unwrap(api.POST('/v1/bookings', { params: { header: idempotent(key) }, body })),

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
  booking: (id: string) => unwrap(api.GET('/v1/bookings/{id}', { params: { path: { id } } })),
  cancellationPreview: (id: string) => timed(api.GET('/v1/bookings/{id}/cancellation-preview', { params: { path: { id } } })),
  cancel: (id: string, previewToken: string, key: string) =>
    unwrap(api.POST('/v1/bookings/{id}/cancel', { params: { path: { id }, header: idempotent(key) }, body: { previewToken } })),
};

export const bookingKeys = {
  all: ['passenger'] as const,
  places: (query: string) => ['passenger', 'places', query] as const,
  search: (criteria: SearchCriteria | null, tab?: SearchTab) => ['passenger', 'search', criteria, tab] as const,
  rides: ['passenger', 'ride'] as const,
  ride: (id: string, section: Section) => ['passenger', 'ride', id, section] as const,
  timelines: ['passenger', 'timeline'] as const,
  timeline: (routeId?: string) => ['passenger', 'timeline', routeId] as const,
  bookings: ['passenger', 'bookings'] as const,
  upcoming: ['passenger', 'bookings', 'upcoming'] as const,
  past: ['passenger', 'bookings', 'past'] as const,
  booking: (id: string) => ['passenger', 'bookings', 'one', id] as const,
  saved: ['passenger', 'saved'] as const,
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

/** Another page keeps the criteria and the tab; changing either is another key, so it starts without a cursor. */
export function useRideSearch(criteria: SearchCriteria | null, tab?: SearchTab) {
  return useInfiniteQuery({
    queryKey: bookingKeys.search(criteria, tab),
    queryFn: ({ pageParam }) => bookingApi.search(criteria as SearchCriteria, tab, pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    enabled: criteria !== null,
    staleTime: STALE,
  });
}

export function useRideDetails(id: string, section: Section) {
  return useQuery({
    queryKey: bookingKeys.ride(id, section),
    queryFn: () => bookingApi.ride(id, section),
    staleTime: STALE,
    // The same ride with another stop or seat count: keep the screen while its numbers are read.
    placeholderData: (previous) => (previous?.rideId === id ? previous : undefined),
  });
}

export function useTimeline(routeId?: string) {
  return useQuery({
    queryKey: bookingKeys.timeline(routeId),
    queryFn: () => bookingApi.timeline(routeId as string),
    enabled: !!routeId,
    staleTime: STALE,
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

export function useBooking(id: string) {
  const userId = useUserId();
  const query = useQuery({
    queryKey: bookingKeys.booking(id),
    queryFn: async () => {
      const booking = await bookingApi.booking(id);
      void keepOnPhone(userId as string, [booking], false);
      return booking;
    },
    enabled: userId !== null,
    staleTime: STALE,
  });
  const saved = useSaved(userId);
  return { query, booking: query.data ?? saved.data?.find((booking) => booking.id === id) };
}

/** After booking or cancelling: the lists, seats and departures that may show it are read again. */
export function bookingChanged(userId: string, booking?: Booking): void {
  if (booking) {
    queryClient.setQueryData(bookingKeys.booking(booking.id), booking);
    void keepOnPhone(userId, [booking], false);
  }
  for (const queryKey of [bookingKeys.bookings, bookingKeys.rides, bookingKeys.timelines, ['passenger', 'search']]) {
    void queryClient.invalidateQueries({ queryKey });
  }
}
