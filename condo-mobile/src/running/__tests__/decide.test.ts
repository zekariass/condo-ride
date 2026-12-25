import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { JoinDecision } from '@/api/run-types';

import { createDecider } from '../decide';

let serial = 0;
const send = jest.fn<Promise<JoinDecision>, [string, string, string]>();
const decide = createDecider({ newKey: () => `key-${++serial}`, send });
const problem = (code: string, status = 409) => new ApiError({ status, code });

beforeEach(() => send.mockReset());

it('accepts and declines', async () => {
  send.mockResolvedValueOnce({ bookingId: 'a', status: 'CONFIRMED' }).mockResolvedValueOnce({ bookingId: 'b', status: 'REJECTED' });
  await expect(decide('a', 'accept')).resolves.toBe('accepted');
  await expect(decide('b', 'reject')).resolves.toBe('declined');
});

it('uses the same key until there is an answer, and another one for the other choice', async () => {
  send.mockRejectedValue(new ApiError({ status: 0, code: NETWORK_ERROR }));
  await expect(decide('c', 'accept')).resolves.toBe('unknown');
  await expect(decide('c', 'accept')).resolves.toBe('unknown');
  await decide('c', 'reject');
  const keys = send.mock.calls.map(([, , key]) => key);
  expect(keys[0]).toBe(keys[1]);
  expect(keys[2]).not.toBe(keys[0]);
});

it('keeps the request when cash is not allowed now, and tries again as a new request', async () => {
  send.mockRejectedValue(problem('CASH_NOT_AVAILABLE'));
  await expect(decide('f', 'accept')).resolves.toBe('cash');
  await expect(decide('f', 'accept')).resolves.toBe('cash');
  expect(send.mock.calls[0][2]).not.toBe(send.mock.calls[1][2]);
});

it('says that a request is gone when it is too late, withdrawn or too close', async () => {
  for (const code of ['PICKUP_NOT_REACHABLE', 'INVALID_STATE']) {
    send.mockRejectedValueOnce(problem(code));
    await expect(decide('d', 'accept')).resolves.toBe('gone');
  }
  send.mockResolvedValueOnce({ bookingId: 'e', status: 'EXPIRED' });
  await expect(decide('e', 'accept')).resolves.toBe('gone');
});
