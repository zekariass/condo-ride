import * as Location from 'expo-location';
import * as TaskManager from 'expo-task-manager';
import { AppState } from 'react-native';

import type { Fix } from '../location';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: { getItemSync: () => null } }));
jest.mock('expo-task-manager', () => ({ defineTask: jest.fn() }));
jest.mock('expo-location', () => ({
  Accuracy: { High: 4 },
  ActivityType: { AutomotiveNavigation: 2 },
  hasStartedLocationUpdatesAsync: jest.fn(),
  startLocationUpdatesAsync: jest.fn(),
  stopLocationUpdatesAsync: jest.fn(),
  watchPositionAsync: jest.fn(),
}));

const location = jest.mocked(Location);
const fix = (latitude: number): Fix => ({ coords: { latitude, longitude: 38.8, accuracy: 8, heading: 90, speed: 5 } });
const settle = async () => {
  for (let i = 0; i < 30; i++) await Promise.resolve();
};
/** What the phone does: starts and stops in the order they are asked for. */
let log: string[];
let started: boolean;
let watchTrip: typeof import('../background').watchTrip;

const load = async () => {
  jest.isolateModules(() => {
    ({ watchTrip } = jest.requireActual<typeof import('../background')>('../background'));
  });
  await settle();
};
const fromPhone = async (...fixes: Fix[]) => {
  const task = jest.mocked(TaskManager.defineTask).mock.lastCall![1];
  await task({ data: { locations: fixes }, error: null, executionInfo: { eventId: 'e', taskName: 't' } });
  await settle();
};

beforeEach(() => {
  AppState.currentState = 'active';
  log = [];
  started = false;
  location.hasStartedLocationUpdatesAsync.mockImplementation(async () => started);
  location.startLocationUpdatesAsync.mockReset().mockImplementation(async () => {
    await Promise.resolve();
    log.push('start');
    started = true;
  });
  location.stopLocationUpdatesAsync.mockImplementation(async () => {
    log.push('stop');
    started = false;
  });
  location.watchPositionAsync.mockReset().mockResolvedValue({ remove: jest.fn() });
});

it('hands on what the phone finds until it is stopped, and says on the phone that it goes on', async () => {
  await load();
  const seen = jest.fn();
  const watching = await watchTrip(seen);
  expect(location.startLocationUpdatesAsync.mock.lastCall![1]).toMatchObject({
    pausesUpdatesAutomatically: false,
    showsBackgroundLocationIndicator: true,
    foregroundService: { notificationTitle: expect.stringMatching(/./), notificationBody: expect.stringMatching(/./), killServiceOnDestroy: true },
  });
  await fromPhone(fix(9), fix(9.1));
  expect(seen).toHaveBeenCalledWith([fix(9), fix(9.1)]);
  watching!.remove();
  await settle();
  await fromPhone(fix(9.2));
  expect(seen).toHaveBeenCalledTimes(1);
  expect(log).toEqual(['start', 'stop']);
});

it('ends what a killed app left behind', async () => {
  started = true;
  await load();
  expect(log).toEqual(['stop']);
  started = true;
  await fromPhone(fix(9));
  expect(log).toEqual(['stop', 'stop']);
});

it('goes from one trip to the next without the end of the first stopping the second', async () => {
  await load();
  const first = await watchTrip(jest.fn());
  const seen = jest.fn();
  first!.remove();
  const second = watchTrip(seen);
  await second;
  first!.remove();
  await settle();
  expect(log).toEqual(['start', 'stop', 'start']);
  await fromPhone(fix(9));
  expect(seen).toHaveBeenCalledTimes(1);
});

it('does not start in the background', async () => {
  await load();
  AppState.currentState = 'background';
  expect(await watchTrip(jest.fn())).toBeNull();
  expect(log).toEqual([]);
});

it('works with the app open when the phone refuses the rest', async () => {
  await load();
  location.startLocationUpdatesAsync.mockRejectedValue(new Error('no'));
  const seen = jest.fn();
  expect(await watchTrip(seen)).not.toBeNull();
  location.watchPositionAsync.mock.lastCall![1](fix(9) as Location.LocationObject);
  expect(seen).toHaveBeenCalledWith([fix(9)]);
});
