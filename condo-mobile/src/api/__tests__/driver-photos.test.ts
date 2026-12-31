import { Image } from 'expo-image';

import { accessToken } from '@/api/client';
import { driverPhoto, forgetDriverPhotos } from '@/api/driver-photos';

jest.mock('@/api/client', () => ({ ...jest.requireActual('@/api/client'), accessToken: jest.fn(), resolveBaseUrl: () => 'https://api.test' }));
jest.mock('expo-image', () => ({ Image: { clearMemoryCache: jest.fn().mockResolvedValue(true), clearDiskCache: jest.fn().mockRejectedValue(new Error('busy')) } }));

const token = jest.mocked(accessToken);

test('the picture is asked for with the access token of the person signed in', async () => {
  token.mockResolvedValue('t1');
  expect(await driverPhoto('p1')).toEqual({
    uri: 'https://api.test/v1/driver-photos/p1',
    cacheKey: 'driver-photo-p1',
    headers: { Authorization: 'Bearer t1' },
  });
});

test('without a token it is still looked for on this phone, under the same key', async () => {
  token.mockResolvedValue(null);
  expect(await driverPhoto('p1')).toEqual({ uri: 'https://api.test/v1/driver-photos/p1', cacheKey: 'driver-photo-p1' });
});

test('signing out clears them, and never fails for it', () => {
  expect(() => forgetDriverPhotos()).not.toThrow();
  expect(Image.clearMemoryCache).toHaveBeenCalled();
  expect(Image.clearDiskCache).toHaveBeenCalled();
});
