/**
 * Upcoming bookings on this phone, so that the code, PIN and QR can be shown without a network. The PIN and the QR
 * payload are secrets and live in the secure store, one small entry per booking; the rest is in the key-value store, as are
 * repeating bookings.
 * Everything goes at sign-out. Work runs one task after another, and a task for a person who has signed out in the
 * meantime does nothing, so an answer that arrives late never leaves a PIN behind.
 */
import * as SecureStore from 'expo-secure-store';
import Storage from 'expo-sqlite/kv-store';

import type { Boarding, Booking } from '@/api/booking-types';
import type { Repeat } from '@/api/repeat-types';

import { savedNumbers } from '@/contact/saved-numbers';

import { ACTIVE_STATUSES } from './book';

const LIST_KEY = 'bookings.saved.v1';
const REPEATS_KEY = 'repeats.saved.v1';
const INDEX_KEY = 'boarding.index';
const passKey = (bookingId: string) => `boarding.${bookingId}`;

const OPTIONS: SecureStore.SecureStoreOptions = {
  keychainAccessible: SecureStore.AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY,
};

type Saved = Omit<Booking, 'boarding'>;

let owner: string | null = null;
let queue: Promise<unknown> = Promise.resolve();

function inOrder<T>(task: () => Promise<T>): Promise<T> {
  const next = queue.then(task, task);
  queue = next.catch(() => undefined);
  return next;
}

function parse<T>(raw: string | null): T | null {
  try {
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}

const readIndex = async () => parse<{ userId: string; ids: string[] }>(await SecureStore.getItemAsync(INDEX_KEY, OPTIONS));
const writeIndex = (userId: string, ids: string[]) => SecureStore.setItemAsync(INDEX_KEY, JSON.stringify({ userId, ids }), OPTIONS);
const readList = () => parse<{ userId: string; bookings: Saved[] }>(Storage.getItemSync(LIST_KEY));
const readRepeats = () => parse<{ userId: string; repeats: Repeat[] }>(Storage.getItemSync(REPEATS_KEY));

/** Passes first and the index last: what a failure leaves behind is still listed for the next try. */
async function wipe(): Promise<void> {
  Storage.removeItemSync(LIST_KEY);
  Storage.removeItemSync(REPEATS_KEY);
  const index = await readIndex();
  await Promise.all((index?.ids ?? []).map((id) => SecureStore.deleteItemAsync(passKey(id), OPTIONS)));
  await SecureStore.deleteItemAsync(INDEX_KEY, OPTIONS);
}

const withoutPass = ({ boarding: _secret, ...saved }: Booking): Saved => saved;

export const savedBookings = {
  /** Someone is signed in. What another person left on this phone goes. */
  open(userId: string): void {
    owner = userId;
    savedNumbers.open(userId);
    void inOrder(async () => {
      const others = [readList()?.userId, readRepeats()?.userId, (await readIndex())?.userId].some((id) => id !== undefined && id !== userId);
      if (others) await wipe();
    }).catch(() => undefined);
  },

  /** Signed out. Resolves when nothing is left; also run at every start without a session, in case this was cut short. */
  clear(): Promise<void> {
    owner = null;
    savedNumbers.clear();
    return inOrder(wipe).catch(() => undefined);
  },

  /** `whole`: these are all upcoming bookings, so others are removed. Without it only these are added or updated. */
  keep(userId: string, bookings: Booking[], whole: boolean): Promise<void> {
    return inOrder(async () => {
      if (owner !== userId) return;
      const active = bookings.filter((booking) => ACTIVE_STATUSES.includes(booking.status));
      const given = new Set(bookings.map((booking) => booking.id));
      const stays = (id: string) => !whole && !given.has(id);

      const list = readList();
      const others = (list?.userId === userId ? list.bookings : []).filter((booking) => stays(booking.id));
      const sorted = [...others, ...active.map(withoutPass)].sort((a, b) => Date.parse(a.pickup.at) - Date.parse(b.pickup.at));
      Storage.setItemSync(LIST_KEY, JSON.stringify({ userId, bookings: sorted }));

      const known = (await readIndex())?.ids ?? [];
      const passes = active.filter((booking) => booking.boarding);
      const kept = [...known.filter(stays), ...passes.map((booking) => booking.id)];
      // Listed before they are written, so that a sign-out always finds them.
      await writeIndex(userId, [...new Set([...known, ...kept])]);
      for (const booking of passes) await SecureStore.setItemAsync(passKey(booking.id), JSON.stringify(booking.boarding), OPTIONS);
      for (const id of known) if (!kept.includes(id)) await SecureStore.deleteItemAsync(passKey(id), OPTIONS);
      await writeIndex(userId, kept);
    }).catch(() => undefined);
  },

  load(userId: string): Promise<Booking[]> {
    return inOrder(async () => {
      const list = readList();
      if (owner !== userId || list?.userId !== userId) return [];
      return Promise.all(
        list.bookings.map(async (booking) => {
          const boarding = parse<Boarding>(await SecureStore.getItemAsync(passKey(booking.id), OPTIONS));
          return boarding ? { ...booking, boarding } : booking;
        }),
      );
    }).catch(() => []);
  },

  /** `whole`: these are all of them, in the server's order. Without it only these are updated or added; ended ones go. */
  keepRepeats(userId: string, given: Repeat[], whole: boolean): Promise<void> {
    return inOrder(async () => {
      if (owner !== userId) return;
      const list = readRepeats();
      const known = whole || list?.userId !== userId ? [] : list.repeats;
      const updated = known.map((one) => given.find(({ id }) => id === one.id) ?? one);
      const added = given.filter(({ id }) => !known.some((one) => one.id === id));
      const repeats = [...updated, ...added].filter(({ status }) => status !== 'ENDED');
      Storage.setItemSync(REPEATS_KEY, JSON.stringify({ userId, repeats }));
    }).catch(() => undefined);
  },

  loadRepeats(userId: string): Promise<Repeat[]> {
    return inOrder(async () => {
      const list = readRepeats();
      return owner === userId && list?.userId === userId ? list.repeats : [];
    }).catch(() => []);
  },
};
