/** Seats repeated on a driver's schedule (API specification §3.14). */
import { keepPreviousData, useQuery } from '@tanstack/react-query';

import { savedBookings } from '@/riding/saved-bookings';

import { bookingKeys, seatsChanged, useUserId } from './bookings';
import { api, unwrap } from './client';
import { queryClient } from './queries';
import type { NewRepeat, NewRepeatPreview, Repeat, RepeatPatch } from './repeat-types';

const at = (id: string) => ({ path: { id } });
const STALE = 15_000;

export const repeatApi = {
  preview: (body: NewRepeatPreview) => unwrap(api.POST('/v1/recurring-seat-bookings/preview', { body })),
  create: (body: NewRepeat, key: string) => unwrap(api.POST('/v1/recurring-seat-bookings', { params: { header: { 'Idempotency-Key': key } }, body })),
  list: () => unwrap(api.GET('/v1/recurring-seat-bookings')),
  one: (id: string) => unwrap(api.GET('/v1/recurring-seat-bookings/{id}', { params: at(id) })),
  update: ({ id, version }: Pick<Repeat, 'id' | 'version'>, body: RepeatPatch) =>
    unwrap(api.PATCH('/v1/recurring-seat-bookings/{id}', { params: { ...at(id), header: { 'If-Match': `"${version}"` } }, body })),
  skip: (id: string, date: string) => unwrap(api.PUT('/v1/recurring-seat-bookings/{id}/skips/{date}', { params: { path: { id, date } } })),
  unskip: (id: string, date: string) => unwrap(api.DELETE('/v1/recurring-seat-bookings/{id}/skips/{date}', { params: { path: { id, date } } })),
};

export const repeatKeys = {
  all: bookingKeys.repeats,
  list: [...bookingKeys.repeats, 'list'] as const,
  one: (id: string) => [...bookingKeys.repeats, 'one', id] as const,
  saved: ['passenger', 'saved-repeats'] as const,
};

async function keepOnPhone(userId: string, repeats: Repeat[], whole: boolean): Promise<void> {
  await savedBookings.keepRepeats(userId, repeats, whole);
  void queryClient.invalidateQueries({ queryKey: repeatKeys.saved });
}

function useSaved(userId: string | null) {
  return useQuery({
    queryKey: repeatKeys.saved,
    queryFn: () => savedBookings.loadRepeats(userId as string),
    enabled: userId !== null,
    networkMode: 'always',
    staleTime: Infinity,
  });
}

/** Active and paused ones; from this phone until the server answers, or without a network. */
export function useRepeats() {
  const userId = useUserId();
  const query = useQuery({
    queryKey: repeatKeys.list,
    queryFn: async () => {
      const repeats = await repeatApi.list();
      void keepOnPhone(userId as string, repeats, true);
      return repeats;
    },
    enabled: userId !== null,
    staleTime: STALE,
  });
  const saved = useSaved(userId);
  return { query, repeats: query.data ?? (saved.data?.length ? saved.data : undefined) };
}

export function useRepeat(id: string) {
  const userId = useUserId();
  const query = useQuery({
    queryKey: repeatKeys.one(id),
    queryFn: async () => {
      const repeat = await repeatApi.one(id);
      void keepOnPhone(userId as string, [repeat], false);
      return repeat;
    },
    enabled: userId !== null,
    staleTime: STALE,
  });
  const saved = useSaved(userId);
  return { query, repeat: query.data ?? saved.data?.find((one) => one.id === id) };
}

/** What it would book and cost. Other days are another question: the numbers of the last one stay until it is answered. */
export function useRepeatPreview(body: NewRepeatPreview | null) {
  return useQuery({
    queryKey: [...bookingKeys.repeats, 'preview', body],
    queryFn: () => repeatApi.preview(body as NewRepeatPreview),
    enabled: body !== null,
    staleTime: STALE,
    placeholderData: keepPreviousData,
  });
}

/** The answer to a change is what is shown from now on; the bookings it made or cancelled are read again. */
export function repeatChanged(userId: string, repeat: Repeat): void {
  queryClient.setQueryData(repeatKeys.one(repeat.id), repeat);
  void keepOnPhone(userId, [repeat], false);
  seatsChanged();
}

/**
 * Sends one change. After a failure the server's state is read again before this throws: the change may have been made
 * although its answer was lost (then `done` says so and nothing is thrown), or something else was changed on another phone
 * (PRECONDITION_FAILED).
 */
export async function changeRepeat(userId: string, id: string, send: () => Promise<Repeat>, done: (repeat: Repeat) => boolean): Promise<void> {
  try {
    repeatChanged(userId, await send());
  } catch (error) {
    await queryClient.invalidateQueries({ queryKey: repeatKeys.one(id) });
    seatsChanged();
    const now = queryClient.getQueryData<Repeat>(repeatKeys.one(id));
    if (!now || !done(now)) throw error;
  }
}
