import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Booking, CancellationPreview } from '@/api/booking-types';

import { cancelBooking, type CancelPorts } from '../cancel';

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const FREE: CancellationPreview = { previewToken: 't-1', expiresAt: '', fee: etb(0), refund: etb(0), countsAgainstPassenger: false };
const DONE = { id: 'b-1', status: 'CANCELLED' } as Booking;
const changed = new ApiError({ status: 409, code: 'QUOTE_CHANGED' });

function ports(send: jest.Mock, preview: CancellationPreview = { ...FREE, previewToken: 't-2' }): CancelPorts {
  let keys = 0;
  return { newKey: () => `key-${++keys}`, send, preview: jest.fn(async () => preview) };
}

it('cancels with the token of the terms shown', async () => {
  const send = jest.fn(async () => DONE);
  await expect(cancelBooking(FREE, null, ports(send))).resolves.toEqual({ result: 'cancelled', booking: DONE });
  expect(send).toHaveBeenCalledWith({ key: 'key-1', previewToken: 't-1' });
});

it('goes on without asking when only the token had run out', async () => {
  const send = jest.fn().mockRejectedValueOnce(changed).mockResolvedValueOnce(DONE);
  await expect(cancelBooking(FREE, null, ports(send))).resolves.toMatchObject({ result: 'cancelled' });
  expect(send).toHaveBeenLastCalledWith({ key: 'key-2', previewToken: 't-2' });
});

it.each([
  ['a fee', { fee: etb(2250) }],
  ['a late cancellation', { countsAgainstPassenger: true }],
])('asks again when the new terms have %s', async (_name, change) => {
  const preview = { ...FREE, ...change, previewToken: 't-2' };
  const send = jest.fn().mockRejectedValue(changed);
  await expect(cancelBooking(FREE, null, ports(send, preview))).resolves.toEqual({ result: 'termsChanged', preview });
  expect(send).toHaveBeenCalledTimes(1);
});

it('repeats a cancellation without an answer with the same key and token', async () => {
  const send = jest.fn().mockRejectedValueOnce(new ApiError({ status: 0, code: NETWORK_ERROR })).mockResolvedValueOnce(DONE);
  const first = await cancelBooking(FREE, null, ports(send));
  if (first.result !== 'failed') throw new Error('expected a failure');
  await cancelBooking({ ...FREE, previewToken: 't-9' }, first.attempt, ports(send));
  expect(send.mock.calls[1]).toEqual(send.mock.calls[0]);
});
