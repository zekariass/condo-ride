/**
 * When this phone's push address is given to the server and when it is taken back. No native code here: push.ts
 * provides the ports.
 */

/** `off`: may be asked for. `blocked`: only the phone's settings can change it. */
export type Permission = 'on' | 'off' | 'blocked';

/** What the server was last told, for whom and when. */
export interface Registered {
  userId: string;
  token: string;
  appVersion: string;
  at: number;
}

export interface RegistrationPorts {
  permission(): Promise<Permission>;
  /** Asks Expo for this phone's address; fails without a network. */
  token(): Promise<string>;
  /** `''` takes the address back. */
  tell(token: string): Promise<void>;
  registered(): Registered | null;
  remember(registered: Registered | null): void;
  now(): number;
  /** Still the person this began for: signing out does not wait for an answer. */
  current(): boolean;
}

/** The server treats a phone not heard of for a week as unreachable and sends SMS instead. */
const FRESH_MS = 24 * 3_600_000;

export function permissionOf({ granted, canAskAgain, provisional }: { granted: boolean; canAskAgain: boolean; provisional: boolean }): Permission {
  if (granted || provisional) return 'on';
  return canAskAgain ? 'off' : 'blocked';
}

/** Best effort: whatever fails is tried again when the app comes to the front. Never asks for permission. */
export async function syncRegistration(userId: string, appVersion: string, ports: RegistrationPorts): Promise<Permission> {
  const permission = await ports.permission();
  const last = ports.registered();
  const own = last?.userId === userId ? last : null;
  try {
    if (permission === 'on') {
      const token = await ports.token();
      const known = own && own.token === token && own.appVersion === appVersion && ports.now() - own.at < FRESH_MS;
      if (!known && ports.current()) {
        await ports.tell(token);
        if (ports.current()) ports.remember({ userId, token, appVersion, at: ports.now() });
      }
    } else if (own && ports.current()) {
      // Turned off in the phone's settings.
      await ports.tell('');
      if (ports.current()) ports.remember(null);
    }
  } catch {
    // No network, or the server did not take it.
  }
  return permission;
}
