import type { SavedRoute } from '../alert-types';
import { alertApi, alertKeys, createAlert, switchAlert } from '../alerts';
import { ApiError, NETWORK_ERROR } from '../client';
import { queryClient } from '../queries';

const alert = (id: string, more: Partial<SavedRoute> = {}): SavedRoute => ({
  id,
  origin: { placeId: 'a', nameEn: 'a', nameAm: 'a' },
  destination: { placeId: 'b', nameEn: 'b', nameAm: 'b' },
  daysOfWeek: 31,
  windowStart: '07:00',
  windowEnd: '08:30',
  seats: 1,
  maxWalkMeters: 500,
  alertsEnabled: true,
  createdAt: '2026-12-25T06:00:00Z',
  version: 3,
  ...more,
});
const body = { originPlaceId: 'a', destinationPlaceId: 'b', daysOfWeek: 31, windowStart: '07:00', windowEnd: '08:30' };
const shown = () => queryClient.getQueryData<SavedRoute[]>(alertKeys.list)!;
const update = jest.spyOn(alertApi, 'update');
const create = jest.spyOn(alertApi, 'create');
const list = jest.spyOn(alertApi, 'list');

beforeEach(() => {
  jest.clearAllMocks();
  queryClient.setQueryData(alertKeys.list, [alert('one'), alert('two')]);
});
afterAll(() => queryClient.clear());

describe('the switch of an alert', () => {
  it('moves before the server has answered, and the next change has the new version', async () => {
    let answer!: (saved: SavedRoute) => void;
    update.mockReturnValue(new Promise((resolve) => (answer = resolve)));
    const done = switchAlert(alert('one'), false);
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(shown().map((one) => one.alertsEnabled)).toEqual([false, true]);
    answer(alert('one', { alertsEnabled: false, version: 4 }));
    await done;
    expect(shown()[0]).toMatchObject({ alertsEnabled: false, version: 4 });
  });

  it('goes back when it was not saved, and leaves the others alone', async () => {
    update.mockImplementation(async () => {
      // Read again meanwhile: another one has changed.
      queryClient.setQueryData<SavedRoute[]>(alertKeys.list, (alerts) => alerts?.map((one) => (one.id === 'two' ? { ...one, alertsEnabled: false } : one)));
      throw new ApiError({ status: 0, code: NETWORK_ERROR });
    });
    await expect(switchAlert(alert('one'), false)).rejects.toMatchObject({ code: NETWORK_ERROR });
    expect(shown().map((one) => one.alertsEnabled)).toEqual([true, false]);
  });
});

describe('saving again after a lost answer', () => {
  const refusal = new ApiError({ status: 409, code: 'INVALID_STATE' });
  it('finds the alert of the first try', async () => {
    create.mockRejectedValue(refusal);
    list.mockResolvedValue([alert('made')]);
    await expect(createAlert(body, true)).resolves.toBeUndefined();
  });
  it('still says no when the refusal is about something else', async () => {
    create.mockRejectedValue(refusal);
    list.mockResolvedValue([alert('other', { daysOfWeek: 1 })]);
    await expect(createAlert(body, true)).rejects.toBe(refusal);
  });
  it('is refused at the first try', async () => {
    create.mockRejectedValue(refusal);
    list.mockResolvedValue([alert('there already')]);
    await expect(createAlert(body, false)).rejects.toBe(refusal);
  });
});
