/**
 * The passenger's last searches, the route they look at most recently and what still waits for its answer (a booking, a
 * repeating one), in the key-value store. Kept per person and removed at sign-out: where someone travels is nobody else's business.
 */
import Storage from 'expo-sqlite/kv-store';

import type { BookingAttempt } from '@/riding/book';
import type { RepeatAttempt } from '@/repeats/submit';
import type { PlaceRef, RecentTrip } from '@/riding/search';

const KEY = 'riding.v1';

export interface SavedPlaces {
  home?: PlaceRef;
  work?: PlaceRef;
}

interface Stored {
  userId: string;
  recents: RecentTrip[];
  routeId?: string;
  /** Only on this phone: where somebody lives and works is not sent anywhere until they search from there. */
  places?: SavedPlaces;
  attempt: BookingAttempt | null;
  repeat?: RepeatAttempt | null;
}

function read(userId: string): Stored {
  try {
    const stored = JSON.parse(Storage.getItemSync(KEY) ?? 'null') as Stored | null;
    if (stored?.userId === userId) return stored;
  } catch {
    // Unreadable: start again.
  }
  return { userId, recents: [], attempt: null };
}

const write = (userId: string, patch: Partial<Stored>) => Storage.setItemSync(KEY, JSON.stringify({ ...read(userId), ...patch }));

function writeIfPossible(userId: string, patch: Partial<Stored>): void {
  try {
    write(userId, patch);
  } catch {
    // Storage full: only a convenience is lost.
  }
}

export const rideSearchStore = {
  recents: (userId: string) => read(userId).recents,
  setRecents: (userId: string, recents: RecentTrip[]) => writeIfPossible(userId, { recents }),
  routeId: (userId: string) => read(userId).routeId,
  setRouteId: (userId: string, routeId: string) => writeIfPossible(userId, { routeId }),
  places: (userId: string): SavedPlaces => read(userId).places ?? {},
  setPlace: (userId: string, which: keyof SavedPlaces, place: PlaceRef) => writeIfPossible(userId, { places: { ...read(userId).places, [which]: place } }),
  attempt: (userId: string) => read(userId).attempt,
  /** Throws when it cannot be written: a booking is not sent without its key on the phone. */
  setAttempt: (userId: string, attempt: BookingAttempt | null) => write(userId, { attempt }),
  repeat: (userId: string) => read(userId).repeat ?? null,
  /** Throws, as setAttempt. */
  setRepeat: (userId: string, repeat: RepeatAttempt | null) => write(userId, { repeat }),
  clear: () => Storage.removeItemSync(KEY),
};
