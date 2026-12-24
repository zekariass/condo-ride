/**
 * Who is using the app and in which role. Phone OTP sign-in arrives in M1; until then a developer preview
 * (only in development builds) lets us walk through the passenger and driver shells.
 *
 * The driver group is shown only when the server-provided capabilities allow it (technical design §17);
 * the server still enforces every capability on every call.
 */
import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';

import { tokenStore } from './token-store';

export type Mode = 'passenger' | 'driver';

export type Capability = 'CAN_PUBLISH_RIDES' | 'CASH_ELIGIBLE';

export type Session =
  | { status: 'signedOut' }
  | { status: 'signedIn'; firstName: string; capabilities: readonly Capability[]; mode: Mode };

interface SessionValue {
  session: Session;
  canDrive: boolean;
  /** Development builds only. */
  devSignIn(mode: Mode): void;
  switchMode(mode: Mode): void;
  signOut(): Promise<void>;
}

const SessionContext = createContext<SessionValue | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session>({ status: 'signedOut' });

  const value = useMemo<SessionValue>(() => {
    const canDrive = session.status === 'signedIn' && session.capabilities.includes('CAN_PUBLISH_RIDES');
    return {
      session,
      canDrive,
      devSignIn(mode) {
        if (!__DEV__) return;
        setSession({
          status: 'signedIn',
          firstName: 'Hana',
          capabilities: mode === 'driver' ? ['CAN_PUBLISH_RIDES', 'CASH_ELIGIBLE'] : [],
          mode,
        });
      },
      switchMode(mode) {
        if (session.status !== 'signedIn') return;
        if (mode === 'driver' && !canDrive) return;
        setSession({ ...session, mode });
      },
      async signOut() {
        await tokenStore.clear();
        setSession({ status: 'signedOut' });
      },
    };
  }, [session]);

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession must be used inside <SessionProvider>');
  return value;
}
