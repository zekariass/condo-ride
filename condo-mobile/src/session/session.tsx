/**
 * Who is using the app and in which role (technical design §17).
 *
 * Phone OTP sign-in (P02) creates the session; on start the stored refresh token restores it. The driver group is
 * shown to people with the DRIVER role (given on first approval); publishing also needs CAN_PUBLISH_RIDES, which
 * comes and goes with documents and vehicles. The server still enforces every capability on every call.
 */
import { createContext, useCallback, useContext, useEffect, useEffectEvent, useMemo, useState, type ReactNode } from 'react';

import { api, unwrap } from '@/api/client';
import { forgetDriverPhotos } from '@/api/driver-photos';
import { queryClient } from '@/api/queries';
import type { components } from '@/api/schema';
import { useI18n } from '@/i18n/i18n';
import type { DisplayPrefs } from '@/lib/format';
import { push } from '@/push/push';
import { clearCopies } from '@/my-data/copy';
import { savedBookings } from '@/riding/saved-bookings';
import { runSession } from '@/running/runs';
import { sosKeeper } from '@/safety/keeper';
import { closedAccount } from '@/storage/closed-account';
import { rideSearchStore } from '@/storage/ride-search';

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
  /** `kept`: this sign-in stopped the deletion of the account. Until the app starts again. */
  | { status: 'signedIn'; user: Me; mode: Mode; kept?: boolean };

interface SessionValue {
  session: Session;
  /** Has the DRIVER role: the driver tabs are available. */
  canDrive: boolean;
  /** The server allows publishing rides now. */
  canPublish: boolean;
  /** After POST /v1/auth/otp/verify; `clockOffsetMs` is `clockOffset` of that response. */
  signIn(result: SignedInSession, clockOffsetMs: number): Promise<void>;
  /** Reads /v1/me again, for example when an approval has just been seen. Best effort. */
  refreshUser(): Promise<void>;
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

export function SessionProvider({ children }: { children: ReactNode }) {
  const { language, clock, calendar, setLanguage, setClock, setCalendar } = useI18n();
  const [session, setSession] = useState<Session>({ status: 'restoring' });

  const showSignedIn = useCallback((user: Me) => {
    setSession((current) => ({
      status: 'signedIn',
      user,
      mode: current.status === 'signedIn' ? current.mode : 'passenger',
    }));
  }, []);

  const endLocally = useCallback(() => {
    queryClient.clear();
    // PINs, QR codes and where this person travels do not stay on the phone.
    void savedBookings.clear();
    rideSearchStore.clear();
    clearCopies();
    forgetDriverPhotos();
    push.close();
    sosKeeper.clear();
    // Stops sharing the position. Unsent actions of a trip outlive a session that ended by itself, not a sign-out.
    runSession.close();
    setSession({ status: 'signedOut' });
  }, []);

  const pushPreferences = useCallback(
    async (prefs: Partial<DisplayPrefs>) => {
      if (Object.keys(prefs).length === 0) return;
      try {
        const user = await unwrap(api.PATCH('/v1/me', { body: patchOf(prefs) }));
        await tokenStore.setProfile(user);
        setSession((current) => (current.status === 'signedIn' ? { ...current, user } : current));
      } catch {
        // Kept on this phone only until the next start or sign-in, which adopt the account's choices: a change
        // made while offline is lost. Acceptable; saving is immediate whenever there is a network.
      }
    },
    [],
  );

  const refreshUser = useCallback(async () => {
    try {
      const user = await unwrap(api.GET('/v1/me'));
      await tokenStore.setProfile(user);
      setSession((current) => (current.status === 'signedIn' && current.user.id === user.id ? { ...current, user } : current));
    } catch {
      // The profile shown stays; the next refresh or start reads it again.
    }
  }, []);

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
      void savedBookings.clear();
      runSession.close();
      push.close();
      setSession({ status: 'signedOut' });
      return;
    }
    savedBookings.open(restored.user.id);
    runSession.open(restored.user.id);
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
    const canDrive = session.status === 'signedIn' && session.user.roles.includes('DRIVER');
    const canPublish = session.status === 'signedIn' && session.user.capabilities.includes('CAN_PUBLISH_RIDES');
    return {
      session,
      canDrive,
      canPublish,
      refreshUser,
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
        savedBookings.open(result.user.id);
        runSession.open(result.user.id);
        closedAccount.forget();
        setSession({ status: 'signedIn', user: result.user, mode: 'passenger', kept: result.restored });
      },
      switchMode(mode) {
        if (session.status !== 'signedIn') return;
        if (mode === 'driver' && !canDrive) return;
        setSession({ ...session, mode });
      },
      async signOut() {
        if (session.status === 'signedIn') {
          const refreshToken = await tokenStore.getRefreshToken();
          if (refreshToken) {
            // Best effort: the server revokes the token family; signing out on the phone never waits for the network.
            api.POST('/v1/auth/logout', { body: { refreshToken } }).catch(() => {});
          }
        }
        // Before anything that takes time: nothing of a running trip is sent or shared after this.
        runSession.clear();
        await authTokens.clear();
        endLocally();
        await savedBookings.clear();
      },
      savePreferences(prefs) {
        if (session.status === 'signedIn') void pushPreferences(prefs);
      },
    };
  }, [session, language, clock, calendar, adoptPreferences, pushPreferences, refreshUser, endLocally]);

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession must be used inside <SessionProvider>');
  return value;
}
