/**
 * The driver's photo (technical design §8.6). The picture loads outside the API client, so it brings its own access
 * token. It stays on the phone until signing out: a booking looks the same without a network.
 */
import { Image, type ImageSource } from 'expo-image';

import { accessToken, resolveBaseUrl } from './client';

let samples: Record<string, string> = {};

/** Development builds only: pictures for the sample drivers (src/dev), by photo id. */
export function setSamplePhotos(pictures: Record<string, string>): void {
  if (__DEV__) samples = pictures;
}

export async function driverPhoto(photoId: string): Promise<ImageSource> {
  const sample = samples[photoId];
  if (__DEV__ && sample) return { uri: sample };
  // Without a token there is still the copy on this phone.
  const token = await accessToken();
  return {
    uri: `${resolveBaseUrl()}/v1/driver-photos/${photoId}`,
    cacheKey: `driver-photo-${photoId}`,
    ...(token ? { headers: { Authorization: `Bearer ${token}` } } : {}),
  };
}

/** Who drove somebody does not stay on the phone after signing out. */
export function forgetDriverPhotos(): void {
  Image.clearMemoryCache().catch(() => {});
  Image.clearDiskCache().catch(() => {});
}
