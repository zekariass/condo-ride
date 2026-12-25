import Storage from 'expo-sqlite/kv-store';

import type { Booking } from '@/api/booking-types';

import { savedBookings } from '../saved-bookings';

const mockSecure = new Map<string, string>();
const mockPlain = new Map<string, string>();

jest.mock('expo-secure-store', () => ({
  AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY: 'AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY',
  getItemAsync: jest.fn(async (key: string) => mockSecure.get(key) ?? null),
  setItemAsync: jest.fn(async (key: string, value: string) => void mockSecure.set(key, value)),
  deleteItemAsync: jest.fn(async (key: string) => void mockSecure.delete(key)),
}));
jest.mock('expo-sqlite/kv-store', () => ({
  __esModule: true,
  default: {
    getItemSync: jest.fn((key: string) => mockPlain.get(key) ?? null),
    setItemSync: jest.fn((key: string, value: string) => void mockPlain.set(key, value)),
    removeItemSync: jest.fn((key: string) => void mockPlain.delete(key)),
  },
}));

const booking = (id: string, pin: string, extra: Partial<Booking> = {}) =>
  ({ id, code: `CR-${id}`, status: 'CONFIRMED', pickup: { at: `2026-12-26T0${id.length}:00:00Z` }, boarding: { pin, qrPayload: `v1.qr-${id}` }, ...extra }) as Booking;
const A = booking('a', '4821');
const B = booking('bb', '9034');

beforeEach(async () => {
  await savedBookings.clear();
  mockSecure.clear();
  mockPlain.clear();
  savedBookings.open('u-1');
});

it('shows code, PIN and QR again without the server', async () => {
  await savedBookings.keep('u-1', [B, A], true);
  await expect(savedBookings.load('u-1')).resolves.toEqual([A, B]);
});

it('writes PIN and QR to the secure store only', async () => {
  await savedBookings.keep('u-1', [A], true);
  const plain = [...mockPlain.values()].join();
  expect(plain).toContain('CR-a');
  expect(plain).not.toContain('4821');
  expect(plain).not.toContain('v1.qr');
  expect([...mockSecure.values()].join()).toContain('4821');
});

it('forgets the PIN of a booking that was cancelled or is no longer upcoming', async () => {
  await savedBookings.keep('u-1', [A, B], true);
  await savedBookings.keep('u-1', [{ ...A, status: 'CANCELLED', boarding: undefined }], false);
  expect(mockSecure.has('boarding.a')).toBe(false);
  expect(mockSecure.has('boarding.bb')).toBe(true);

  await savedBookings.keep('u-1', [], true);
  expect([...mockSecure.values()].join()).not.toContain('9034');
  await expect(savedBookings.load('u-1')).resolves.toEqual([]);
});

it('forgets the PIN once the booking is no longer CONFIRMED, and keeps the rest of it', async () => {
  await savedBookings.keep('u-1', [A, B], true);
  const boarded = { ...A, status: 'BOARDED', boarding: undefined } as Booking;
  await savedBookings.keep('u-1', [boarded], false);
  expect(mockSecure.has('boarding.a')).toBe(false);
  const [first] = await savedBookings.load('u-1');
  expect(first).toMatchObject({ id: 'a', status: 'BOARDED' });
  expect(first.boarding).toBeUndefined();
});

describe('signing out', () => {
  it('removes everything', async () => {
    await savedBookings.keep('u-1', [A, B], true);
    await savedBookings.clear();
    expect(mockSecure.size).toBe(0);
    expect(mockPlain.size).toBe(0);
    await expect(savedBookings.load('u-1')).resolves.toEqual([]);
  });

  it('also removes what is still being written, and what arrives afterwards', async () => {
    const writing = savedBookings.keep('u-1', [A, B], true);
    const clearing = savedBookings.clear();
    const late = savedBookings.keep('u-1', [A], false);
    await Promise.all([writing, clearing, late]);
    expect(mockSecure.size).toBe(0);
    expect(mockPlain.size).toBe(0);
  });

  it('is finished at the next start when a deletion failed', async () => {
    await savedBookings.keep('u-1', [A], true);
    const { deleteItemAsync } = jest.requireMock('expo-secure-store') as { deleteItemAsync: jest.Mock };
    deleteItemAsync.mockRejectedValueOnce(new Error('Keychain locked'));
    await savedBookings.clear();
    expect(mockSecure.has('boarding.a')).toBe(true);
    await savedBookings.clear();
    expect(mockSecure.size).toBe(0);
  });
});

it('shows nothing to another person and removes what the first one left', async () => {
  await savedBookings.keep('u-1', [A], true);
  savedBookings.open('u-2');
  await expect(savedBookings.load('u-2')).resolves.toEqual([]);
  expect(mockSecure.size).toBe(0);
  await savedBookings.keep('u-1', [A], true);
  expect(mockSecure.size).toBe(0);
});

it('survives an unreadable list', async () => {
  Storage.setItemSync('bookings.saved.v1', '{');
  await expect(savedBookings.load('u-1')).resolves.toEqual([]);
});
