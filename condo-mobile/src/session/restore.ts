/**
 * Restoring the session on start from the stored refresh token (technical design §17). The splash screen stays
 * up until this settles, so every network step has a deadline; a step that misses it counts as offline and the
 * app opens with the last profile seen, if there is one.
 */
import { api, unwrap } from '@/api/client';
import type { components } from '@/api/schema';

import { authTokens, type RefreshResult } from './auth-tokens';
import { tokenStore } from './token-store';

type Me = components['schemas']['MeResponse'];

export const RESTORE_TIMEOUT_MS = 8_000;

/** `fromServer`: the profile was just read from the server, so its preferences are the account's current ones. */
export type Restored = { user: Me; fromServer: boolean } | null;

const OFFLINE: RefreshResult = { ok: false, reason: 'offline' };

/** `work`, or `late()` once `ms` have passed. */
function deadline<T>(work: Promise<T>, ms: number, late: () => T): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<T>((resolve) => {
    timer = setTimeout(() => resolve(late()), ms);
  });
  return Promise.race([work, timeout]).finally(() => clearTimeout(timer));
}

export async function restoreSession(): Promise<Restored> {
  if (!(await tokenStore.getRefreshToken())) return null;
  const cached = await tokenStore.getProfile<Me>();
  const offline: Restored = cached ? { user: cached, fromServer: false } : null;

  // The refresh is not aborted when it runs late: the server may already have rotated the token, and dropping that
  // response would lose the new one (presenting the old one again revokes the family). It finishes in the
  // background; the next request shares it.
  const refreshed = await deadline(authTokens.refresh(), RESTORE_TIMEOUT_MS, () => OFFLINE);
  if (!refreshed.ok) return refreshed.reason === 'offline' ? offline : null;

  const controller = new AbortController();
  try {
    const user = await deadline(unwrap(api.GET('/v1/me', { signal: controller.signal })), RESTORE_TIMEOUT_MS, () => {
      controller.abort();
      return null;
    });
    if (!user) return offline;
    await tokenStore.setProfile(user);
    return { user, fromServer: true };
  } catch {
    return offline;
  }
}
