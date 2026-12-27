/** That an account was deleted on this phone, and until when it can still be kept. Says nothing about whose it was. */
import Storage from 'expo-sqlite/kv-store';

const KEY = 'account.closed.v1';

export const closedAccount = {
  remember(eraseAfter: string): void {
    try {
      Storage.setItemSync(KEY, eraseAfter);
    } catch {
      // Storage full: the SMS says it as well.
    }
  },
  /** Null when there is nothing to say (any more). */
  eraseAfter(now: Date): string | null {
    try {
      const date = Storage.getItemSync(KEY);
      if (!date) return null;
      if (Date.parse(date) > now.getTime()) return date;
      Storage.removeItemSync(KEY);
    } catch {
      // As if there were nothing.
    }
    return null;
  },
  forget(): void {
    try {
      Storage.removeItemSync(KEY);
    } catch {
      // It goes away by itself after the date.
    }
  },
};
