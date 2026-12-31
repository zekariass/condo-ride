/**
 * Numbers the server has given for a ride, on this phone, because calling is what still works where there is no
 * internet. Each only as long as the server would give it, and all go at sign-out (see saved-bookings.ts).
 */
import Storage from 'expo-sqlite/kv-store';

import type { Contact } from '@/api/contacts';

import { keptUntil } from './call';

const KEY = 'contacts.saved.v1';

interface Saved {
  userId: string;
  numbers: Record<string, { phone: string; until: number }>;
}

let owner: string | null = null;

function read(): Saved | null {
  try {
    const raw = Storage.getItemSync(KEY);
    return raw ? (JSON.parse(raw) as Saved) : null;
  } catch {
    return null;
  }
}

function remove(): void {
  try {
    Storage.removeItemSync(KEY);
  } catch {
    // Tried again at the next start without a session.
  }
}

export const savedNumbers = {
  open(userId: string): void {
    owner = userId;
    const saved = read();
    if (saved && saved.userId !== userId) remove();
  },

  clear(): void {
    owner = null;
    remove();
  },

  /** What the server says now: without a number, the one that was kept goes. */
  keep(userId: string, contacts: Contact[], now: number): void {
    if (owner !== userId) return;
    const saved = read();
    const numbers = Object.fromEntries(Object.entries(saved?.userId === userId ? saved.numbers : {}).filter(([, { until }]) => until > now));
    for (const contact of contacts) {
      if (contact.phone) numbers[contact.bookingId] = { phone: contact.phone, until: keptUntil(contact) };
      else delete numbers[contact.bookingId];
    }
    try {
      if (Object.keys(numbers).length > 0) Storage.setItemSync(KEY, JSON.stringify({ userId, numbers } satisfies Saved));
      else if (saved) remove();
    } catch {
      // Storage full: calling needs the internet once more.
    }
  },

  of(userId: string, bookingId: string, now: number): string | null {
    const saved = read();
    const found = owner === userId && saved?.userId === userId ? saved.numbers[bookingId] : undefined;
    return found && found.until > now ? found.phone : null;
  },
};
