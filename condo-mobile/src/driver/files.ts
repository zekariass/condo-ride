/**
 * Choosing, shrinking and sending document files. Files live in the app's cache only until they are uploaded or
 * replaced; `discard` removes them. Nothing here is logged.
 */
import * as DocumentPicker from 'expo-document-picker';
import { File, UploadType } from 'expo-file-system';
import { ImageManipulator, SaveFormat } from 'expo-image-manipulator';
import * as ImagePicker from 'expo-image-picker';

import type { PreparedFile, UploadPorts } from './upload';

/** The server's limit. */
export const MAX_BYTES = 10 * 1024 * 1024;
/** Photos end up well under the limit, so they upload on a slow connection. */
const TARGET_BYTES = 3 * 1024 * 1024;

/** Longest side in pixels and JPEG quality. 2200 px keeps the small print of an A4 page readable. */
const ATTEMPTS = [
  { side: 2200, quality: 0.8 },
  { side: 2000, quality: 0.65 },
  { side: 1700, quality: 0.6 },
] as const;

export type PickSource = 'camera' | 'library' | 'pdf';

export type PickResult =
  | { kind: 'picked'; file: PreparedFile }
  | { kind: 'cancelled' }
  | { kind: 'denied'; canAskAgain: boolean }
  | { kind: 'tooLarge' }
  | { kind: 'unreadable' };

export async function pick(source: PickSource): Promise<PickResult> {
  try {
    if (source === 'pdf') return await pickPdf();
    if (source === 'camera') {
      const permission = await ImagePicker.requestCameraPermissionsAsync();
      if (!permission.granted) return { kind: 'denied', canAskAgain: permission.canAskAgain };
    }
    // The system photo picker needs no permission. Quality 1: the photo is compressed once, below.
    const options: ImagePicker.ImagePickerOptions = { mediaTypes: ['images'], quality: 1, exif: false };
    const result =
      source === 'camera' ? await ImagePicker.launchCameraAsync(options) : await ImagePicker.launchImageLibraryAsync(options);
    return await fromImageResult(result);
  } catch {
    return { kind: 'unreadable' };
  }
}

/** Android may close the app while the camera is open; the photo is then handed over on the next start. */
export async function recoverPick(): Promise<PickResult | null> {
  try {
    const result = await ImagePicker.getPendingResultAsync();
    if (!result || !('canceled' in result)) return null;
    return await fromImageResult(result);
  } catch {
    return null;
  }
}

async function fromImageResult(result: ImagePicker.ImagePickerResult): Promise<PickResult> {
  const asset = result.canceled ? undefined : result.assets[0];
  if (!asset) return { kind: 'cancelled' };
  try {
    return { kind: 'picked', file: await preparePhoto(asset) };
  } finally {
    discard(asset.uri);
  }
}

/** Re-encodes as JPEG, which also drops the location and other metadata of the original. */
export async function preparePhoto(photo: { uri: string; width: number; height: number }): Promise<PreparedFile> {
  let prepared: PreparedFile | null = null;
  for (const { side, quality } of ATTEMPTS) {
    const context = ImageManipulator.manipulate(photo.uri, { maxWidth: side, maxHeight: side });
    if (Math.max(photo.width, photo.height) > side) {
      context.resize(photo.width >= photo.height ? { width: side, height: null } : { width: null, height: side });
    }
    const image = await context.renderAsync();
    const saved = await image.saveAsync({ format: SaveFormat.JPEG, compress: quality });
    image.release();
    context.release();
    if (prepared) discard(prepared.uri);
    prepared = { uri: saved.uri, contentType: 'image/jpeg', sizeBytes: new File(saved.uri).size };
    if (prepared.sizeBytes <= TARGET_BYTES) break;
  }
  return prepared!;
}

async function pickPdf(): Promise<PickResult> {
  const result = await DocumentPicker.getDocumentAsync({ type: 'application/pdf', copyToCacheDirectory: true });
  if (result.canceled) return { kind: 'cancelled' };
  const { uri } = result.assets[0];
  const sizeBytes = new File(uri).size;
  if (sizeBytes === 0 || sizeBytes > MAX_BYTES) {
    discard(uri);
    return { kind: sizeBytes === 0 ? 'unreadable' : 'tooLarge' };
  }
  return { kind: 'picked', file: { uri, contentType: 'application/pdf', sizeBytes } };
}

/** `…/Library/Caches/…` on iOS, `…/cache/…` on Android. */
const IN_CACHE = /^file:.*\/(Caches|cache)\//;

/** Deletes a file the app made or was given a copy of. Never touches anything outside the app's cache. */
export function discard(uri: string): void {
  try {
    if (!IN_CACHE.test(uri)) return;
    const file = new File(uri);
    if (file.exists) file.delete();
  } catch {
    // The system clears the cache directory itself.
  }
}

export const putFile: UploadPorts['put'] = async (file, url, headers, onProgress, signal) => {
  const result = await new File(file.uri).upload(url, {
    httpMethod: 'PUT',
    uploadType: UploadType.BINARY_CONTENT,
    headers,
    sessionType: 'foreground',
    signal,
    onProgress: ({ bytesSent, totalBytes }) => {
      if (totalBytes > 0) onProgress(Math.min(1, bytesSent / totalBytes));
    },
  });
  return result.status;
};
