import { api, setAuthHandler, type AuthHandler } from '@/api/client';

import { authTokens } from '../auth-tokens';
import { tokenStore } from '../token-store';

jest.mock('@/api/client', () => ({ ...jest.requireActual('@/api/client'), setAuthHandler: jest.fn() }));

jest.mock('../token-store', () => {
  const store: { refresh: string | null } = { refresh: null };
  return {
    tokenStore: {
      getRefreshToken: jest.fn(async () => store.refresh),
      setRefreshToken: jest.fn(async (token: string) => {
        store.refresh = token;
      }),
      clear: jest.fn(async () => {
        store.refresh = null;
      }),
      deviceId: jest.fn(async () => 'device-123'),
      getProfile: jest.fn(async () => null),
      setProfile: jest.fn(async () => {}),
    },
  };
});

const post = jest.spyOn(api, 'POST');
/** What the API client asks for a bearer token. */
const handler: AuthHandler = jest.mocked(setAuthHandler).mock.calls[0][0]!;

/** `now` is the clock the tokens are issued by (the server's). */
function tokens(n: number, now = Date.now()) {
  const later = new Date(now + 15 * 60_000).toISOString();
  return { accessToken: `access-${n}`, accessTokenExpiresAt: later, refreshToken: `refresh-${n}`, refreshTokenExpiresAt: later };
}

function response(serverNow?: number) {
  return new Response(null, {
    status: 200,
    headers: serverNow === undefined ? {} : { Date: new Date(serverNow).toUTCString() },
  });
}

function ok(body: unknown, serverNow?: number) {
  return Promise.resolve({ data: body, error: undefined, response: response(serverNow) });
}

/** A refresh response the test releases by hand. */
function held() {
  let release!: (body: unknown) => void;
  const result = new Promise((resolve) => {
    release = (body) => resolve({ data: body, error: undefined, response: response() });
  });
  return { result, release };
}

async function untilPosted() {
  for (let i = 0; i < 50 && post.mock.calls.length === 0; i++) await new Promise((r) => setTimeout(r, 0));
  expect(post).toHaveBeenCalled();
}

const TWENTY_MINUTES = 20 * 60_000;

function problem(status: number, code: string) {
  return Promise.resolve({ data: undefined, error: { status, code }, response: new Response(null, { status }) });
}

beforeEach(async () => {
  post.mockReset();
  await authTokens.clear();
  await tokenStore.setRefreshToken('refresh-0');
});

it('shares one refresh between concurrent callers, so the rotating token is used once', async () => {
  post.mockImplementation((() => ok(tokens(1))) as never);

  const results = await Promise.all([authTokens.refresh(), authTokens.refresh(), authTokens.refresh()]);

  expect(post).toHaveBeenCalledTimes(1);
  expect(post).toHaveBeenCalledWith('/v1/auth/token/refresh', {
    body: { refreshToken: 'refresh-0', deviceId: 'device-123' },
  });
  expect(results.every((r) => r.ok && r.accessToken === 'access-1')).toBe(true);
  expect(await tokenStore.getRefreshToken()).toBe('refresh-1');
});

it('ends the session when the server rejects the refresh token', async () => {
  const ended = jest.fn();
  authTokens.onSessionEnded(ended);
  post.mockImplementation((() => problem(401, 'UNAUTHENTICATED')) as never);

  const result = await authTokens.refresh();

  expect(result).toEqual({ ok: false, reason: 'rejected' });
  expect(ended).toHaveBeenCalledTimes(1);
  expect(await tokenStore.getRefreshToken()).toBeNull();
});

it('keeps the refresh token when the network fails', async () => {
  const ended = jest.fn();
  authTokens.onSessionEnded(ended);
  post.mockImplementation((() => Promise.reject(new TypeError('Network request failed'))) as never);

  const result = await authTokens.refresh();

  expect(result).toEqual({ ok: false, reason: 'offline' });
  expect(ended).not.toHaveBeenCalled();
  expect(await tokenStore.getRefreshToken()).toBe('refresh-0');
});

it('discards a refresh that resolves after sign-out, so the session does not come back', async () => {
  const ended = jest.fn();
  authTokens.onSessionEnded(ended);
  const pending = held();
  post.mockImplementation((() => pending.result) as never);

  const refreshing = authTokens.refresh();
  await untilPosted();
  await authTokens.clear();
  pending.release(tokens(1));

  expect(await refreshing).toEqual({ ok: false, reason: 'rejected' });
  expect(await tokenStore.getRefreshToken()).toBeNull();
  expect(await handler.accessToken()).toBeNull();
  expect(post).toHaveBeenCalledTimes(1);
  expect(ended).not.toHaveBeenCalled();
});

it('keeps a newer sign-in when an older refresh resolves late', async () => {
  const pending = held();
  post.mockImplementation((() => pending.result) as never);

  const refreshing = authTokens.refresh();
  await untilPosted();
  await authTokens.adopt(tokens(2));
  pending.release(tokens(1));

  expect(await refreshing).toEqual({ ok: true, accessToken: 'access-2' });
  expect(await tokenStore.getRefreshToken()).toBe('refresh-2');
  expect(await handler.accessToken()).toBe('access-2');
});

it('judges a refreshed token by the server clock when the phone clock is fast', async () => {
  const serverNow = Date.now() - TWENTY_MINUTES;
  post.mockImplementation((() => ok(tokens(1, serverNow), serverNow)) as never);

  await authTokens.refresh();

  // By the phone's clock the token expired five minutes ago; by the server's it has fifteen minutes left.
  expect(await handler.accessToken()).toBe('access-1');
  expect(post).toHaveBeenCalledTimes(1);
});

it('judges a signed-in token by the clock offset of the verify response', async () => {
  const serverNow = Date.now() - TWENTY_MINUTES;

  await authTokens.adopt(tokens(1, serverNow), serverNow - Date.now());

  expect(await handler.accessToken()).toBe('access-1');
  expect(post).not.toHaveBeenCalled();
});

it('trusts the phone clock when the refresh response has no Date header', async () => {
  const serverNow = Date.now() - TWENTY_MINUTES;
  post.mockImplementationOnce((() => ok(tokens(1, serverNow))) as never);
  post.mockImplementationOnce((() => ok(tokens(2))) as never);

  await authTokens.refresh();

  // Looks expired by the phone clock, so the next call refreshes first.
  expect(await handler.accessToken()).toBe('access-2');
  expect(post).toHaveBeenCalledTimes(2);
});
