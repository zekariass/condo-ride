/**
 * The publish form as it was left, in the key-value store: closing the app or losing the network loses nothing. Kept
 * per person, so a phone shared by two drivers never shows one's trip to the other. Contains no personal data.
 */
import Storage from 'expo-sqlite/kv-store';

import type { LastTrip, TripDraft } from '@/trips/draft';
import type { Attempt } from '@/trips/submit';

const DRAFT_KEY = 'trips.draft.v1';
const LAST_KEY = 'trips.last.v1';

export interface StoredDraft {
  draft: TripDraft;
  /** Sent without an answer yet. */
  attempt: Attempt | null;
}

function read<T>(key: string, userId: string): T | null {
  try {
    const raw = Storage.getItemSync(key);
    const stored = raw ? (JSON.parse(raw) as { userId: string; value: T }) : null;
    return stored?.userId === userId ? stored.value : null;
  } catch {
    return null;
  }
}

function write<T>(key: string, userId: string, value: T): void {
  try {
    Storage.setItemSync(key, JSON.stringify({ userId, value }));
  } catch {
    // Storage full: the form still works, it is only not kept when the app closes.
  }
}

export const tripDraftStore = {
  load: (userId: string) => read<StoredDraft>(DRAFT_KEY, userId),
  save: (userId: string, stored: StoredDraft) => write(DRAFT_KEY, userId, stored),
  clear: () => Storage.removeItemSync(DRAFT_KEY),
  last: (userId: string) => read<LastTrip>(LAST_KEY, userId),
  setLast: (userId: string, last: LastTrip) => write(LAST_KEY, userId, last),
};
