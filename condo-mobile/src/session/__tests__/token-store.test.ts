import * as SecureStore from 'expo-secure-store';

import { tokenStore } from '../token-store';

jest.mock('expo-secure-store', () => ({
  AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY: 'AFTER_FIRST_UNLOCK_THIS_DEVICE_ONLY',
  getItemAsync: jest.fn(),
  setItemAsync: jest.fn(async () => {}),
  deleteItemAsync: jest.fn(async () => {}),
}));

jest.mock('expo-crypto', () => ({ randomUUID: () => 'device-new' }));

const getItem = jest.mocked(SecureStore.getItemAsync);

it('tries the secure store again after a failure instead of remembering it', async () => {
  getItem.mockRejectedValueOnce(new Error('Keychain locked'));
  getItem.mockResolvedValueOnce(null);

  await expect(tokenStore.deviceId()).rejects.toThrow('Keychain locked');
  await expect(tokenStore.deviceId()).resolves.toBe('device-new');
  await expect(tokenStore.deviceId()).resolves.toBe('device-new');

  expect(getItem).toHaveBeenCalledTimes(2);
  expect(SecureStore.setItemAsync).toHaveBeenCalledTimes(1);
});
