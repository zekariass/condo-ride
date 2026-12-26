/** Trusted contacts, links to follow a trip, and calls for help (API specification §2.1, §2.4, §2.7). All safe to repeat. */
import { useQuery } from '@tanstack/react-query';

import { api, unwrap } from './client';
import { queryClient } from './queries';
import type { components } from './schema';

type Schemas = components['schemas'];

export type TrustedContact = Schemas['TrustedContact'];
/** `contacts`: how the SMS to each of them is doing. `seenAt`: the safety desk has opened it. */
export type Sos = Schemas['Sos'];
export type PhonePosition = { lat: number; lng: number; accuracyM?: number };

export const MAX_CONTACTS = 3;
const at = (id: string) => ({ params: { path: { id } } });

export const safetyApi = {
  contacts: () => unwrap(api.GET('/v1/me/trusted-contacts')),
  addContact: (name: string, phone: string) => unwrap(api.POST('/v1/me/trusted-contacts', { body: { name, phone } })),
  removeContact: (id: string) => unwrap(api.DELETE('/v1/me/trusted-contacts/{id}', at(id))),

  sharing: (bookingId: string) => unwrap(api.GET('/v1/bookings/{id}/share-links', at(bookingId))),
  share: (bookingId: string) => unwrap(api.POST('/v1/bookings/{id}/share-links', at(bookingId))),
  stopSharing: (bookingId: string) => unwrap(api.DELETE('/v1/bookings/{id}/share-links', at(bookingId))),

  callForHelp: (rideId: string, location: PhonePosition | null) => unwrap(api.POST('/v1/sos', { body: { rideId, ...(location ? { location } : {}) } })),
  openSos: async (rideId: string) => (await unwrap(api.GET('/v1/sos', { params: { query: { rideId } } }))).sos ?? null,
  moved: (id: string, position: PhonePosition) => unwrap(api.PUT('/v1/sos/{id}/location', { ...at(id), body: position })),
  safe: (id: string) => unwrap(api.POST('/v1/sos/{id}/safe', at(id))),
};

export const safetyKeys = {
  all: ['safety'] as const,
  contacts: ['safety', 'contacts'] as const,
  sharing: (bookingId: string) => ['safety', 'sharing', bookingId] as const,
};

export function useTrustedContacts() {
  return useQuery({ queryKey: safetyKeys.contacts, queryFn: safetyApi.contacts });
}

export function useSharing(bookingId: string) {
  return useQuery({ queryKey: safetyKeys.sharing(bookingId), queryFn: () => safetyApi.sharing(bookingId), staleTime: 0 });
}

export const contactsChanged = () => queryClient.invalidateQueries({ queryKey: safetyKeys.contacts });
export const sharingChanged = (bookingId: string) => queryClient.invalidateQueries({ queryKey: safetyKeys.sharing(bookingId) });
