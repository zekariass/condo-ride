/**
 * Access and refresh tokens outside React, so the API client can use them (technical design §20.1).
 *
 * The refresh token rotates on every use and reuse revokes the whole family on the server, so refreshes are
 * single-flight: concurrent callers share one request. A rejected refresh ends the session; a network failure
 * keeps the refresh token for the next attempt.
 *
 * Signing in and signing out start a new epoch. A refresh that was in flight when the epoch changed discards its
 * result, so a late response can neither bring back a session the person signed out of nor overwrite a newer
 * sign-in. Writes to the secure store run one at a time, so that check and the write it guards cannot interleave
 * with a sign-out.
 */
import { api, ApiError, clockOffset, NETWORK_ERROR, setAuthHandler, unwrap } from '@/api/client';
import type { components } from '@/api/schema';

import { tokenStore } from './token-store';

export type Tokens = components['schemas']['Tokens'];

/** Refresh this long before the access token expires, to absorb clock skew and slow networks. */
const EXPIRY_MARGIN_MS = 30_000;

export type RefreshResult = { ok: true; accessToken: string } | { ok: false; reason: 'rejected' | 'offline' };

/** `expiresAt` is by the device clock: the server's expiry moved by the server-minus-device clock offset. */
let access: { token: string; expiresAt: number } | null = null;
let inflight: Promise<RefreshResult> | null = null;
let onEnded: () => void = () => {};
let epoch = 0;
let writes: Promise<void> = Promise.resolve();

/** Runs `write` after every earlier store write has settled. */
function serially(write: () => Promise<void>): Promise<void> {
  const next = writes.then(write, write);
  writes = next.catch(() => {});
  return next;
}

function keep(tokens: Tokens, clockOffsetMs: number): Promise<void> {
  access = { token: tokens.accessToken, expiresAt: Date.parse(tokens.accessTokenExpiresAt) - clockOffsetMs };
  return tokenStore.setRefreshToken(tokens.refreshToken);
}

function usable(): string | null {
  return access && access.expiresAt - Date.now() > EXPIRY_MARGIN_MS ? access.token : null;
}

/** What callers of a refresh made stale by sign-in or sign-out get: whatever the new epoch holds. */
function superseded(): RefreshResult {
  const token = usable();
  return token ? { ok: true, accessToken: token } : { ok: false, reason: 'rejected' };
}

async function doRefresh(): Promise<RefreshResult> {
  const started = epoch;
  const refreshToken = await tokenStore.getRefreshToken();
  if (!refreshToken) return { ok: false, reason: 'rejected' };
  try {
    const deviceId = await tokenStore.deviceId();
    const request = api.POST('/v1/auth/token/refresh', { body: { refreshToken, deviceId } });
    const tokens = await unwrap(request);
    const offset = clockOffset((await request).response);
    let kept = false;
    await serially(async () => {
      if (epoch !== started) return;
      kept = true;
      await keep(tokens, offset);
    });
    return kept ? { ok: true, accessToken: tokens.accessToken } : superseded();
  } catch (error) {
    if (epoch !== started) return superseded();
    const transient =
      error instanceof ApiError && (error.code === NETWORK_ERROR || error.problem.status >= 500 || error.problem.status === 429);
    if (transient) return { ok: false, reason: 'offline' };
    await authTokens.clear();
    onEnded();
    return { ok: false, reason: 'rejected' };
  }
}

export const authTokens = {
  /**
   * Keeps the tokens of a new sign-in. `clockOffsetMs` is the server-minus-device clock offset of the response
   * that carried them (`clockOffset`), so a wrong phone clock does not make the access token look expired.
   */
  adopt(tokens: Tokens, clockOffsetMs = 0): Promise<void> {
    epoch += 1;
    return serially(() => keep(tokens, clockOffsetMs));
  },

  refresh(): Promise<RefreshResult> {
    inflight ??= doRefresh().finally(() => {
      inflight = null;
    });
    return inflight;
  },

  clear(): Promise<void> {
    epoch += 1;
    access = null;
    return serially(() => tokenStore.clear());
  },

  /** Called when the server ends the session (refresh rejected: expired, revoked, signed in elsewhere). */
  onSessionEnded(listener: () => void): void {
    onEnded = listener;
  },
};

setAuthHandler({
  async accessToken() {
    const token = usable();
    if (token) return token;
    if (!access && !(await tokenStore.getRefreshToken())) return null;
    const result = await authTokens.refresh();
    return result.ok ? result.accessToken : null;
  },
  async refreshAfterRejection(rejected) {
    // Another request may already have refreshed while this one was in flight.
    if (access && access.token !== rejected) return usable();
    access = null;
    const result = await authTokens.refresh();
    return result.ok ? result.accessToken : null;
  },
});
