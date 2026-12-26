import { repeat } from '@/repeats/__tests__/support';
import { savedBookings } from '@/riding/saved-bookings';

import type { Booking } from '../booking-types';
import { bookingApi, bookingKeys, setLeaveReminder } from '../bookings';
import { ApiError, NETWORK_ERROR } from '../client';
import { queryClient } from '../queries';
import type { Repeat } from '../repeat-types';
import { changeRepeat, repeatKeys } from '../repeats';

const mockPlain = new Map<string, string>();
jest.mock('expo-secure-store', () => ({ getItemAsync: jest.fn(async () => null), setItemAsync: jest.fn(async () => undefined), deleteItemAsync: jest.fn(async () => undefined) }));
jest.mock('expo-sqlite/kv-store', () => ({
  __esModule: true,
  default: {
    getItemSync: (key: string) => mockPlain.get(key) ?? null,
    setItemSync: (key: string, value: string) => void mockPlain.set(key, value),
    removeItemSync: (key: string) => void mockPlain.delete(key),
  },
}));

const lost = new ApiError({ status: 0, code: NETWORK_ERROR });
const shown = () => queryClient.getQueryData<Repeat>(repeatKeys.one('one'));

beforeEach(async () => {
  await savedBookings.clear();
  savedBookings.open('u-1');
  queryClient.clear();
  queryClient.setQueryData(repeatKeys.one('one'), repeat());
});
afterEach(() => jest.restoreAllMocks());
afterAll(() => queryClient.clear());

describe('changing a repeating booking', () => {
  /** What the server has when it is read again. */
  const readAgain = (now: Repeat) =>
    jest.spyOn(queryClient, 'invalidateQueries').mockImplementation(async (filters) => {
      if (JSON.stringify(filters?.queryKey) === JSON.stringify(repeatKeys.one('one'))) queryClient.setQueryData(repeatKeys.one('one'), now);
    });
  const paused = repeat({ status: 'PAUSED', version: 4 });
  const isPaused = ({ status }: Repeat) => status === 'PAUSED';

  it('shows the answer', async () => {
    await changeRepeat('u-1', 'one', async () => paused, isPaused);
    expect(shown()).toEqual(paused);
  });
  it('is content when the change was made although its answer was lost', async () => {
    readAgain(paused);
    await expect(changeRepeat('u-1', 'one', () => Promise.reject(lost), isPaused)).resolves.toBeUndefined();
    expect(shown()).toEqual(paused);
  });
  it('shows what was changed elsewhere, and says that this was not saved', async () => {
    const refusal = new ApiError({ status: 412, code: 'PRECONDITION_FAILED' });
    readAgain(repeat({ daysOfWeek: 1, version: 5 }));
    await expect(changeRepeat('u-1', 'one', () => Promise.reject(refusal), isPaused)).rejects.toBe(refusal);
    expect(shown()).toMatchObject({ daysOfWeek: 1, version: 5 });
  });
});

describe('the reminder to leave', () => {
  const booking = { id: 'b', status: 'CONFIRMED', walkMinutes: 10, pickup: { at: '2026-12-28T04:30:00Z' } } as Booking;
  const minutes = () => queryClient.getQueryData<Booking>(bookingKeys.booking('b'))?.walkMinutes ?? null;
  beforeEach(() => queryClient.setQueryData(bookingKeys.booking('b'), booking));

  it('changes before the server has answered', async () => {
    let answer!: (saved: Booking) => void;
    jest.spyOn(bookingApi, 'leaveReminder').mockReturnValue(new Promise((resolve) => (answer = resolve)) as never);
    const done = setLeaveReminder('u-1', booking, 20);
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(minutes()).toBe(20);
    answer({ ...booking, walkMinutes: 20 });
    await done;
    expect(minutes()).toBe(20);
  });
  it('goes back when it was not saved', async () => {
    jest.spyOn(bookingApi, 'leaveReminder').mockRejectedValue(lost);
    await expect(setLeaveReminder('u-1', booking, null)).rejects.toBe(lost);
    expect(minutes()).toBe(10);
  });
});

describe('the copy on the phone', () => {
  it('is replaced by the whole list, and one alone changes only itself', async () => {
    await savedBookings.keepRepeats('u-1', [repeat(), repeat({ id: 'two' })], true);
    await savedBookings.keepRepeats('u-1', [repeat({ status: 'PAUSED' })], false);
    const ids = (await savedBookings.loadRepeats('u-1')).map(({ id, status }) => `${id} ${status}`).sort();
    expect(ids).toEqual(['one PAUSED', 'two ACTIVE']);
    await savedBookings.keepRepeats('u-1', [], true);
    await expect(savedBookings.loadRepeats('u-1')).resolves.toEqual([]);
  });
  it('is gone after signing out', async () => {
    await savedBookings.keepRepeats('u-1', [repeat()], true);
    await savedBookings.clear();
    savedBookings.open('u-2');
    await expect(savedBookings.loadRepeats('u-2')).resolves.toEqual([]);
  });
});
