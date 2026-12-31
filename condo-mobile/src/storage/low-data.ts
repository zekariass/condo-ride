/**
 * "Use less data" (Figma P15d, PRD §11): maps without streets, and what repeats by itself is asked half as often. A
 * setting of this phone and not of the account: the next phone may have a better connection.
 */
import Storage from 'expo-sqlite/kv-store';
import { useSyncExternalStore } from 'react';

const KEY = 'prefs.low-data.v1';
/** What is asked more often than this is an answer that somebody waits for. */
const WAITED_FOR_MS = 10_000;

let on: boolean | undefined;
const listeners = new Set<() => void>();

function read(): boolean {
  if (on === undefined) {
    try {
      on = Storage.getItemSync(KEY) === '1';
    } catch {
      on = false;
    }
  }
  return on;
}

export const lowData = {
  on: read,
  set(value: boolean): void {
    on = value;
    listeners.forEach((tell) => tell());
    try {
      Storage.setItemSync(KEY, value ? '1' : '0');
    } catch {
      // Storage full: it holds until the app is closed.
    }
  },
  subscribe(tell: () => void): () => void {
    listeners.add(tell);
    return () => listeners.delete(tell);
  },
};

export const useLowData = () => useSyncExternalStore(lowData.subscribe, lowData.on);

/** How long to wait before asking again. */
export const pause = (ms: number | false): number | false => (ms !== false && ms >= WAITED_FOR_MS && lowData.on() ? ms * 2 : ms);
