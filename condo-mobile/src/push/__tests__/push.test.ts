import { push, pushAvailable, library } from '../push';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: { getItemSync: jest.fn(), setItemSync: jest.fn(), removeItemSync: jest.fn() } }));
jest.mock('@/session/token-store', () => ({ tokenStore: { deviceId: jest.fn() } }));
jest.mock('@/api/client', () => ({ api: { PUT: jest.fn() }, unwrap: jest.fn() }));
jest.mock('expo-notifications', () => {
  throw new Error('must not be loaded');
});

// app.json has no EAS project id here: as in Expo Go, nothing may be loaded, asked or shown.
it('does nothing at all where no messages can be received', async () => {
  expect(pushAvailable).toBe(false);
  expect(library()).toBeNull();
  push.open('u');
  push.refresh();
  await push.turnOn();
  await push.offer();
  push.close();
  expect(push.state()).toBe('unavailable');
});
