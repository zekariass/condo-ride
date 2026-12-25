import { api } from '@/api/client';

import { authTokens } from '../auth-tokens';
import { restoreSession, RESTORE_TIMEOUT_MS } from '../restore';
import { tokenStore } from '../token-store';

jest.mock('../auth-tokens', () => ({ authTokens: { refresh: jest.fn() } }));

jest.mock('../token-store', () => ({
  tokenStore: {
    getRefreshToken: jest.fn(async () => 'refresh-0'),
    getProfile: jest.fn(async () => null),
    setProfile: jest.fn(async () => {}),
  },
}));

const refresh = jest.mocked(authTokens.refresh);
const getProfile = jest.mocked(tokenStore.getProfile);
const get = jest.spyOn(api, 'GET');

const cached = { id: 'u-1', firstName: 'Abebe' };
const fresh = { id: 'u-1', firstName: 'Abebe K.' };

function never<T>(): Promise<T> {
  return new Promise<T>(() => {});
}

beforeEach(() => {
  jest.useFakeTimers();
  refresh.mockReset();
  get.mockReset();
  getProfile.mockResolvedValue(cached as never);
});

afterEach(() => {
  jest.useRealTimers();
});

it('opens with the last profile when the refresh does not answer in time', async () => {
  refresh.mockReturnValue(never());

  const restoring = restoreSession();
  await jest.advanceTimersByTimeAsync(RESTORE_TIMEOUT_MS);

  await expect(restoring).resolves.toEqual({ user: cached, fromServer: false });
  expect(get).not.toHaveBeenCalled();
});

it('signs out when the refresh does not answer in time and there is no profile', async () => {
  getProfile.mockResolvedValue(null);
  refresh.mockReturnValue(never());

  const restoring = restoreSession();
  await jest.advanceTimersByTimeAsync(RESTORE_TIMEOUT_MS);

  await expect(restoring).resolves.toBeNull();
});

it('aborts a profile request that does not answer in time and opens with the last profile', async () => {
  refresh.mockResolvedValue({ ok: true, accessToken: 'access-1' });
  let signal: AbortSignal | undefined;
  get.mockImplementation(((_path: string, init: { signal: AbortSignal }) => {
    signal = init.signal;
    return never();
  }) as never);

  const restoring = restoreSession();
  await jest.advanceTimersByTimeAsync(RESTORE_TIMEOUT_MS);

  await expect(restoring).resolves.toEqual({ user: cached, fromServer: false });
  expect(signal?.aborted).toBe(true);
});

it('uses the server profile when both answer', async () => {
  refresh.mockResolvedValue({ ok: true, accessToken: 'access-1' });
  get.mockImplementation((() =>
    Promise.resolve({ data: fresh, error: undefined, response: new Response(null, { status: 200 }) })) as never);

  await expect(restoreSession()).resolves.toEqual({ user: fresh, fromServer: true });
  expect(tokenStore.setProfile).toHaveBeenCalledWith(fresh);
});

it('signs out when the server rejects the refresh token', async () => {
  refresh.mockResolvedValue({ ok: false, reason: 'rejected' });

  await expect(restoreSession()).resolves.toBeNull();
});
