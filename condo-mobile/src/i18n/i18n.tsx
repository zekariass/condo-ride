import { getLocales } from 'expo-localization';
import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

import { setApiLanguage } from '@/api/client';
import type { CalendarStyle, ClockStyle, DisplayPrefs, Language } from '@/lib/format';
import { preferences } from '@/storage/preferences';

import { am } from './am';
import { en, type Messages } from './en';

const CATALOGUES: Record<Language, Messages> = { am, en };

export interface I18n extends DisplayPrefs {
  m: Messages;
  setLanguage(language: Language): void;
  setClock(clock: ClockStyle): void;
  setCalendar(calendar: CalendarStyle): void;
}

const I18nContext = createContext<I18n | null>(null);

/** Stored choice → device language if supported → Amharic (the pilot's primary language). */
export function initialPrefs(): DisplayPrefs {
  const stored = preferences.getDisplay();
  if (stored) return stored;
  const device = getLocales()[0]?.languageCode;
  const language: Language = device === 'en' ? 'en' : 'am';
  return defaultsFor(language);
}

export function defaultsFor(language: Language): DisplayPrefs {
  return language === 'am'
    ? { language, clock: 'ethiopian', calendar: 'ethiopian' }
    : { language, clock: 'international', calendar: 'gregorian' };
}

/** For what the phone shows outside the app's screens. */
export const currentMessages = (): Messages => CATALOGUES[initialPrefs().language];

export function I18nProvider({ children }: { children: ReactNode }) {
  const [prefs, setPrefs] = useState<DisplayPrefs>(() => {
    const initial = initialPrefs();
    setApiLanguage(initial.language);
    return initial;
  });

  // Stable setters: a no-op when the value is unchanged, so effects that call them cannot loop.
  const update = useCallback(<K extends keyof DisplayPrefs>(key: K, value: DisplayPrefs[K]) => {
    setPrefs((current) => {
      if (current[key] === value) return current;
      const next = { ...current, [key]: value };
      preferences.setDisplay(next);
      setApiLanguage(next.language);
      return next;
    });
  }, []);
  const setLanguage = useCallback((language: Language) => update('language', language), [update]);
  const setClock = useCallback((clock: DisplayPrefs['clock']) => update('clock', clock), [update]);
  const setCalendar = useCallback((calendar: DisplayPrefs['calendar']) => update('calendar', calendar), [update]);

  const value = useMemo<I18n>(
    () => ({ ...prefs, m: CATALOGUES[prefs.language], setLanguage, setClock, setCalendar }),
    [prefs, setLanguage, setClock, setCalendar],
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18n {
  const value = useContext(I18nContext);
  if (!value) throw new Error('useI18n must be used inside <I18nProvider>');
  return value;
}

/** Replaces {name} placeholders. */
export function interpolate(template: string, values: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (match, key: string) => (key in values ? String(values[key]) : match));
}
