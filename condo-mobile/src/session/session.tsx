/**
 * Who is using the app and in which role (technical design §17).
 *
 * Phone OTP sign-in (P02) creates the session; on start the stored refresh token restores it. The driver group is
 * shown only when the server's capabilities allow it; the server still enforces every capability on every call.
 * Until driver onboarding (M2), development builds keep a driver preview that never talks to the server.
 */
import { createContext, useCallback, useContext, useEffect, useEffectEvent, useMemo, useState, type ReactNode } from 'react';

import { api, unwrap } from '@/api/client';
import { queryClient } from '@/api/queries';
import type { components } from '@/api/schema';
import { useI18n } from '@/i18n/i18n';
import type { DisplayPrefs } from '@/lib/format';

import { authTokens } from './auth-tokens';
import { restoreSession, type Restored } from './restore';
import { tokenStore } from './token-store';

export type Me = components['schemas']['MeResponse'];
export type SignedInSession = components['schemas']['Session'];
type MePatch = components['schemas']['MePatch'];

export type Mode = 'passenger' | 'driver';

export type Capability = 'CAN_PUBLISH_RIDES' | 'CASH_ELIGIBLE';

export type Session =
  | { status: 'restoring' }
  | { status: 'signedOut' }
  | { status: 'signedIn'; user: Me; mode: Mode; preview: boolean };

interface SessionValue {
  session: Session;
  canDrive: boolean;
  /** After POST /v1/auth/otp/verify; `clockOffsetMs` is `clockOffset` of that response. */
  signIn(result: SignedInSession, clockOffsetMs: number): Promise<void>;
  /** Development builds only, until driver onboarding exists (M2). */
  devPreviewDriver(): void;
  switchMode(mode: Mode): void;
  signOut(): Promise<void>;
  /** Saves display choices to the account so they follow the person to another phone. Best effort. */
  savePreferences(prefs: Partial<DisplayPrefs>): void;
}

const SessionContext = createContext<SessionValue | null>(null);

export function prefsOf(user: Me): DisplayPrefs {
  return {
    language: user.preferredLanguage === 'en' ? 'en' : 'am',
    clock: user.timeDisplay === 'INTERNATIONAL' ? 'international' : 'ethiopian',
    calendar: user.calendarDisplay === 'GREGORIAN' ? 'gregorian' : 'ethiopian',
  };
}

function patchOf(prefs: Partial<DisplayPrefs>): MePatch {
  return {
    ...(prefs.language ? { language: prefs.language } : {}),
    ...(prefs.clock ? { timeDisplay: prefs.clock === 'international' ? 'INTERNATIONAL' : 'ETHIOPIAN' } : {}),
    ...(prefs.calendar ? { calendarDisplay: prefs.calendar === 'gregorian' ? 'GREGORIAN' : 'ETHIOPIAN' } : {}),
  } as MePatch;
}

function differences(local: DisplayPrefs, server: DisplayPrefs): Partial<DisplayPrefs> {
  const out: Partial<DisplayPrefs> = {};
  if (local.language !== server.language) out.language = local.language;
  if (local.clock !== server.clock) out.clock = local.clock;
  if (local.calendar !== server.calendar) out.calendar = local.calendar;
  return out;
}

const PREVIEW_DRIVER: Me = {
  id: '00000000-0000-0000-0000-000000000000',
  phone: '',
  firstName: 'Hana',
  preferredLanguage: 'am',
  timeDisplay: 'ETHIOPIAN',
  calendarDisplay: 'ETHIOPIAN',
  status: 'ACTIVE',
  roles: ['PASSENGER', 'DRIVER'],
  capabilities: ['CAN_PUBLISH_RIDES', 'CASH_ELIGIBLE'],
  version: 0,
};

export function SessionProvider({ children }: { children: ReactNode }) {
  const { language, clock, calendar, setLanguage, setClock, setCalendar } = useI18n();
  const [session, setSession] = useState<Session>({ status: 'restoring' });

  const showSignedIn = useCallback((user: Me) => {
    setSession((current) => ({
      status: 'signedIn',
      user,
      mode: current.status === 'signedIn' && !current.preview ? current.mode : 'passenger',
      preview: false,
    }));
  }, []);

  const endLocally = useCallback(() => {
    queryClient.clear();
    setSession({ status: 'signedOut' });
  }, []);

  const pushPreferences = useCallback(
    async (prefs: Partial<DisplayPrefs>) => {
      if (Object.keys(prefs).length === 0) return;
      try {
        const user = await unwrap(api.PATCH('/v1/me', { body: patchOf(prefs) }));
        await tokenStore.setProfile(user);
        setSession((current) => (current.status === 'signedIn' && !current.preview ? { ...current, user } : current));
      } catch {
        // Kept on this phone only until the next start or sign-in, which adopt the account's choices: a change
        // made while offline is lost. Acceptable; saving is immediate whenever there is a network.
      }
    },
    [],
  );

  /** The account's display choices replace this phone's, so they follow the person to another phone. */
  const adoptPreferences = useCallback(
    (prefs: DisplayPrefs) => {
      setLanguage(prefs.language);
      setClock(prefs.clock);
      setCalendar(prefs.calendar);
    },
    [setLanguage, setClock, setCalendar],
  );

  const onRestored = useEffectEvent((restored: Restored) => {
    if (!restored) {
      setSession({ status: 'signedOut' });
      return;
    }
    // Offline (last profile seen): keep this phone's choices; requests refresh again when the network is back.
    showSignedIn(restored.user);
    if (restored.fromServer) adoptPreferences(prefsOf(restored.user));
  });

  // Restore once on start.
  useEffect(() => {
    authTokens.onSessionEnded(endLocally);
    let cancelled = false;
    void restoreSession().then((restored) => {
      if (!cancelled) onRestored(restored);
    });
    return () => {
      cancelled = true;
    };
  }, [endLocally]);

  const value = useMemo<SessionValue>(() => {
    const canDrive = session.status === 'signedIn' && session.user.capabilities.includes('CAN_PUBLISH_RIDES');
    return {
      session,
      canDrive,
      async signIn(result, clockOffsetMs) {
        await authTokens.adopt(result, clockOffsetMs);
        await tokenStore.setProfile(result.user);
        const server = prefsOf(result.user);
        if (result.newUser) {
          // The account was just created with defaults and the language sent; send the choices made before signing in.
          void pushPreferences(differences({ language, clock, calendar }, server));
        } else {
          // A returning person gets the choices saved on their account.
          adoptPreferences(server);
        }
        setSession({ status: 'signedIn', user: result.user, mode: 'passenger', preview: false });
      },
      devPreviewDriver() {
        if (!__DEV__) return;
        setSession({ status: 'signedIn', user: PREVIEW_DRIVER, mode: 'driver', preview: true });
      },
      switchMode(mode) {
        if (session.status !== 'signedIn') return;
        if (mode === 'driver' && !canDrive) return;
        setSession({ ...session, mode });
      },
      async signOut() {
        if (session.status === 'signedIn' && !session.preview) {
          const refreshToken = await tokenStore.getRefreshToken();
          if (refreshToken) {
            // Best effort: the server revokes the token family; signing out on the phone never waits for the network.
            api.POST('/v1/auth/logout', { body: { refreshToken } }).catch(() => {});
          }
        }
        await authTokens.clear();
        endLocally();
      },
      savePreferences(prefs) {
        if (session.status === 'signedIn' && !session.preview) void pushPreferences(prefs);
      },
    };
  }, [session, language, clock, calendar, adoptPreferences, pushPreferences, endLocally]);

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession must be used inside <SessionProvider>');
  return value;
}
