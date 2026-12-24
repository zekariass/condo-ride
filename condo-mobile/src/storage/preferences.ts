/**
 * Non-secret preferences in the SQLite-backed key-value store (expo-sqlite/kv-store).
 * Tokens never go here; they live in the secure store (src/session/token-store.ts).
 */
import Storage from 'expo-sqlite/kv-store';

import type { DisplayPrefs } from '@/lib/format';

const DISPLAY_KEY = 'prefs.display.v1';

function isDisplayPrefs(value: unknown): value is DisplayPrefs {
  if (typeof value !== 'object' || value === null) return false;
  const v = value as Record<string, unknown>;
  return (
    (v.language === 'am' || v.language === 'en') &&
    (v.clock === 'ethiopian' || v.clock === 'international') &&
    (v.calendar === 'ethiopian' || v.calendar === 'gregorian')
  );
}

export const preferences = {
  getDisplay(): DisplayPrefs | null {
    try {
      const raw = Storage.getItemSync(DISPLAY_KEY);
      if (!raw) return null;
      const parsed: unknown = JSON.parse(raw);
      return isDisplayPrefs(parsed) ? parsed : null;
    } catch {
      return null;
    }
  },
  setDisplay(prefs: DisplayPrefs): void {
    Storage.setItemSync(DISPLAY_KEY, JSON.stringify(prefs));
  },
};
