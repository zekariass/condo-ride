import type { ManifestPassenger } from '@/api/run-types';

import { bookedNet } from '../estimate';

jest.mock('@/api/rides', () => ({}));

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const rider = (amountMinor: number, status: ManifestPassenger['status'] = 'CONFIRMED') => ({ status, payable: etb(amountMinor) });

it('takes the same share off the booked fares as the server does off all seats', () => {
  const full = { passengerFares: etb(18000), driverNet: etb(16200) };
  expect(bookedNet([rider(4500), rider(4500), rider(3500)], full)).toEqual(etb(11300));
  expect(bookedNet([rider(4500), rider(4500, 'NO_SHOW')], full)).toEqual(etb(4100));
  expect(bookedNet([], full)).toEqual(etb(0));
  expect(bookedNet([rider(4500)], { passengerFares: etb(0), driverNet: etb(0) })).toEqual(etb(0));
});
