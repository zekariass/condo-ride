/** Passenger and driver of a booking reach each other (API specification §2.10). For riding and driving alike. */
import { useQuery } from '@tanstack/react-query';

import { savedNumbers } from '@/contact/saved-numbers';
import { serverNow } from '@/running/clock';
import { pause } from '@/storage/low-data';
import { useInFront } from '@/trips/hooks';

import { useUserId } from './bookings';
import { api, ApiError, unwrap } from './client';
import { queryClient } from './queries';
import type { components } from './schema';

type Schemas = components['schemas'];

/** The other person of a booking. `phone`: only around the ride, from `callFrom`. */
export type Contact = Schemas['Contact'];
/** `messages`: oldest first. */
export type Chat = Schemas['Chat'];
export type ChatMessage = Schemas['ChatMessage'];

export const MAX_CHAT_TEXT = 500;
/** While a chat is looked at: somebody waits for an answer, so also with little data. */
const CHAT_MS = 5_000;
const CONTACT_MS = 30_000;

export const contactApi = {
  one: (bookingId: string) => unwrap(api.GET('/v1/contacts/{bookingId}', { params: { path: { bookingId } } })),
  ofRide: (id: string) => unwrap(api.GET('/v1/driver/rides/{id}/contacts', { params: { path: { id } } })),
  chat: (bookingId: string) => unwrap(api.GET('/v1/contacts/{bookingId}/messages', { params: { path: { bookingId } } })),
  write: (bookingId: string, text: string, key: string) =>
    unwrap(api.POST('/v1/contacts/{bookingId}/messages', { params: { path: { bookingId }, header: { 'Idempotency-Key': key } }, body: { text } })),
  read: (bookingId: string, until: string) => unwrap(api.PUT('/v1/contacts/{bookingId}/read', { params: { path: { bookingId } }, body: { until } })),
};

export const contactKeys = {
  all: ['contact'] as const,
  people: ['contact', 'people'] as const,
  one: (bookingId: string) => ['contact', 'people', 'booking', bookingId] as const,
  ofRide: (rideId: string) => ['contact', 'people', 'ride', rideId] as const,
  chat: (bookingId: string) => ['contact', 'chat', bookingId] as const,
};

/** 404: there is nobody to reach, which is not worth asking for again until the screen is opened once more. */
const known = (error: unknown) => !(error instanceof ApiError && error.problem.status === 404);

/** Numbers stay on the phone, for a stop without internet. */
function keep<T>(userId: string | null, answer: T, contacts: Contact[]): T {
  if (userId) savedNumbers.keep(userId, contacts, serverNow());
  return answer;
}

export function useContact(bookingId: string) {
  const userId = useUserId();
  const inFront = useInFront();
  return useQuery({
    queryKey: contactKeys.one(bookingId),
    queryFn: async () => {
      const contact = await contactApi.one(bookingId);
      return keep(userId, contact, [contact]);
    },
    enabled: userId !== null,
    staleTime: CONTACT_MS / 2,
    refetchInterval: ({ state }) => (inFront && known(state.error) ? pause(CONTACT_MS) : false),
  });
}

export function useRideContacts(rideId: string) {
  const userId = useUserId();
  const inFront = useInFront();
  return useQuery({
    queryKey: contactKeys.ofRide(rideId),
    queryFn: async () => {
      const contacts = await contactApi.ofRide(rideId);
      return keep(userId, contacts, contacts);
    },
    enabled: userId !== null,
    staleTime: CONTACT_MS / 2,
    refetchInterval: ({ state }) => (inFront && known(state.error) ? pause(CONTACT_MS) : false),
  });
}

export function useChat(bookingId: string, watching: boolean) {
  const userId = useUserId();
  return useQuery({
    queryKey: contactKeys.chat(bookingId),
    queryFn: async () => {
      const chat = await contactApi.chat(bookingId);
      return keep(userId, chat, [chat.contact]);
    },
    enabled: userId !== null,
    staleTime: CHAT_MS / 2,
    refetchInterval: ({ state }) => (watching && known(state.error) ? CHAT_MS : false),
  });
}

/** Shown at once; the next answer has everything. */
export async function messageSent(bookingId: string, message: ChatMessage): Promise<void> {
  const queryKey = contactKeys.chat(bookingId);
  // An answer on its way was asked for before this one was written.
  await queryClient.cancelQueries({ queryKey, exact: true });
  queryClient.setQueryData<Chat>(queryKey, (chat) => chat && { ...chat, messages: [...chat.messages.filter(({ id }) => id !== message.id), message] });
  void queryClient.invalidateQueries({ queryKey: contactKeys.people });
}

export function chatRead(bookingId: string): void {
  queryClient.setQueryData<Chat>(contactKeys.chat(bookingId), (chat) => chat && { ...chat, contact: { ...chat.contact, unread: 0 } });
  void queryClient.invalidateQueries({ queryKey: contactKeys.people });
  void queryClient.invalidateQueries({ queryKey: ['messages'] });
}
